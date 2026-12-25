package com.ai2sheet.app.audio

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import java.io.File
import java.io.RandomAccessFile

/**
 * 系统内录（抓系统播放流）：MediaProjection 授权 → AudioPlaybackCaptureConfiguration
 * → AudioRecord → 第 2 步预处理 → Basic Pitch。
 *
 * 判定逻辑（版本门控 / 授权态 / 抓不到归因 / 降级）全部是纯函数，[decide] 可 JVM 测；
 * 真机 MediaProjection 与 AudioRecord 才是 Android 运行时部分。
 */
object SystemAudioCapture {

    /** 抓流结果的归因：决定是继续出谱还是降级文件导入。 */
    enum class Decision {
        CAPTURE_OK,          // 授权同意且版本支持 → 真抓流
        DENIED,              // 用户拒绝授权
        UNSUPPORTED_SDK,     // Android 10 以下，无 AudioPlaybackCapture
        NO_CAPTURE,          // 授权了但抓不到（EXCLUDE / 无声 / 对方 App 禁止）
        DEGRADING_TO_FILE,   // 以上失败后的统一降级态（人话提示）
    }

    data class Verdict(
        val decision: Decision,
        val subtitle: String,   // 回显在扒谱页副标题的真实状态
        val humanMessage: String,
        val shouldCapture: Boolean,
    )

    /** 纯函数：给定 SDK / 授权结果 / 是否抓到流，给出唯一决策与人话。 */
    fun decide(sdkInt: Int, granted: Boolean, captured: Boolean): Verdict = when {
        sdkInt < Build.VERSION_CODES.Q -> Verdict(
            Decision.UNSUPPORTED_SDK,
            "系统内录需 Android 10 及以上",
            "这台设备的系统版本不支持抓取手机里正在播放的声音，已切换到「选择音频文件」，从文件导入照样出谱。",
            false,
        )
        !granted -> Verdict(
            Decision.DENIED,
            "系统内录授权未开启",
            "没有拿到录屏授权，没法抓系统声音；已切换到「选择音频文件」，选中音频就能出谱。",
            false,
        )
        !captured -> Verdict(
            Decision.NO_CAPTURE,
            "系统内录已授权，但当前抓不到声音",
            "对方 App 可能禁止被录制，或此刻没有声音在播；已切换到「选择音频文件」，换文件导入即可。",
            false,
        )
        else -> Verdict(
            Decision.CAPTURE_OK,
            "系统内录已授权 · 正在抓系统播放声音",
            "已抓到系统播放的声音，正在本地识别成谱。",
            true,
        )
    }

    fun createScreenCaptureIntent(context: Context): Intent? {
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager ?: return null
        return mgr.createScreenCaptureIntent()
    }

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /**
     * 真机抓一段系统播放流写成 WAV：MediaProjection → openCapture → read → WAV 头。
     * 只抓有限时长（约 6 秒）避免无限录；抓不到（无声 / EXCLUDE / 投影失败）返回 null，
     * 由 [decide] 归因降级。Robolectric / 无真实投影环境返回 null，不抛异常。
     */
    fun captureToWav(context: Context, resultData: Intent, resultCode: Int): File? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager ?: return null
        val projection = try { mgr.getMediaProjection(resultCode, resultData) } catch (_: Throwable) { return null } ?: return null
        val profile = try { CaptureCapability.probe(context) } catch (_: Throwable) { return null }
        val rate = profile.chosenRate.coerceAtLeast(16000)
        val rec = openCapture(projection, rate) ?: return null
        return try {
            val samples = rate * 6
            val pcm = ByteArray(samples * 2)
            rec.startRecording()
            var total = 0
            var guard = 0
            while (total < pcm.size && guard++ < 200) {
                val n = rec.read(pcm, total, pcm.size - total)
                if (n <= 0) { if (total == 0) return null; break }
                total += n
            }
            rec.stop()
            if (total <= rate) return null // 不足 1 秒视为抓不到
            val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "capture").apply { mkdirs() }
            val wav = File(dir, "系统内录-${System.currentTimeMillis()}.wav")
            writeWav(wav, pcm, total, rate)
            wav
        } catch (_: Throwable) {
            null
        } finally {
            rec.release()
            try { projection.stop() } catch (_: Throwable) {}
        }
    }

    private fun writeWav(file: File, pcm: ByteArray, validBytes: Int, sampleRate: Int) {
        val channels = 1
        val bits = 16
        val byteRate = sampleRate * channels * bits / 8
        val dataLen = validBytes - validBytes % 2
        RandomAccessFile(file, "rw").use { f ->
            f.setLength(0)
            f.write("RIFF".toByteArray(Charsets.US_ASCII))
            f.writeInt(36 + dataLen)
            f.write("WAVE".toByteArray(Charsets.US_ASCII))
            f.write("fmt ".toByteArray(Charsets.US_ASCII))
            f.writeInt(16); f.writeShort(1); f.writeShort(channels)
            f.writeInt(sampleRate); f.writeInt(byteRate); f.writeShort(channels * bits / 8); f.writeShort(bits)
            f.write("data".toByteArray(Charsets.US_ASCII))
            f.writeInt(dataLen)
            f.write(pcm, 0, dataLen)
        }
    }

    /**
     * 真机抓流：用 MediaProjection 构建 AudioPlaybackCaptureConfiguration 的 AudioRecord。
     * 只用第 2 步采集自适应选出的采样率；不写死 22050，重采样交给预处理层。
     * 返回 null 表示抓不到（对应 [Decision.NO_CAPTURE]），不抛异常、不弹第二次授权。
     */
    fun openCapture(projection: MediaProjection, sampleRate: Int): AudioRecord? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()
            val buffer = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                .coerceAtLeast(sampleRate / 2)
            val rec = AudioRecord.Builder()
                .setAudioFormat(format)
                .setAudioPlaybackCaptureConfig(config)
                .setBufferSizeInBytes(buffer)
                .build()
            if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); null } else rec
        } catch (_: Throwable) {
            null
        }
    }
}
