package com.ai2sheet.app.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * HTDemucs 4stems（soniqo/HTDemucs-Android separator-fused-norm.tflite）分轨链的纯 JVM 可判定部分：
 * 采样率、7.8s 窗、伪立体声、重叠相加、守卫、4 轨定义、后处理分流、鼓轨节奏型映射。
 *
 * 官方口径（规则源 3.3 / Meta Hybrid Transformer）：
 * - 最大 segment 7.8s（343980 采样 @44100）；
 * - 禁 --shifts、禁 -j（parallel），两者都不省内存反而增加峰值；
 * - two-stems 模式不省内存（4 源权重同一套）；
 * - 输出自带 rescale 会改变轨间相对音量，界面/说明如实标注，不宣称「轨间音量原样」。
 */
object HTDemucsConfig {
    const val SAMPLE_RATE = 44100
    /** 7.8s 窗 = 343980 采样，模型输入 [1,2,343980]。 */
    const val SEGMENT_SEC = 7.8f
    const val SEGMENT_SAMPLES = 343_980
    /** 重叠相加的 hop：默认 6/10 段长（HTDemucs overlap=0.75 的保守取法），保留原始时间轴。 */
    const val OVERLAP_HOP = 245_700
    /** 固定 4 轨，顺序与 soniqo tflite 输出一致。 */
    const val STEM_DRUMS = "drums"
    const val STEM_BASS = "bass"
    const val STEM_OTHER = "other"
    const val STEM_VOCALS = "vocals"
    val STEMS = listOf(STEM_DRUMS, STEM_BASS, STEM_OTHER, STEM_VOCALS)
    const val TRACK_COUNT = 4
    /** 输出自带 rescale，轨间相对音量不保证原样——如实标注。 */
    const val RESCALE_NOTE = "分离输出已做 rescale，轨间相对音量可能变化（非原始配比）"
    /** 峰值内存与耗时参考（真实实测口径，不装秒出）。 */
    const val PEAK_MEM_NOTE = "4 轨峰值内存约 1.93GiB，长歌可能发热；60 秒片段约 20.9 秒，请耐心等待"
    const val SHIFTS_DISABLED = true
    const val PARALLEL_J_DISABLED = true
    const val TWO_STEMS_SAVES_MEMORY = false

    /** 单声道 → 伪立体声（左右复制同一份），复用 Spleeter 的同源实现。 */
    fun toPseudoStereo(mono: FloatArray): FloatArray = SpleeterConfig.toPseudoStereo(mono)

    /** 立体声 → 平均单声道。 */
    fun toMono(stereo: FloatArray): FloatArray = SpleeterConfig.toMono(stereo)

    /** 空/静音/超短守卫，给业务人话，不抛 index=0。 */
    fun guard(samples: FloatArray, sampleRate: Int = SAMPLE_RATE): String? {
        if (sampleRate != SAMPLE_RATE) return "采样率不是 ${SAMPLE_RATE}Hz，无法做四轨分离"
        if (samples.isEmpty()) return "这段没有音频，换一段再试"
        var peak = 0f
        for (s in samples) { val a = if (s < 0f) -s else s; if (a > peak) peak = a }
        if (peak < 0.002f) return "这段几乎全是静音，换一段有声音的"
        val seconds = samples.size.toFloat() / sampleRate.toFloat() / 2f // stereo 交错
        if (seconds < 1.5f) return "片段只有 ${"%.1f".format(seconds)} 秒，太短了，至少 1.5 秒以上"
        return null
    }

