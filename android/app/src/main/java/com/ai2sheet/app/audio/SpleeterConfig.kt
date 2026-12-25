package com.ai2sheet.app.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Spleeter 2stems（csukuangfj/sherpa-onnx-spleeter-2stems-fp16）分轨链的纯 JVM 可判定部分：
 * 采样率常量、STFT/iSTFT（在模型外实现，不塞进模型图）、伪立体声、守卫、轨数与后处理分流策略。
 *
 * 注意：模型仓库 metadata 里写的 sample_rate=41000 是错的（原版 Spleeter 的常见笔误）。
 * 真实 Spleeter / sherpa-onnx 一律 44100Hz。本文件写死 44100 常量，禁止在 41000/44100 摇摆。
 */
object SpleeterConfig {
    /** 唯一正确采样率。模型 metadata 的 41000 是错误值，不得采用。 */
    const val SAMPLE_RATE = 44100
    const val FFT_SIZE = 4096
    const val HOP_SIZE = 1024
    /** 频率 bin = FFT/2+1 = 2049；模型期望 512，取前 512 bins（Spleeter 标准做法）。 */
    const val FREQ_BINS = 512
    const val TIME_FRAMES = 1024
    /** 张量 [2,1,512,1024] = channels×batch×freq×time。 */
    const val TENSOR_DEPTH = 1
    /** 禁用 int8 量化：人声残留 / 高频伪影明显，只用 fp16 权重。 */
    const val WEIGHT_PRECISION = "fp16"
    const val STEM_VOCALS = "vocals"
    const val STEM_ACCOMPANIMENT = "accompaniment"
    val STEMS = listOf(STEM_VOCALS, STEM_ACCOMPANIMENT)
    const val TRACK_COUNT = 2

    /** 单声道 → 伪立体声：左右声道复制同一份单声道采样。 */
    fun toPseudoStereo(mono: FloatArray): FloatArray {
        val stereo = FloatArray(mono.size * 2)
        for (i in mono.indices) {
            stereo[i * 2] = mono[i]
            stereo[i * 2 + 1] = mono[i]
        }
        return stereo
    }

    /** 立体声 → 平均单声道（喂 Basic Pitch 前）。 */
    fun toMono(stereo: FloatArray): FloatArray {
        val frames = stereo.size / 2
        val out = FloatArray(frames)
        for (i in 0 until frames) out[i] = (stereo[i * 2] + stereo[i * 2 + 1]) * 0.5f
        return out
    }

