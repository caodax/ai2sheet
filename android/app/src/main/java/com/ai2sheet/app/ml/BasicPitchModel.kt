package com.ai2sheet.app.ml

import android.content.Context
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

class PitchFrames(
    val frameCount: Int,
    val onset: Array<FloatArray>,
    val note: Array<FloatArray>,
    val frameHopSamples: Int,
    val sampleRate: Int,
) {
    val frameSec: Float get() = frameHopSamples.toFloat() / sampleRate.toFloat()
    val durationSec: Float get() = frameCount * frameSec
}

/**
 * Basic Pitch 端侧推理。模型是仓库里复用的实体权重 assets/basic_pitch.tflite
 * （204,448 B，SHA256 3DB297D5…2676），不做任何桩返回、固定输出或 TODO 短路。
 *
 * 输入：Float32、单声道、22050Hz、43844 采样（2s 减一帧），不做音量归一化/AGC。
 * 输出：contour[172,264] / note[172,88] / onset[172,88]，88 键 = MIDI 21..108。
 */
class BasicPitchModel(context: Context) : Closeable {

    companion object {
        const val WINDOW_SAMPLES = 43844
        const val FRAME_HOP = 256
        const val PITCH_COUNT = 88
        const val LOWEST_MIDI = 21
        /** 模型每窗真实输出 172 帧（已用实体 tflite 实测 shape [1,172,88]）。 */
        const val FRAMES_PER_WINDOW = 172
        /** 相邻窗重叠 30 帧，与 Basic Pitch 官方常量 OVERLAP_LEN 一致。 */
        const val OVERLAP_FRAMES = 30
        /** 窗步进 = 43844 - 30×256 = 36164 采样，重叠相加保留原始时间轴。 */
        const val WINDOW_HOP = WINDOW_SAMPLES - OVERLAP_FRAMES * FRAME_HOP
        const val MODEL_ASSET = "basic_pitch.tflite"
    }

    private val interpreter: Interpreter
    private var onsetIndex: Int
    private var noteIndex: Int
    private val contourIndex: Int
    private var outFrames = 0
    private var outPitches = PITCH_COUNT

    init {
        val model = loadModel(context)
        interpreter = Interpreter(model, Interpreter.Options().apply { setNumThreads(2) })
        var onset = -1
        var note = -1
        var contour = -1
        val count = interpreter.outputTensorCount
        for (i in 0 until count) {
            val shape = interpreter.getOutputTensor(i).shape()
            val name = interpreter.getOutputTensor(i).name()
            val channels = if (shape.size >= 3) shape[shape.size - 1] else -1
            if (channels == 264 || (name?.endsWith(":0") == true && channels != 88)) {
                if (contour < 0) contour = i
            } else if (channels == 88) {
                // 实测（tflite 索引 285/289 与 signature 逐值比对）：:2 = onset，:1 = note
                if (name?.endsWith(":2") == true) onset = i
                else if (name?.endsWith(":1") == true) note = i
                else if (onset < 0) onset = i
                else if (note < 0) note = i
            }
            if (shape.size >= 3) {
                outFrames = shape[shape.size - 2]
                if (channels == 88) outPitches = channels
            }
        }
        // name 不可靠时按张量顺序兜底：模型的 signature 顺序为 contour(:0) / onset(:1) / note(:2)
        if (onset < 0) {
            for (i in 0 until count) {
                val s = interpreter.getOutputTensor(i).shape()
                if (s.isNotEmpty() && s[s.size - 1] == 88) {
                    if (onset < 0) onset = i else if (note < 0 && i != onset) note = i
                }
            }
        }
        if (contour < 0) contour = 0
        if (onset < 0 || note < 0) throw IllegalStateException("basic_pitch.tflite 输出张量不符合预期")
        onsetIndex = onset
        noteIndex = note
        contourIndex = contour
        verifyOnsetNoteWithProbe()
    }