    /**
     * 重叠相加：把每段（最多 SEGMENT_SAMPLES 采样/声道）按 hop 滑窗，落到整轨时间轴。
     * 输入 segments 每段是立体声交错 FloatArray；返回整轨立体声交错（长度按 hop 推算，保留原始时长）。
     * 禁止固定帧长硬算——按每段在原始时间轴的位置累加。
     */
    fun overlapAdd(segments: List<FloatArray>, totalFrames: Int, hop: Int = OVERLAP_HOP): FloatArray {
        val out = FloatArray(totalFrames * 2)
        val weight = FloatArray(totalFrames)
        for ((si, seg) in segments.withIndex()) {
            val startFrame = si * hop / 2 // hop 以采样计，segments 为立体声交错
            val frames = minOf(seg.size / 2, totalFrames - startFrame)
            if (frames <= 0) continue
            for (i in 0 until frames) {
                val idx = (startFrame + i)
                out[idx * 2] += seg[i * 2]
                out[idx * 2 + 1] += seg[i * 2 + 1]
                weight[idx] += 1f
            }
        }
        for (f in 0 until totalFrames) {
            if (weight[f] > 1f) {
                out[f * 2] /= weight[f]
                out[f * 2 + 1] /= weight[f]
            }
        }
        return out
    }

    /** 计算 7.8s 窗的数量（向上取整，最小 1），用于进度与耗时预估。 */
    fun segmentCount(totalSamplesPerChannel: Int): Int =
        ((totalSamplesPerChannel + SEGMENT_SAMPLES - 1) / SEGMENT_SAMPLES).coerceAtLeast(1)

    /**
     * 后处理分流（3.5）：bass / other 可转谱轨喂 Basic Pitch；
     * drums 走 onset + 频段分类 → 节奏型映射；vocals 不转器乐 MIDI，只做段落/进入点分析。
     * 界面口径「可转谱轨出 MIDI + 鼓轨节奏型 + 人声轨结构分析」，禁止承诺 4 轨→4 份 MIDI。
     */
    const val POSTPROC_LABEL = "可转谱轨出 MIDI + 鼓轨节奏型 + 人声轨结构分析"
    fun transcribableStems(): List<String> = listOf(STEM_BASS, STEM_OTHER)
    fun rhythmStems(): List<String> = listOf(STEM_DRUMS)
    fun analysisOnlyStems(): List<String> = listOf(STEM_VOCALS)

    /**
     * 鼓轨 onset + 频段分类 → 节奏型映射（不拿 Basic Pitch 硬出乱音）。
     * 返回节奏型标签：短能量突增密集→"密集鼓点"，稀疏→"稀疏节拍"，平稳→"持续底鼓"。
     */
    fun drumPattern(mono: FloatArray, sampleRate: Int = SAMPLE_RATE): String {
        if (mono.size < sampleRate / 10) return "片段过短"
        val win = sampleRate / 50 // 20ms 一帧
        var onsets = 0
        var prev = 0f
        for (s in 0 until mono.size / win) {
            var sum = 0.0
            for (i in s * win until (s + 1) * win) { val v = mono[i]; sum += v * v }
            val rms = sqrt(sum / win).toFloat()
            if (s > 0 && rms > prev * 1.6f && rms > 0.01f) onsets++
            prev = rms
        }
        val perSec = onsets.toFloat() / (mono.size.toFloat() / sampleRate)
        return when {
            perSec > 6f -> "密集鼓点"
            perSec >= 1.5f -> "稀疏节拍"
            else -> "持续底鼓"
        }
    }

    /** 频段能量比（onset 分类用）：low/mid/high 三段 RMS，返回低频占比。 */
    fun lowBandRatio(mono: FloatArray, sampleRate: Int = SAMPLE_RATE): Float {
        if (mono.isEmpty()) return 0f
        // 简化一极点低通近似 200Hz 以下能量，纯 JVM 可判定，真机推理不依赖它出 MIDI
        val rc = 1f / (2f * PI.toFloat() * 200f)
        val dt = 1f / sampleRate
        val alpha = dt / (rc + dt)
        var lp = 0f
        var low = 0.0
        var total = 0.0
        for (v in mono) {
            lp += alpha * (v - lp)
            low += lp * lp
            total += v * v
        }
        return if (total > 1e-9) (low / total).coerceIn(0.0, 1.0).toFloat() else 0f
    }
}
