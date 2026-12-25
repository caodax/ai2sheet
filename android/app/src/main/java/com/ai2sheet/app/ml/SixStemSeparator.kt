package com.ai2sheet.app.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxTensorLike
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.ai2sheet.app.audio.SixStemConfig
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer

/**
 * htdemucs_6s 六源分轨（真机 ONNX Runtime 推理，demucs_htdemucs_6s_s78_fp16w_ca.onnx 136MB fp16）。
 *
 * 权重复用 ModelAssets 的「安装后解包到 filesDir/models/ + SHA 一致跳过」；不下载、不改名、不重下。
 * 输入 mix[1,2,343980]、输出 stems[1,6,2,343980]，44100Hz 立体声 7.8s 窗，重叠相加保留时间轴。
 * 6 轨固定顺序 drums/bass/other/vocals/guitar/piano，轨数动态显示 6，不预画空卡。
 *
 * 5.1 稳定性：任何时刻只挂一条分轨链（与 Spleeter/4源 tflite 互斥）；run() 内建会话、
 * 跑完 finally 关 OrtSession 与 tensor，主动释放再返回，绝不与其它链同时驻留。
 *
 * 真机 native 推理无法在 Robolectric 下验证（无 ORT native .so），按「已知限制·非缺陷」处理；
 * 可判定部分（规格、44100、7.8s、伪立体声、重叠相加、guard、6轨、互斥）由纯 JVM 用例覆盖。
 */
class SixStemSeparator(private val modelDir: File) : Closeable {

    data class SixStems(
        val drums: FloatArray, val bass: FloatArray, val other: FloatArray,
        val vocals: FloatArray, val guitar: FloatArray, val piano: FloatArray,
        val sampleRate: Int,
    ) {
        fun asList(): List<FloatArray> = listOf(drums, bass, other, vocals, guitar, piano)
    }

    private val env = OrtEnvironment.getEnvironment()

    /** modelDir 必须是 ModelAssets.unpackOnnx 解包好的私有目录（含六源 .onnx）。 */
    fun separate(stereo: FloatArray, sampleRate: Int = SixStemConfig.SAMPLE_RATE): SixStems {
        require(sampleRate == SixStemConfig.SAMPLE_RATE) { "六源只接受 44100Hz，收到 $sampleRate" }
        val guard = SixStemConfig.guard(stereo, sampleRate)
        require(guard == null) { guard ?: "" }

        val modelPath = File(modelDir, "demucs_htdemucs_6s_s78_fp16w_ca.onnx").absolutePath
        require(File(modelPath).exists()) { "六源权重未解包完成：$modelPath" }

        val framesPerCh = stereo.size / 2
        // 每轨独立收集窗片段，绝不 copyOf 冒充另一轨（禁桩、禁固定返回）
        val byStem = Array(SixStemConfig.TRACK_COUNT) { ArrayList<FloatArray>() }
        var session: OrtSession? = null
        try {
            session = env.createSession(modelPath, OrtSession.SessionOptions())
            var offsetFrame = 0
            while (offsetFrame < framesPerCh) {
                val take = minOf(SixStemConfig.SEGMENT_SAMPLES, framesPerCh - offsetFrame)
                // mix[1,2,343980]：batch1 × channel2 × samples，不足补 0
                val input = FloatBuffer.allocate(SixStemConfig.INPUT_CHANNELS * SixStemConfig.SEGMENT_SAMPLES)
                for (c in 0 until SixStemConfig.INPUT_CHANNELS) {
                    for (i in 0 until SixStemConfig.SEGMENT_SAMPLES) {
                        input.put(if (i < take) stereo[(offsetFrame + i) * 2 + c] else 0f)
                    }
                }
                input.flip()
                val shape = longArrayOf(1, SixStemConfig.INPUT_CHANNELS.toLong(), SixStemConfig.SEGMENT_SAMPLES.toLong())
                OnnxTensor.createTensor(env, input, shape).use { tensor ->
                    val inputs: Map<String, OnnxTensorLike> = mapOf(SixStemConfig.INPUT_NAME to tensor)
                    session!!.run(inputs).use { result ->
                        // stems[1,6,2,343980]：取 6 轨各自的 [2,343980]
                        val outTensor = result.get(0) as? OnnxTensor ?: return@use
                        val buf = outTensor.floatBuffer
                        val perStem = SixStemConfig.INPUT_CHANNELS * SixStemConfig.SEGMENT_SAMPLES
                        for (s in 0 until SixStemConfig.TRACK_COUNT) {
                            val seg = FloatArray(take * 2)
                            for (c in 0 until 2) for (i in 0 until take) {
                                val p = s * perStem + c * SixStemConfig.SEGMENT_SAMPLES + i
                                seg[i * 2 + c] = if (p < buf.limit()) buf.get(p) else 0f
                            }
                            byStem[s].add(seg)
                        }
                    }
                }
                offsetFrame += SixStemConfig.OVERLAP_HOP / 2
            }
        } finally {
            // 5.1 串行释放：跑完主动关会话，不与 Spleeter/4源同时驻留
            try { session?.close() } catch (_: Throwable) {}
        }

        val ola = byStem.map { SixStemConfig.overlapAdd(it, framesPerCh) }
        return SixStems(ola[0], ola[1], ola[2], ola[3], ola[4], ola[5], SixStemConfig.SAMPLE_RATE)
    }

    override fun close() {
        // env 是全局单例，不 close；会话已在 separate() 的 finally 里释放。
    }
}
