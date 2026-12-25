package com.ai2sheet.app.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.nio.ByteOrder

/**
 * 压缩音频（mp3 / m4a / aac / flac / ogg）统一走系统 MediaCodec 解码：
 * ContentResolver 打开 content:// URI，MediaExtractor 拉样本，MediaCodec 出 PCM。
 * 绝不把 URI 当文件路径用。
 */
class CompressedAudioDecoder(private val context: Context) {

    fun decode(uri: Uri): InterleavedPcm {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) {
                throw UnsupportedAudioException("这条文件里没有音频轨")
            }
            extractor.selectTrack(trackIndex)

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            var pcmEncoding = 2 // ENCODING_PCM_16BIT
            if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                pcmEncoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING)
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val outBytes = ByteArrayOutputStream(1 shl 20)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var guardLoops = 0

            while (!outputDone) {
                if (++guardLoops > 2_000_000) throw IllegalStateException("decoder stalled")
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val size = extractor.readSampleData(inBuf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(
                                inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            val arr = ByteArray(info.size)
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            outBuf.get(arr)
                            outBytes.write(arr)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                }
            }

            val raw = outBytes.toByteArray()
            if (raw.isEmpty()) throw UnsupportedAudioException("解出来是空的，文件可能损坏")

            val interleaved: FloatArray = when (pcmEncoding) {
                4 /* ENCODING_PCM_FLOAT */ -> floatFromLe(raw)
                3 /* ENCODING_PCM_8BIT */ -> ByteArray(0).let {
                    val f = FloatArray(raw.size)
                    for (i in raw.indices) {
                        f[i] = PcmConvert.clampToUnit(((raw[i].toInt() and 0xFF) - 128) / 128.0)
                    }
                    f
                }
                else -> {
                    // 16bit 小端
                    val n = raw.size / 2
                    val f = FloatArray(n)
                    for (i in 0 until n) {
                        val lo = raw[i * 2].toInt() and 0xFF
                        val hi = raw[i * 2 + 1].toInt()
                        val s = (hi shl 8) or lo
                        f[i] = PcmConvert.clampToUnit(s / 32768.0)
                    }
                    f
                }
            }
            return InterleavedPcm(interleaved, sampleRate, channels, 16)
        } catch (e: UnsupportedAudioException) {
            throw e
        } finally {
            try { codec?.stop() } catch (_: Throwable) { }
            try { codec?.release() } catch (_: Throwable) { }
            try { extractor.release() } catch (_: Throwable) { }
        }
    }

    private fun floatFromLe(raw: ByteArray): FloatArray {
        val n = raw.size / 4
        val f = FloatArray(n)
        val bb = java.nio.ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until n) {
            val v = bb.getFloat(i * 4)
            f[i] = if (v.isFinite()) PcmConvert.clampToUnit(v.toDouble()) else 0f
        }
        return f
    }
}

class UnsupportedAudioException(message: String) : Exception(message)
