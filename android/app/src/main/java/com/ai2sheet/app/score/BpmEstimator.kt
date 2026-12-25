package com.ai2sheet.app.score

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/**
 * 从 onset 序列估真实 BPM：对候选周期做 onset 脉冲串的自相关（相位无关的余弦和），
 * 再在倍频歧义中按「更接近 100BPM 且得分高」收敛。
 *
 * 不依赖任何 120 常量：估不出稳定节拍时返回 [BpmEstimate.fallback]，并标记 stable=false，
 * UI 必须显示「未测到稳定节拍，默认 120，可手改」。
 */
object BpmEstimator {

    data class BpmEstimate(
        val bpm: Double,
        val stable: Boolean,
        val confidence: Double,
        val method: String,
        val onsetCount: Int,
    ) {
        val bpmInt: Int get() = Math.round(bpm).toInt().coerceIn(20, 300)

        companion object {
            fun fallback(onsetCount: Int): BpmEstimate =
                BpmEstimate(DEFAULT_BPM, false, 0.0, "fallback", onsetCount)
        }
    }

    const val DEFAULT_BPM = 120.0
    private const val MIN_ONSETS = 4
    private const val STABLE_THRESHOLD = 0.32

    fun estimate(notes: List<NoteEvent>): BpmEstimate {
        val onsets = notes.map { it.startSec.toDouble() }.sorted().toDoubleArray()
        return estimateFromOnsets(onsets)
    }

    fun estimateFromOnsets(rawOnsets: DoubleArray): BpmEstimate {
        // 合并 30ms 内的重复 onset（同拍和声）
        val onsets = merge(rawOnsets)
        if (onsets.size < MIN_ONSETS) return BpmEstimate.fallback(onsets.size)

        var bestBpm = DEFAULT_BPM
        var bestScore = -1.0
        var bpm = 40.0
        while (bpm <= 220.0001) {
            val period = 60.0 / bpm
            val s = periodicity(onsets, period)
            if (s > bestScore) { bestScore = s; bestBpm = bpm }
            bpm += 0.25
        }

        // 倍频歧义：在 {÷2, ×1, ×2} 中选落在 70..170 且得分最高者
        val candidates = listOf(bestBpm / 2.0, bestBpm, bestBpm * 2.0)
            .filter { it in 55.0..185.0 }
            .map { it to periodicity(onsets, 60.0 / it) }
        val chosen = candidates.maxByOrNull { it.second } ?: (bestBpm to bestScore)

        var stable = chosen.second >= STABLE_THRESHOLD
        var bpmOut = chosen.first
        var method = "onset-autocorr"
        var conf = chosen.second
        if (!stable) {
            // 余弦自相关会被「正拍+反拍」的八分音符网格相互抵消，改用 IOI（主 onset 间隔）折叠兜底。
            val ioi = ioiBpm(onsets)
            if (ioi != null) {
                bpmOut = ioi
                method = "onset-ioi"
                conf = periodicity(onsets, 60.0 / (ioi * 2.0)).coerceIn(0.0, 1.0)
                stable = true
            }
        }
        if (!stable) { bpmOut = DEFAULT_BPM; conf = 0.0 }
        val bits = (chosen.second * 1000).toInt() / 1000.0
        return BpmEstimate(
            bpm = bpmOut,
            stable = stable,
            confidence = if (stable) bits else 0.0,
            method = method,
            onsetCount = onsets.size,
        )
    }

    /** 主 onset 间隔折叠到 55..185 BPM（八分网格 220 → 110），间隔样本不足返回 null。 */
    private fun ioiBpm(onsets: DoubleArray): Double? {
        if (onsets.size < 4) return null
        val iois = ArrayList<Double>()
        for (i in 1 until onsets.size) {
            val d = onsets[i] - onsets[i - 1]
            if (d > 0.08) iois.add(d)
        }
        if (iois.size < 3) return null
        iois.sort()
        var bpm = 60.0 / iois[iois.size / 2]
        var guard = 0
        while (bpm > 185.0 && guard < 6) { bpm /= 2.0; guard++ }
        while (bpm < 55.0 && guard < 8) { bpm *= 2.0; guard++ }
        return if (bpm in 55.0..185.0) bpm else null
    }

    /** 归一化自相关：1 表示所有 onset 都落在周期网格上。 */
    fun periodicity(onsets: DoubleArray, periodSec: Double): Double {
        if (onsets.size < 2 || periodSec <= 0.0) return 0.0
        var sum = 0.0
        for (i in onsets.indices) {
            for (j in onsets.indices) {
                sum += cos(2.0 * PI * (onsets[i] - onsets[j]) / periodSec)
            }
        }
        return sum / (onsets.size.toDouble() * onsets.size.toDouble())
    }

    private fun merge(raw: DoubleArray): DoubleArray {
        if (raw.isEmpty()) return DoubleArray(0)
        val sorted = raw.sorted()
        val out = ArrayList<Double>(sorted.size)
        var last = Double.NEGATIVE_INFINITY
        for (t in sorted) {
            if (t - last > 0.03) { out.add(t); last = t }
        }
        return out.toDoubleArray()
    }

    /** 手改 BPM 时保持其它字段，仅替换数值并把 stable 置为 false（人工值）。 */
    fun manual(previous: BpmEstimate, bpm: Int): BpmEstimate =
        BpmEstimate(bpm.toDouble().coerceIn(20.0, 300.0), false, 0.0, "manual", previous.onsetCount)

    /** 供测试/调试：判断两个 BPM 是否在容差内。 */
    fun close(a: Double, b: Double, tolerance: Double = 2.0): Boolean = abs(a - b) <= tolerance
}
