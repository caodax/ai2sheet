package com.ai2sheet.app.audio

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.content.Context

/**
 * 采集能力自适应探测：只用 AudioManager 属性与 AudioRecord.getMinBufferSize 这类
 * 静态查询，不真正打开录音（本步没有录音入口），也不要求 22050。
 * 22050 只是喂模型前的最后一步重采样目标，采集按设备真实能力走 48k / 44.1k / 96k。
 */
data class CaptureProfile(
    val nativeSampleRate: Int,
    val chosenRate: Int,
    val channels: Int,
    val channelLabel: String,
    val fallbackNote: String?,
    val subtitle: String,
)

object CaptureCapability {

    private val CANDIDATE_RATES = intArrayOf(48000, 44100, 22050, 96000)

    fun probe(context: Context): CaptureProfile {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        var native = 0
        try {
            native = am?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 0
        } catch (_: Throwable) {
            native = 0
        }

        var chosen = 0
        var fallback: String? = null
        val order = if (native in CANDIDATE_RATES) {
            intArrayOf(native) + CANDIDATE_RATES.filter { it != native }
        } else {
            CANDIDATE_RATES
        }
        for (rate in order) {
            val stereo = safeMinBuffer(rate, AudioFormat.CHANNEL_IN_STEREO)
            if (stereo > 0) {
                chosen = rate
                if (native in CANDIDATE_RATES && rate != native) {
                    fallback = "原生 ${native}Hz 不可用，回落到 ${rate}Hz"
                }
                return CaptureProfile(
                    nativeSampleRate = if (native > 0) native else rate,
                    chosenRate = rate,
                    channels = 2,
                    channelLabel = "立体声",
                    fallbackNote = fallback,
                    subtitle = "本机 ${(if (native > 0) native else rate) / 1000}kHz · 立体声",
                )
            }
            val mono = safeMinBuffer(rate, AudioFormat.CHANNEL_IN_MONO)
            if (mono > 0) {
                chosen = rate
                if (native in CANDIDATE_RATES && rate != native) {
                    fallback = "原生 ${native}Hz 不可用，回落到 ${rate}Hz"
                } else {
                    fallback = "立体声不可用，已回退单声道"
                }
                return CaptureProfile(
                    nativeSampleRate = if (native > 0) native else rate,
                    chosenRate = rate,
                    channels = 1,
                    channelLabel = "单声道",
                    fallbackNote = fallback,
                    subtitle = "本机 ${(if (native > 0) native else rate) / 1000}kHz · 单声道",
                )
            }
        }
        // 探测全失败（例如模拟环境）：按 48k 单声道记录，绝不因采样率能力报错
        return CaptureProfile(
            nativeSampleRate = if (native > 0) native else 48000,
            chosenRate = 48000,
            channels = 1,
            channelLabel = "单声道",
            fallbackNote = "采集参数探测不可用，按 48kHz 单声道处理",
            subtitle = "本机 ${(if (native > 0) native else 48000) / 1000}kHz · 单声道",
        )
    }

    private fun safeMinBuffer(rate: Int, channelMask: Int): Int = try {
        AudioRecord.getMinBufferSize(rate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
    } catch (_: Throwable) {
        AudioRecord.ERROR
    }
}
