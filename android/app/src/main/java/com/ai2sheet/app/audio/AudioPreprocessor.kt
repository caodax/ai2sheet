package com.ai2sheet.app.audio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.InputStream

enum class AudioFailureKind { EMPTY, SILENT, TOO_SHORT, UNSUPPORTED, DECODE_FAILED, NO_NOTES }

class AudioProcessingException(
    val kind: AudioFailureKind,
    override val message: String,
) : Exception(message)

/**
 * 统一音频预处理层：SAF content:// URI → 解码 → 平均下混单声道 → Float32 归一化
 * → 重采样到 22050（喂模型前的最后一步，不是硬件要求）→ 空/静音/超短守卫。
 */
class AudioPreprocessor(private val context: Context) {

    companion object {
        const val TARGET_RATE = ModelInput.TARGET_SAMPLE_RATE
        const val MIN_DURATION_SEC = 1.5f
        const val SILENCE_PEAK = 0.002f

        val SUPPORTED_EXT = setOf("mp3", "wav", "m4a", "aac", "flac", "ogg")
        val SUPPORTED_MIME = setOf(
            "audio/mpeg", "audio/mp3", "audio/wav", "audio/x-wav", "audio/wave",
            "audio/mp4", "audio/m4a", "audio/x-m4a", "audio/aac", "audio/aac-adts",
            "audio/flac", "audio/x-flac", "audio/ogg", "application/ogg", "audio/vorbis",
        )
    }

    fun prepare(uri: Uri): ModelInput {
        val mime = safeMime(uri)
        val name = queryDisplayName(uri)?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment
        validateFormat(mime, name)

        val first = openStream(uri) ?: throw AudioProcessingException(
            AudioFailureKind.DECODE_FAILED, "打不开这个文件，可能没有读取权限"
        )
        val head = ByteArray(16)
        val headLen = try {
            first.read(head)
        } finally {
            try { first.close() } catch (_: Throwable) { }
        }
        if (headLen <= 0) {
            throw AudioProcessingException(AudioFailureKind.EMPTY, "这个文件是空的，没有音频内容")
        }

        val decoded: InterleavedPcm = if (headLen >= 12 && WavDecoder.looksLikeWav(head)) {
            val s = openStream(uri) ?: throw AudioProcessingException(
                AudioFailureKind.DECODE_FAILED, "打不开这个文件，可能没有读取权限"
            )
            try {
                try {
                    WavDecoder.decode(s)
                } catch (e: IllegalArgumentException) {
                    throw AudioProcessingException(
                        AudioFailureKind.UNSUPPORTED, "这个 WAV 的编码暂不支持（${e.message}）"
                    )
                }
            } finally {
                try { s.close() } catch (_: Throwable) { }
            }
        } else {
            try {
                CompressedAudioDecoder(context).decode(uri)
            } catch (e: UnsupportedAudioException) {
                throw AudioProcessingException(AudioFailureKind.UNSUPPORTED, e.message ?: "这个格式暂不支持")
            } catch (e: AudioProcessingException) {
                throw e
            } catch (e: Throwable) {
                throw AudioProcessingException(
                    AudioFailureKind.DECODE_FAILED, "解码失败：${e.javaClass.simpleName}，文件可能已损坏"
                )
            }
        }

        if (decoded.samples.isEmpty() || decoded.frameCount == 0) {
            throw AudioProcessingException(AudioFailureKind.EMPTY, "解出来没有音频采样，文件可能是空的")
        }
        if (decoded.sampleRate <= 0 || decoded.channels <= 0) {
            throw AudioProcessingException(AudioFailureKind.DECODE_FAILED, "音频参数异常，无法处理")
        }

        val mono = ChannelDownmix.toMono(decoded.samples, decoded.channels)
        val resampled = Resampler.resample(mono, decoded.sampleRate, TARGET_RATE)
        if (resampled.isEmpty()) {
            throw AudioProcessingException(AudioFailureKind.EMPTY, "重采样后没有采样点")
        }

        val peak = PcmConvert.peakOf(resampled)
        val seconds = resampled.size.toFloat() / TARGET_RATE.toFloat()
        if (peak < SILENCE_PEAK) {
            throw AudioProcessingException(
                AudioFailureKind.SILENT, "这段几乎全是静音，换段单乐器或靠近点录"
            )
        }
        if (seconds < MIN_DURATION_SEC) {
            throw AudioProcessingException(
                AudioFailureKind.TOO_SHORT,
                "片段只有 ${String.format("%.1f", seconds)} 秒，太短了，至少给 ${MIN_DURATION_SEC.toInt()} 秒以上"
            )
        }

        return ModelInput(
            mono = resampled,
            sampleRate = TARGET_RATE,
            sourceSampleRate = decoded.sampleRate,
            sourceChannels = decoded.channels,
            sourceBitsPerSample = decoded.sourceBitsPerSample,
            peak = peak,
            durationSec = seconds,
        )
    }

    fun validateFormat(mime: String?, displayName: String?) {
        val mimeL = mime?.lowercase()
        if (mimeL != null && (SUPPORTED_MIME.contains(mimeL) || mimeL.startsWith("audio/"))) return
        val ext = displayName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        if (ext.isNotEmpty()) {
            if (SUPPORTED_EXT.contains(ext)) return
            throw AudioProcessingException(
                AudioFailureKind.UNSUPPORTED,
                "这个格式暂不支持，目前能吃 mp3 / wav / m4a / flac / ogg / aac"
            )
        }
        // 扩展名与 MIME 都拿不到时，交给解码器按内容判断（WAV 头 / MediaExtractor），不误杀合法文件
    }

    private fun safeMime(uri: Uri): String? = try {
        context.contentResolver.getType(uri)
    } catch (_: Throwable) {
        null
    }

    private fun openStream(uri: Uri): InputStream? = try {
        context.contentResolver.openInputStream(uri)
    } catch (_: Throwable) {
        null
    }

    fun queryDisplayName(uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) c.getString(idx) else uri.lastPathSegment
                } else {
                    uri.lastPathSegment
                }
            }
    } catch (_: Throwable) {
        uri.lastPathSegment
    }
}
