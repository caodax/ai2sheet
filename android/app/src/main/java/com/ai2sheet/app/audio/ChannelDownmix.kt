package com.ai2sheet.app.audio

/**
 * 多声道平均下混为单声道。环绕声等含 LFE 的布局同样按算术平均处理，
 * 不做任何声道权重猜测，保证能量关系可复现。
 */
object ChannelDownmix {

    fun toMono(interleaved: FloatArray, channels: Int): FloatArray {
        if (channels <= 1) return interleaved.copyOf()
        val frames = interleaved.size / channels
        val out = FloatArray(frames)
        for (f in 0 until frames) {
            var acc = 0.0
            val base = f * channels
            for (c in 0 until channels) {
                acc += interleaved[base + c].toDouble()
            }
            out[f] = PcmConvert.clampToUnit(acc / channels)
        }
        return out
    }
}
