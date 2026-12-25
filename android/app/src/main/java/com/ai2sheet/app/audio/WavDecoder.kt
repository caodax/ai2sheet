package com.ai2sheet.app.audio

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream

/**
 * 纯 JVM 的 RIFF/WAVE 解析：支持 PCM 8/16/24/32bit、IEEE Float32、WAVE_FORMAT_EXTENSIBLE，
 * 任意声道数。不解码 mp3/m4a 等压缩格式（那些走 MediaCodec）。
 */
object WavDecoder {

    fun looksLikeWav(head: ByteArray): Boolean {
        if (head.size < 12) return false
        return head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() &&
            head[2] == 'F'.code.toByte() && head[3] == 'F'.code.toByte() &&
            head[8] == 'W'.code.toByte() && head[9] == 'A'.code.toByte() &&
            head[10] == 'V'.code.toByte() && head[11] == 'E'.code.toByte()
    }

    private fun readFully(input: InputStream, len: Int): ByteArray {
        val buf = ByteArray(len)
        var read = 0
        while (read < len) {
            val n = input.read(buf, read, len - read)
            if (n <= 0) throw EOFException("wav truncated at $read/$len")
            read += n
        }
        return buf
    }

    private fun le16(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun le32(b: ByteArray, o: Int): Long =
        ((b[o].toInt() and 0xFF).toLong()) or
            ((b[o + 1].toInt() and 0xFF).toLong() shl 8) or
            ((b[o + 2].toInt() and 0xFF).toLong() shl 16) or
            ((b[o + 3].toInt() and 0xFF).toLong() shl 24)

    fun decode(input: InputStream): InterleavedPcm {
        val riff = readFully(input, 12)
        if (!looksLikeWav(riff)) throw IllegalArgumentException("not a RIFF/WAVE stream")

        var channels = 0
        var sampleRate = 0
        var bits = 0
        var formatTag = 0

        while (true) {
            val head = readFully(input, 8)
            val id = String(head, 0, 4, Charsets.US_ASCII)
            val size = le32(head, 4)
            if (size < 0 || size > 1_000_000_000L) throw IllegalArgumentException("bad chunk size")
            when (id) {
                "fmt " -> {
                    val fmt = readFully(input, size.toInt())
                    formatTag = le16(fmt, 0)
                    channels = le16(fmt, 2)
                    sampleRate = le32(fmt, 4).toInt()
                    bits = le16(fmt, 14)
                    if (formatTag == 0xFFFE && fmt.size >= 26) {
                        // WAVE_FORMAT_EXTENSIBLE：真实格式在 SubFormat 前两字节
                        formatTag = le16(fmt, 24)
                    }
                    if (size % 2L == 1L) input.read()
                }
                "data" -> {
                    if (channels <= 0 || sampleRate <= 0 || bits <= 0) {
                        throw IllegalArgumentException("wav data before fmt")
                    }
                    val bytesPerSample = bits / 8
                    if (bytesPerSample <= 0) throw IllegalArgumentException("bad bits per sample")
                    val frameBytes = bytesPerSample * channels
                    val totalData = size.toInt()
                    val usable = totalData - (totalData % frameBytes)

                    val chunks = ArrayList<FloatArray>()
                    var remaining = usable
                    val block = frameBytes * 4096
                    while (remaining > 0) {
                        val want = if (remaining >= block) block else remaining
                        val buf = readFully(input, want)
                        chunks.add(convert(buf, want, formatTag, bits))
                        remaining -= want
                    }
                    var total = 0
                    for (c in chunks) total += c.size
                    val all = FloatArray(total)
                    var pos = 0
                    for (c in chunks) {
                        System.arraycopy(c, 0, all, pos, c.size)
                        pos += c.size
                    }
                    return InterleavedPcm(all, sampleRate, channels, bits)
                }
                else -> {
                    // 其它 chunk 直接跳过（含 LIST/INFO 等）
                    var skip = size
                    val junk = ByteArray(8192)
                    while (skip > 0) {
                        val n = input.read(junk, 0, if (skip >= junk.size) junk.size else skip.toInt())
                        if (n <= 0) throw EOFException("wav truncated in chunk $id")
                        skip -= n
                    }
                    if (size % 2 == 1L) input.read()
                }
            }
        }
    }

    private fun convert(buf: ByteArray, len: Int, formatTag: Int, bits: Int): FloatArray =
        when {
            formatTag == 3 && bits == 32 -> PcmConvert.fromFloat32(buf, 0, len)
            formatTag == 1 && bits == 8 -> {
                val out = FloatArray(len)
                for (i in 0 until len) {
                    val u = buf[i].toInt() and 0xFF
                    out[i] = PcmConvert.clampToUnit((u - 128) / 128.0)
                }
                out
            }
            formatTag == 1 && bits == 16 -> PcmConvert.fromInt16(buf, 0, len)
            formatTag == 1 && bits == 24 -> PcmConvert.fromInt24(buf, 0, len)
            formatTag == 1 && bits == 32 -> PcmConvert.fromInt32(buf, 0, len)
            else -> throw IllegalArgumentException("unsupported wav format tag=$formatTag bits=$bits")
        }

    /** 供单测使用：把交错 Float 写成标准 16bit PCM WAV 字节流。 */
    fun encodePcm16(interleaved: FloatArray, sampleRate: Int, channels: Int): ByteArray {
        val dataLen = interleaved.size * 2
        val out = ByteArrayOutputStream(44 + dataLen)
        fun w32(v: Long) {
            out.write((v and 0xFF).toInt()); out.write(((v shr 8) and 0xFF).toInt())
            out.write(((v shr 16) and 0xFF).toInt()); out.write(((v shr 24) and 0xFF).toInt())
        }
        fun w16(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
        fun wstr(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        wstr("RIFF"); w32(36L + dataLen); wstr("WAVE")
        wstr("fmt "); w32(16); w16(1); w16(channels); w32(sampleRate.toLong())
        w32(sampleRate.toLong() * channels * 2); w16(channels * 2); w16(16)
        wstr("data"); w32(dataLen.toLong())
        for (s in interleaved) {
            var v = (s * 32767.0).toInt()
            if (v > 32767) v = 32767
            if (v < -32768) v = -32768
            w16(v)
        }
        return out.toByteArray()
    }
}
