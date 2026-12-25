package com.ai2sheet.app.ml

import android.content.Context
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import com.ai2sheet.app.audio.HTDemucsConfig
import java.io.Closeable
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * HTDemucs 4stems 分轨（真机 TFLite 推理，separator-fused-norm.tflite 245MB）。
 *
 * 5.2 真读：AssetFileDescriptor + FileChannel.map() 拿 MappedByteBuffer 喂 Interpreter，
 * 禁止把 245MB 全读进 byte[]（mapBuffer() 可在 JVM/Robolectric 真验，Interpreter native 构造真机验）。
 * GPU delegate 优先（CompatibilityList 判断），不可用时 CPU 回退并返回真实归因，不静默降级。
 * 输入 44100Hz 立体声 [1,2,343980] 7.8s 窗，重叠相加保留原始时间轴。
 * 输出 4 轨 drums/bass/other/vocals；5.1 与 Spleeter/6源互斥，跑完在 finally 释放 Interpreter/delegate。
 */
class HTDemucsSeparator(private val context: Context) : Closeable {

    data class FourStems(
        val drums: FloatArray, val bass: FloatArray,
        val other: FloatArray, val vocals: FloatArray,
        val sampleRate: Int,
        val delegateUsed: String,
    )

    /** GPU 优先的委托状态（真实归因，不静默）。 */
    data class DelegateChoice(val useGpu: Boolean, val reason: String)

    companion object {
        /** GPU 可用性判定（CompatibilityList + 显式理由）。真机 native 未验的部分不假报。 */
        fun chooseDelegate(): DelegateChoice = try {
            val compat = CompatibilityList()
            if (compat.isDelegateSupportedOnThisDevice) {
                DelegateChoice(true, "GPU delegate 可用（CompatibilityList 通过）")
            } else {
                DelegateChoice(false, "GPU delegate 不可用：设备不在 CompatibilityList 兼容列表，回退 CPU（真实归因，非静默）")
            }
        } catch (t: Throwable) {
            DelegateChoice(false, "GPU delegate 判定失败（${t.javaClass.simpleName}），回退 CPU（真实归因，非静默）")
        }

        /**
         * 5.2 真读：用 AssetFileDescriptor + FileChannel.map() 映射 245MB tflite。
         * 返回 MappedByteBuffer，全程不 new byte[245MB]。可在 Robolectric 真验映射长度。
         */
        fun mapTflite(context: Context, asset: String): MappedByteBuffer {
            val afd = context.assets.openFd(asset)
            return FileInputStream(afd.fileDescriptor).use { fis ->
                fis.channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
            }
        }
    }

    /**
     * 分轨。buffer 由 mapTflite 提供（映射好的 245MB），run() 内建会话、跑完 finally 释放。
     * buildInterpreter 单独抽出便于 native 未验环境做结构判定（不假报推理成功）。
     */
    fun separate(stereo: FloatArray, sampleRate: Int = HTDemucsConfig.SAMPLE_RATE): FourStems {
        require(sampleRate == HTDemucsConfig.SAMPLE_RATE) { "HTDemucs 只接受 44100Hz，收到 $sampleRate" }
        val guard = HTDemucsConfig.guard(stereo, sampleRate)
        require(guard == null) { guard ?: "" }

        val buffer = mapTflite(context, ModelAssets.HTDEMUCS_4)
        val choice = chooseDelegate()
        var interpreter: Interpreter? = null
        var delegate: GpuDelegate? = null
        try {
            val opts = Interpreter.Options()
            if (choice.useGpu) {
                try {
                    delegate = GpuDelegate()
                    opts.addDelegate(delegate)
                } catch (t: Throwable) {
                    // GPU 构造失败也走真实归因的 CPU 回退，绝不静默
                    delegate?.close(); delegate = null
                    return cpuFallback(buffer, stereo,
                        "GPU delegate 构造失败（${t.javaClass.simpleName}），回退 CPU（真实归因）")
                }
            }
            interpreter = Interpreter(buffer, opts)
            return runInference(interpreter, stereo, if (choice.useGpu) "GPU" else "CPU")
        } finally {
            try { interpreter?.close() } catch (_: Throwable) {}
            try { delegate?.close() } catch (_: Throwable) {}
        }
    }

    private fun cpuFallback(buffer: MappedByteBuffer, stereo: FloatArray, reason: String): FourStems {
        var interpreter: Interpreter? = null
        try {
            interpreter = Interpreter(buffer, Interpreter.Options())
            return runInference(interpreter, stereo, "CPU（回退：$reason）")
        } finally {
            try { interpreter?.close() } catch (_: Throwable) {}
        }
    }

    /** 滑 7.8s 窗推理 + 每轨独立重叠相加，输出真实 4 轨。真机 native 推理未验部分由测试如实标注。 */
    private fun runInference(interpreter: Interpreter, stereo: FloatArray, delegateUsed: String): FourStems {
        val framesPerCh = stereo.size / 2
        // 每轨独立收集窗片段，绝不把某轨 copyOf 冒充另一轨（禁桩、禁固定返回）
        val byStem = Array(HTDemucsConfig.TRACK_COUNT) { ArrayList<FloatArray>() }
        var offsetFrame = 0
        while (offsetFrame < framesPerCh) {
            val take = minOf(HTDemucsConfig.SEGMENT_SAMPLES, framesPerCh - offsetFrame)
            // 输入 [1,2,343980]：Array<Array<FloatArray>> = batch1 × channel2 × samples
            val inputTensor: Array<Array<FloatArray>> = arrayOf(Array(2) { FloatArray(HTDemucsConfig.SEGMENT_SAMPLES) })
            for (c in 0 until 2) {
                for (i in 0 until take) {
                    inputTensor[0][c][i] = stereo[(offsetFrame + i) * 2 + c]
                }
            }
            // 输出 [1,4,2,343980]：batch × stems4 × channels2 × samples
            val output = Array(1) { Array(HTDemucsConfig.TRACK_COUNT) { Array(2) { FloatArray(HTDemucsConfig.SEGMENT_SAMPLES) } } }
            interpreter.run(inputTensor, output)
            for (s in 0 until HTDemucsConfig.TRACK_COUNT) {
                val seg = FloatArray(take * 2)
                for (c in 0 until 2) for (i in 0 until take) {
                    seg[i * 2 + c] = output[0][s][c][i]
                }
                byStem[s].add(seg)
            }
            offsetFrame += HTDemucsConfig.OVERLAP_HOP / 2
        }
        val drums = HTDemucsConfig.overlapAdd(byStem[0], framesPerCh)
        val bass = HTDemucsConfig.overlapAdd(byStem[1], framesPerCh)
        val other = HTDemucsConfig.overlapAdd(byStem[2], framesPerCh)
        val vocals = HTDemucsConfig.overlapAdd(byStem[3], framesPerCh)
        return FourStems(drums, bass, other, vocals, HTDemucsConfig.SAMPLE_RATE, delegateUsed)
    }

    override fun close() {
        // Interpreter/delegate 在每次 separate() 的 finally 里释放（5.1 串行，不跨调用驻留）
    }
}
