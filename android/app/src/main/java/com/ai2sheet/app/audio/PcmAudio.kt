package com.ai2sheet.app.audio

/**
 * 解码后的原始交错浮点采样。位深统一转 Float32，取值 [-1, 1]（超出部分 clamp）。
 */
data class InterleavedPcm(
    val samples: FloatArray,
    val sampleRate: Int,
    val channels: Int,
    val sourceBitsPerSample: Int,
) {
    val frameCount: Int get() = if (channels <= 0) 0 else samples.size / channels
}

/**
 * 送入 Basic Pitch 之前的统一结果：单声道、22050Hz、Float32。
 * 22050 只是喂模型前的最后一步重采样目标，与设备采集能力无关。
 */
data class ModelInput(
    val mono: FloatArray,
    val sampleRate: Int = TARGET_SAMPLE_RATE,
    val sourceSampleRate: Int,
    val sourceChannels: Int,
    val sourceBitsPerSample: Int,
    val peak: Float,
    val durationSec: Float,
) {
    companion object {
        const val TARGET_SAMPLE_RATE = 22050
    }
}

object PcmConvert {

    fun clampToUnit(v: Double): Float = when {
        v > 1.0 -> 1f
        v < -1.0 -> -1f
        else -> v.toFloat()
    }

    /** Int16 → Float32，除以 32768，归一化到 [-1,1]。 */
    fun fromInt16(buf: ByteArray, offset: Int, length: Int): FloatArray {
        val n = length / 2
        val out = FloatArray(n)
        var p = offset
        for (i in 0 until n) {
            val lo = buf[p].toInt() and 0xFF
            val hi = buf[p + 1].toInt()
            val s = (hi shl 8) or lo
            out[i] = clampToUnit(s / 32768.0)
            p += 2
        }
        return out
    }

    /** Int24 → Float32（小端，3 字节），除以 8388608。 */
    fun fromInt24(buf: ByteArray, offset: Int, length: Int): FloatArray {
        val n = length / 3
        val out = FloatArray(n)
        var p = offset
        for (i in 0 until n) {
            val b0 = buf[p].toInt() and 0xFF
            val b1 = buf[p + 1].toInt() and 0xFF
            val b2 = buf[p + 2].toInt()
            var v = (b2 shl 16) or (b1 shl 8) or b0
            if ((v and 0x800000) != 0) v = v or -0x1000000
            out[i] = clampToUnit(v / 8388608.0)
            p += 3
        }
        return out
    }

    /** 32 位整数 PCM → Float32，除以 2147483648。 */
    fun fromInt32(buf: ByteArray, offset: Int, length: Int): FloatArray {
        val n = length / 4
        val out = FloatArray(n)
        var p = offset
        for (i in 0 until n) {
            val b0 = buf[p].toInt() and 0xFF
            val b1 = buf[p + 1].toInt() and 0xFF
            val b2 = buf[p + 2].toInt() and 0xFF
            val b3 = buf[p + 3].toInt()
            val v = (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
            out[i] = clampToUnit(v / 2147483648.0)
            p += 4
        }
        return out
    }

    /** IEEE Float32 小端 → Float32，本身已在 [-1,1]，超界 clamp。 */
    fun fromFloat32(buf: ByteArray, offset: Int, length: Int): FloatArray {
        val n = length / 4
        val out = FloatArray(n)
        var p = offset
        for (i in 0 until n) {
            val b0 = buf[p].toInt() and 0xFF
            val b1 = buf[p + 1].toInt() and 0xFF
            val b2 = buf[p + 2].toInt() and 0xFF
            val b3 = buf[p + 3].toInt() and 0xFF
            val bits = (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
            val f = java.lang.Float.intBitsToFloat(bits)
            out[i] = if (f.isFinite()) clampToUnit(f.toDouble()) else 0f
            p += 4
        }
        return out
    }

    fun peakOf(samples: FloatArray): Float {
        var p = 0f
        for (s in samples) {
            val a = if (s < 0f) -s else s
            if (a > p) p = a
        }
        return p
    }
}