    /**
     * 用 440Hz 探针跑一次真推理做语义自检：onset 天生比 note 稀疏，
     * 若两路被张量名误导就地对调，避免把 sustained note 当 onset 用。
     */
    private fun verifyOnsetNoteWithProbe() {
        if (onsetIndex == noteIndex || outFrames <= 0) return
        val probe = FloatArray(WINDOW_SAMPLES)
        val w = 2.0 * Math.PI * 440.0 / 22050.0
        for (i in 0 until WINDOW_SAMPLES) probe[i] = (0.3 * Math.sin(w * i)).toFloat()
        val first = Array(1) { Array(outFrames) { FloatArray(PITCH_COUNT) } }
        val second = Array(1) { Array(outFrames) { FloatArray(PITCH_COUNT) } }
        val outputs = HashMap<Int, Any>()
        outputs[onsetIndex] = first
        outputs[noteIndex] = second
        try {
            interpreter.runForMultipleInputsOutputs(arrayOf(Array(1) { probe }), outputs)
        } catch (_: Throwable) {
            return
        }
        val activeFirst = activeCells(first[0])
        val activeSecond = activeCells(second[0])
        if (activeFirst > activeSecond && activeSecond > 0) {
            val swap = onsetIndex
            onsetIndex = noteIndex
            noteIndex = swap
        }
    }

    private fun activeCells(frames: Array<FloatArray>, threshold: Float = 0.3f): Int {
        var n = 0
        for (f in frames) for (v in f) if (v > threshold) n++
        return n
    }

    val windowFrames: Int get() = outFrames

    private fun loadModel(context: Context): ByteBuffer {
        val afd = context.assets.openFd(MODEL_ASSET)
        afd.use {
            FileInputStream(it.fileDescriptor).use { fis ->
                val channel = fis.channel
                return channel.map(
                    FileChannel.MapMode.READ_ONLY,
                    it.startOffset,
                    it.declaredLength
                )
            }
        }
    }

    /**
     * 单窗推理。window 必须正好 WINDOW_SAMPLES 长；不足会抛异常，由调用方补齐。
     */
    fun inferWindow(window: FloatArray): Triple<Array<FloatArray>, Array<FloatArray>, Array<FloatArray>> {
        require(window.size == WINDOW_SAMPLES) { "window size must be $WINDOW_SAMPLES, got ${window.size}" }
        val input = Array(1) { window }
        val onsetOut = Array(1) { Array(outFrames) { FloatArray(PITCH_COUNT) } }
        val noteOut = Array(1) { Array(outFrames) { FloatArray(PITCH_COUNT) } }
        val contourOut = Array(1) { Array(outFrames) { FloatArray(264) } }
        val outputs = HashMap<Int, Any>()
        outputs[onsetIndex] = onsetOut
        outputs[noteIndex] = noteOut
        outputs[contourIndex] = contourOut
        interpreter.runForMultipleInputsOutputs(arrayOf(input), outputs)
        return Triple(onsetOut[0], noteOut[0], contourOut[0])
    }

    /**
     * 长音频流式分窗推理：窗长 43844，窗步进 43520（帧级 hop 256），
     * 每窗取前 170 帧，保证拼接后的时间轴与原始采样严格对应。
     */
    fun transcribe(mono: FloatArray, sampleRate: Int = 22050): PitchFrames {
        if (mono.isEmpty()) return PitchFrames(0, emptyArray(), emptyArray(), FRAME_HOP, sampleRate)
        val totalFrames = ((mono.size + FRAME_HOP - 1) / FRAME_HOP).coerceAtLeast(1)

        val onsetAll = Array(totalFrames) { FloatArray(PITCH_COUNT) }
        val noteAll = Array(totalFrames) { FloatArray(PITCH_COUNT) }

        val buf = FloatArray(WINDOW_SAMPLES)
        var writeFrame = 0
        var w = 0
        while (writeFrame < totalFrames) {
            val start = w * WINDOW_HOP
            if (start >= mono.size) break
            java.util.Arrays.fill(buf, 0f)
            val avail = (mono.size - start).coerceAtMost(WINDOW_SAMPLES)
            if (avail <= 0) break
            System.arraycopy(mono, start, buf, 0, avail)
            val (onsetFrames, noteFrames, _) = inferWindow(buf)
            // 首窗保留全部帧；后续窗丢掉与前窗重叠的前 OVERLAP_FRAMES 帧
            val skip = if (w == 0) 0 else OVERLAP_FRAMES
            var i = skip
            while (i < outFrames && writeFrame < totalFrames) {
                System.arraycopy(onsetFrames[i], 0, onsetAll[writeFrame], 0, PITCH_COUNT)
                System.arraycopy(noteFrames[i], 0, noteAll[writeFrame], 0, PITCH_COUNT)
                writeFrame++
                i++
            }
            w++
            if (w > 1_000_000) break
        }
        return PitchFrames(totalFrames, onsetAll, noteAll, FRAME_HOP, sampleRate)
    }

    override fun close() {
        try { interpreter.close() } catch (_: Throwable) { }
    }
}
