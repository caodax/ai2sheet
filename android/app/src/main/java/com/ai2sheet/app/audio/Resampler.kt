package com.ai2sheet.app.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 纯 Kotlin 重采样（Lanczos-3，带抗混叠缩放）。
 * 不依赖 AudioTrack.setPlaybackRate()，不依赖任何播放侧改速能力。
 */
object Resampler {

    private const val A = 3

    private fun lanczos(x: Double): Double {
        if (x == 0.0) return 1.0
        val ax = abs(x)
        if (ax >= A) return 0.0
        val px = PI * x
        return A * sin(px) * sin(px / A) / (px * px)
    }

    fun resample(input: FloatArray, inRate: Int, outRate: Int): FloatArray {
        require(inRate > 0 && outRate > 0) { "invalid sample rate" }
        if (input.isEmpty()) return FloatArray(0)
        if (inRate == outRate) return input.copyOf()

        val ratio = outRate.toDouble() / inRate.toDouble()
        val outLen = (input.size * ratio).roundToInt().coerceAtLeast(1)
        val out = FloatArray(outLen)
        // 降采样时收窄核，抑制镜像/混叠
        val scale = if (ratio < 1.0) ratio else 1.0
        val support = A / scale
        val last = input.size - 1

        for (i in 0 until outLen) {
            val center = i / ratio
            val start = ceil(center - support).toInt()
            val end = floor(center + support).toInt()
            var acc = 0.0
            var wsum = 0.0
            var j = start
            while (j <= end) {
                val d = (center - j) * scale
                val w = lanczos(d)
                if (w != 0.0) {
                    val idx = if (j < 0) 0 else if (j > last) last else j
                    acc += input[idx] * w
                    wsum += w
                }
                j++
            }
            out[i] = if (wsum != 0.0) PcmConvert.clampToUnit(acc / wsum) else 0f
        }
        return out
    }
}
