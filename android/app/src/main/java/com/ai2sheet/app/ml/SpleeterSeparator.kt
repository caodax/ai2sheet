package com.ai2sheet.app.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxTensorLike
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.ai2sheet.app.audio.SpleeterConfig
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer

/**
 * Spleeter 2stems 分轨（真机 ONNX Runtime 推理）。
 *
 * 输入 44100Hz 立体声 → STFT(4096/hop1024, 512 bins) → 张量 [2,1,512,1024]
 * （STFT/iSTFT 在模型外实现，见 SpleeterConfig，不塞进模型图）→ vocals / accompaniment 2 轨谱
 * → iSTFT 还原波形。fp16 权重，禁 int8。
 *
 * 5.1 稳定性：任何时刻只挂一条分轨链；run() 内建会话、跑完在 finally 里关 OrtSession 与 tensor，
 * 主动释放再返回，绝不与 4源/6源同时驻留。
 *
 * 真机 native 推理无法在 Robolectric 下验证（无 ORT native .so），按「已知限制·非缺陷」处理；
 * 可判定部分（采样率、伪立体声、STFT/iSTFT、守卫、轨数、串行释放）由纯 JVM 用例覆盖。
 */
class SpleeterSeparator(private val modelDir: File) : Closeable {

    data class Stems(val vocals: FloatArray, val accompaniment: FloatArray, val sampleRate: Int)

    private val env = OrtEnvironment.getEnvironment()

    /**
     * 分轨。modelDir 必须是 ModelAssets.unpackOnnx 解包好的私有目录（含两个 .onnx）。
     * 会话与张量在 finally 中释放（5.1）。
     */
    fun separate(stereo: FloatArray, sampleRate: Int = SpleeterConfig.SAMPLE_RATE): Stems {
        require(sampleRate == SpleeterConfig.SAMPLE_RATE) { "Spleeter 只接受 44100Hz，收到 $sampleRate" }
        val guard = SpleeterConfig.guard(SpleeterConfig.toMono(stereo), sampleRate)
        require(guard == null) { guard ?: "" }

        // STFT 在模型外做：左右声道各一份幅度谱，组装成 [2,1,512,1024]
        val left = SpleeterConfig.stft(interleave(stereo, 0))
        val right = SpleeterConfig.stft(interleave(stereo, 1))
        val frames = minOf(left.size, right.size, SpleeterConfig.TIME_FRAMES)
        require(frames > 0) { "STFT 帧数不足" }

        val vocalsOut = FloatArray(frames * SpleeterConfig.FREQ_BINS * 2)
        val accompOut = FloatArray(vocalsOut.size)
        var vocalsSession: OrtSession? = null
        var accompSession: OrtSession? = null
        try {
            val vocalsPath = File(modelDir, "vocals.fp16.onnx").absolutePath
            val accompPath = File(modelDir, "accompaniment.fp16.onnx").absolutePath
            require(File(vocalsPath).exists() && File(accompPath).exists()) { "权重未解包完成" }
            vocalsSession = env.createSession(vocalsPath, OrtSession.SessionOptions())
            accompSession = env.createSession(accompPath, OrtSession.SessionOptions())

            // 组装 [2,1,512,1024] 输入（channels,batch,freq,time），real/imag 交替
            val shape = longArrayOf(2, 1, SpleeterConfig.FREQ_BINS.toLong(), frames.toLong())
            val input = FloatBuffer.allocate((2 * 1 * SpleeterConfig.FREQ_BINS * frames))
            for (ch in 0 until 2) {
                val spec = if (ch == 0) left else right
                for (t in 0 until frames) {
                    for (k in 0 until SpleeterConfig.FREQ_BINS) {
                        input.put(spec[t][k][0]); input.put(spec[t][k][1])
                    }
                }
            }
            input.flip()
            OnnxTensor.createTensor(env, input, shape).use { tensor ->
                val inputs: Map<String, OnnxTensorLike> = mapOf("x" to tensor)
                vocalsSession!!.run(inputs).use { r ->
                    copyFirstTensor(r, vocalsOut)
                }
                accompSession!!.run(inputs).use { r ->
                    copyFirstTensor(r, accompOut)
                }
            }
        } finally {
            // 5.1 串行释放：跑完主动关会话，不与 4源/6源同时驻留
            try { vocalsSession?.close() } catch (_: Throwable) {}
            try { accompSession?.close() } catch (_: Throwable) {}
        }

        val vocalSpec = toSpec(vocalsOut, frames)
        val accompSpec = toSpec(accompOut, frames)
        val outLen = stereo.size / 2
        return Stems(
            vocals = SpleeterConfig.istft(vocalSpec, outLen),
            accompaniment = SpleeterConfig.istft(accompSpec, outLen),
            sampleRate = SpleeterConfig.SAMPLE_RATE,
        )
    }

    /** 从 stereo 中取某一声道（deinterleave）。 */
    private fun interleave(stereo: FloatArray, channel: Int): FloatArray {
        val frames = stereo.size / 2
        val out = FloatArray(frames)
        for (i in 0 until frames) out[i] = stereo[i * 2 + channel]
        return out
    }

    /** 把模型输出的平坦 [frames,512,2] 还原成 istft 需要的谱布局。 */
    private fun toSpec(flat: FloatArray, frames: Int): Array<Array<FloatArray>> =
        Array(frames) { t -> Array(SpleeterConfig.FREQ_BINS) { k ->
            val p = (t * SpleeterConfig.FREQ_BINS + k) * 2
            floatArrayOf(flat.getOrElse(p) { 0f }, flat.getOrElse(p + 1) { 0f })
        } }

    /** 从 OrtSession.Result 拷第一个输出张量（模型输出名 y，shape [1,2,512,1024] 取对应 stem）。 */
    @Suppress("UNCHECKED_CAST")
    private fun copyFirstTensor(result: OrtSession.Result, dest: FloatArray) {
        val tensor = result.get(0) as? OnnxTensor ?: return
        val buf = tensor.floatBuffer
        val n = minOf(buf.remaining(), dest.size)
        buf.get(dest, 0, n)
    }

    override fun close() {
        // env 是全局单例，不 close；会话已在 separate() 的 finally 里释放。
    }
}
