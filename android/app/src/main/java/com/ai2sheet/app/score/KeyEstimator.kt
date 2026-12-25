package com.ai2sheet.app.score

import kotlin.math.sqrt

/**
 * 调号估计：音级（pitch class）时长直方图 + Krumhansl-Schmuckler 24 调模板相关。
 *
 * 明确禁止把「单个纯音」的估计当作结论：音级种类 < [MIN_DISTINCT_PCS] 时直接判为不可估计，
 * 返回默认 C 大调并标记 estimated=false（UI 标「无法估计，默认 C，可手改」）。
 * 440Hz 单音曾被外部工具误判成 D 大调，这里从算法层面就不允许出现该结论。
 */
object KeyEstimator {

    data class KeyEstimate(
        val fifths: Int,
        val tonicPc: Int,
        val minor: Boolean,
        val estimated: Boolean,
        val confidence: Double,
        val distinctPcs: Int,
        val method: String,
    ) {
        val label: String get() = KeySignatureTable.labelOf(fifths, minor)

        companion object {
            fun defaultC(distinctPcs: Int): KeyEstimate =
                KeyEstimate(0, 0, false, false, 0.0, distinctPcs, "fallback")
        }
    }

    private val MAJOR = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val MINOR = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    private const val MIN_DISTINCT_PCS = 4
    private const val MIN_NOTES = 5
    private const val MIN_DURATION_SEC = 1.0
    private const val MIN_CONFIDENCE = 0.02

    fun estimate(notes: List<NoteEvent>): KeyEstimate {
        val hist = DoubleArray(12)
        var total = 0.0
        for (n in notes) {
            val w = n.durationSec.toDouble().coerceAtLeast(0.05)
            hist[n.pitchClass] += w
            total += w
        }
        val distinct = hist.count { it > 0.0 }
        if (notes.size < MIN_NOTES || distinct < MIN_DISTINCT_PCS || total < MIN_DURATION_SEC) {
            return KeyEstimate.defaultC(distinct)
        }

        var best = 0.0
        var second = 0.0
        var bestPc = 0
        var bestMinor = false
        for (pc in 0 until 12) {
            val cm = corr(hist, rotate(MAJOR, pc))
            val cn = corr(hist, rotate(MINOR, pc))
            if (cm > best) { second = best; best = cm; bestPc = pc; bestMinor = false }
            else if (cm > second) second = cm
            if (cn > best) { second = best; best = cn; bestPc = pc; bestMinor = true }
            else if (cn > second) second = cn
        }

        val confidence = best - second
        val ok = confidence >= MIN_CONFIDENCE
        if (!ok) return KeyEstimate(0, 0, false, false, confidence, distinct, "krumhansl-lowconf")

        val fifths = KeySignatureTable.fifthsOf(bestPc, bestMinor)
        return KeyEstimate(fifths, bestPc, bestMinor, true, confidence, distinct, "krumhansl")
    }

    private fun rotate(profile: DoubleArray, tonicPc: Int): DoubleArray {
        val out = DoubleArray(12)
        for (i in 0 until 12) out[i] = profile[((i - tonicPc) % 12 + 12) % 12]
        return out
    }

    private fun corr(a: DoubleArray, b: DoubleArray): Double {
        val n = 12.0
        val ma = a.sum() / n
        val mb = b.sum() / n
        var num = 0.0
        var da = 0.0
        var db = 0.0
        for (i in 0 until 12) {
            val x = a[i] - ma
            val y = b[i] - mb
            num += x * y
            da += x * x
            db += y * y
        }
        val den = sqrt(da * db)
        return if (den <= 1e-9) 0.0 else num / den
    }
}