    /**
     * STFT：Hann 窗 + 4096 FFT（迭代 Cooley-Tukey），输出前 FREQ_BINS 个 bin 的 [real,imag] 幅度谱。
     * 布局 [frame][bin][2] = real,imag；供组装模型输入张量 [2,1,512,1024]。
     * 在模型外实现，不进模型图。
     */
    fun stft(samples: FloatArray): Array<Array<FloatArray>> {
        val frames = if (samples.size < FFT_SIZE) 0 else 1 + (samples.size - FFT_SIZE) / HOP_SIZE
        val out = Array(frames) { Array(FREQ_BINS) { FloatArray(2) } }
        val window = FloatArray(FFT_SIZE) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
        }
        val re = DoubleArray(FFT_SIZE)
        val im = DoubleArray(FFT_SIZE)
        for (f in 0 until frames) {
            val base = f * HOP_SIZE
            for (i in 0 until FFT_SIZE) { re[i] = (samples[base + i] * window[i]).toDouble(); im[i] = 0.0 }
            fft(re, im, false)
            for (k in 0 until FREQ_BINS) {
                out[f][k][0] = re[k].toFloat()
                out[f][k][1] = im[k].toFloat()
            }
        }
        return out
    }

    /**
     * iSTFT：对 [frame][bin][2] 谱做逆 FFT + Hann 窗，OLA 叠加还原时域。
     * 与 stft 成对，供模型输出的 stems 谱还原成波形。
     */
    fun istft(spec: Array<Array<FloatArray>>, outLength: Int): FloatArray {
        if (spec.isEmpty()) return FloatArray(0)
        val out = FloatArray(outLength)
        val window = FloatArray(FFT_SIZE) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
        }
        var wsum = DoubleArray(outLength)
        val re = DoubleArray(FFT_SIZE)
        val im = DoubleArray(FFT_SIZE)
        for (f in spec.indices) {
            java.util.Arrays.fill(re, 0.0); java.util.Arrays.fill(im, 0.0)
            val bins = minOf(spec[f].size, FREQ_BINS)
            for (k in 0 until bins) { re[k] = spec[f][k][0].toDouble(); im[k] = spec[f][k][1].toDouble() }
            // 补齐共轭对称的负频率（真实信号），再做 IFFT
            for (k in 1 until FFT_SIZE - FREQ_BINS) {
                val src = FREQ_BINS - 1 - k
                if (src >= 0 && src < bins) {
                    re[FFT_SIZE - k] = re[src]
                    im[FFT_SIZE - k] = -im[src]
                }
            }
            fft(re, im, true)
            val base = f * HOP_SIZE
            for (i in 0 until FFT_SIZE) {
                val idx = base + i
                if (idx >= 0 && idx < outLength) {
                    val v = re[i].toFloat() * window[i]
                    out[idx] += v
                    wsum[idx] += window[i].toDouble() * window[i]
                }
            }
        }
        for (i in out.indices) {
            val w = wsum[i]
            if (w > 1e-8) out[i] = (out[i] / w).toFloat() else out[i] = 0f
        }
        return out
    }

    /** 迭代 Cooley-Tukey FFT；inverse=true 时做逆变换（结果除以 N 由调用侧 OLA 处理）。 */
    private fun fft(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = 2.0 * PI / len * if (inverse) 1 else -1
            val wr = cos(ang); val wi = sin(ang)
            var i = 0
            while (i < n) {
                var ur = 1.0; var ui = 0.0
                val half = len shr 1
                for (k in 0 until half) {
                    val a = i + k
                    val b = a + half
                    val vr = re[b] * ur - im[b] * ui
                    val vi = re[b] * ui + im[b] * ur
                    re[b] = re[a] - vr; im[b] = im[a] - vi
                    re[a] += vr; im[a] += vi
                    val nur = ur * wr - ui * wi
                    ui = ur * wi + ui * wr; ur = nur
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) { for (i in 0 until n) { re[i] /= n; im[i] /= n } }
    }

    /** 空 / 静音 / 超短守卫：给业务人话，不抛 index=0。 */
    fun guard(samples: FloatArray, sampleRate: Int = SAMPLE_RATE): String? {
        if (sampleRate != SAMPLE_RATE) return "采样率不是 ${SAMPLE_RATE}Hz，无法分轨"
        if (samples.isEmpty()) return "这段没有音频，换一段再试"
        var peak = 0f
        for (s in samples) { val a = if (s < 0f) -s else s; if (a > peak) peak = a }
        if (peak < 0.002f) return "这段几乎全是静音，换一段有声音的"
        val seconds = samples.size.toFloat() / sampleRate.toFloat()
        if (seconds < 1.5f) return "片段只有 ${"%.1f".format(seconds)} 秒，太短了，至少 1.5 秒以上"
        return null
    }

    /**
     * 后处理分流（3.5）：只有 accompaniment 轨喂 Basic Pitch 出音符；
     * vocals 轨不转器乐 MIDI，只做段落/进入点分析。界面口径「1 件可转谱轨出 MIDI + 人声轨结构分析」。
     */
    val POSTPROC_LABEL = "1 件可转谱轨出 MIDI + 人声轨结构分析"
    fun transcribableStems(): List<String> = listOf(STEM_ACCOMPANIMENT)
    fun analysisOnlyStems(): List<String> = listOf(STEM_VOCALS)

    /** RMS，用于人声段进入点分析（不生成 MIDI）。 */
    fun rms(samples: FloatArray, start: Int, length: Int): Float {
        if (length <= 0 || start < 0 || start >= samples.size) return 0f
        val n = minOf(length, samples.size - start)
        var sum = 0.0
        for (i in start until start + n) { val v = samples[i]; sum += v * v }
        return sqrt(sum / n).toFloat()
    }
}
