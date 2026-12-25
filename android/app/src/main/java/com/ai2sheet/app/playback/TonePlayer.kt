package com.ai2sheet.app.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * 端侧发声器（AudioTrack 流式合成）。
 *
 * 说明：
 * - 只做“能出声”的最小实现：每个音符按 MIDI 音高合成一段带包络的正弦波，节拍器打一个短促的点击声；
 * - 与 [PlaybackEngine] 解耦：引擎只负责调度（谁在什么时候响），真正的采样由这里渲染；
 * - 没有设备时（单测 / 构建机）不会初始化 AudioTrack，缺失音频设备时静默降级，不影响调度逻辑；
 * - 音高直接取 [com.ai2sheet.app.score.NoteEvent.midi]，移调后由调用方传入新的 midi，所以发声跟着移调走。
 */
class TonePlayer(private val sampleRate: Int = SAMPLE_RATE) {

    private data class Voice(val freq: Double, val total: Int, var pos: Int, val amp: Double)

    private val voices = ArrayList<Voice>()
    private val lock = Any()

    @Volatile
    private var track: AudioTrack? = null

    @Volatile
    private var running = false

    private var thread: Thread? = null

    /** 是否真的拿到了音频输出（没拿到时所有播放调用空转，不影响时间轴）。 */
    val isAvailable: Boolean get() = track != null

    fun start() {
        if (running) return
        val t = try {
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return
            val bufSize = maxOf(minBuf, sampleRate / 2 * 2)
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(bufSize)
                .build()
        } catch (t: Throwable) {
            null
        } ?: return

        track = t
        running = true
        t.play()
        thread = Thread({ renderLoop() }, "ai2sheet-tone").apply {
            isDaemon = true
            start()
        }
    }

    /** 按 MIDI 音高发声，[durationSec] 是真实时长（已按变速换算）。 */
    fun playNote(midi: Int, durationSec: Float, velocity: Float = 0.8f) {
        if (!running) return
        val freq = 440.0 * Math.pow(2.0, (midi - 69) / 12.0)
        val total = (durationSec.coerceIn(0.05f, 12f) * sampleRate).toInt()
        val amp = (0.10 + 0.18 * velocity).coerceIn(0.05, 0.35)
        synchronized(lock) { voices.add(Voice(freq, total, 0, amp)) }
    }

    /** 节拍器点击声。 */
    fun click(accent: Boolean = false) {
        if (!running) return
        synchronized(lock) { voices.add(Voice(if (accent) 1760.0 else 1320.0, (0.045 * sampleRate).toInt(), 0, 0.22)) }
    }

    fun stopAll() {
        synchronized(lock) { voices.clear() }
    }

    fun release() {
        running = false
        thread?.join(300)
        thread = null
        val t = track
        track = null
        try { t?.stop() } catch (_: Throwable) { }
        try { t?.release() } catch (_: Throwable) { }
        synchronized(lock) { voices.clear() }
    }

    private fun renderLoop() {
        val chunk = 1024
        val buf = ShortArray(chunk)
        while (running) {
            val t = track ?: break
            java.util.Arrays.fill(buf, 0)
            val snapshot: List<Voice> = synchronized(lock) { ArrayList(voices) }
            for (v in snapshot) {
                var p = v.pos
                var i = 0
                while (i < chunk && p < v.total) {
                    val tt = p.toDouble() / sampleRate
                    val totalSec = v.total.toDouble() / sampleRate
                    val attack = (tt / 0.008).coerceAtMost(1.0)
                    val decay = exp(-3.2 * tt / totalSec.coerceAtLeast(0.01))
                    val s = sin(2.0 * PI * v.freq * tt) * attack * decay * v.amp
                    buf[i] = (buf[i] + (s * Short.MAX_VALUE * 0.9).toInt()).coerceIn(-32768, 32767).toShort()
                    i++
                    p++
                }
                v.pos = p
            }
            synchronized(lock) { voices.removeAll { it.pos >= it.total } }
            try {
                t.write(buf, 0, chunk)
            } catch (_: Throwable) {
                break
            }
        }
    }

    companion object {
        const val SAMPLE_RATE = 44100
        const val STREAM_TYPE = AudioManager.STREAM_MUSIC
    }
}
