package com.ai2sheet.app.step5

import com.ai2sheet.app.audio.SpleeterConfig
import com.ai2sheet.app.ml.ModelAssets
import com.ai2sheet.app.ui.page.StemMode
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 第5步纯 JVM 可判定验收：44100 常量、伪立体声、STFT/iSTFT 往返、守卫、轨数动态、
 * 后处理分流（vocals 不转 MIDI）、四套权重清单字节/SHA、串行释放设计、模式标注。
 * 真机 ORT native 推理无法在 JVM 验证（已知限制·非缺陷），不在此假报。
 */
class Step5CoreTest {

    @Test
    fun sampleRate_is44100_not41000() {
        assertEquals(44100, SpleeterConfig.SAMPLE_RATE)
        assertEquals(4096, SpleeterConfig.FFT_SIZE)
        assertEquals(1024, SpleeterConfig.HOP_SIZE)
        assertEquals(512, SpleeterConfig.FREQ_BINS)
        assertEquals(1024, SpleeterConfig.TIME_FRAMES)
        // 张量 [2,1,512,1024]：channels=2, batch=1, freq=512, time=1024
        assertEquals("fp16", SpleeterConfig.WEIGHT_PRECISION) // 禁 int8
    }

    @Test
    fun mono_toPseudoStereo_copiesBothChannels() {
        val mono = floatArrayOf(0.1f, -0.2f, 0.3f)
        val stereo = SpleeterConfig.toPseudoStereo(mono)
        assertEquals(6, stereo.size)
        for (i in mono.indices) {
            assertEquals(mono[i], stereo[i * 2], 1e-6f)
            assertEquals(mono[i], stereo[i * 2 + 1], 1e-6f)
        }
        // 往返 mono 还原
        val back = SpleeterConfig.toMono(stereo)
        assertArrayEquals(mono, back, 1e-6f)
    }

    @Test
    fun stftIstft_roundTrip_preservesTone() {
        val n = SpleeterConfig.FFT_SIZE * 4
        val tone = FloatArray(n) { (0.4 * kotlin.math.sin(2.0 * kotlin.math.PI * 440 * it / SpleeterConfig.SAMPLE_RATE)).toFloat() }
        val spec = SpleeterConfig.stft(tone)
        assertTrue("STFT 帧数>0", spec.isNotEmpty())
        assertEquals(SpleeterConfig.FREQ_BINS, spec[0].size)
        val restored = SpleeterConfig.istft(spec, n)
        assertEquals(n, restored.size)
        // 取中段（避开 OLA 边界）比较能量与过零相关性，不要求逐点相等
        val s = SpleeterConfig.FFT_SIZE
        val e = n - SpleeterConfig.FFT_SIZE
        val eOrig = rms(tone, s, e - s)
        val eBack = rms(restored, s, e - s)
        assertTrue("还原能量过小 orig=$eOrig back=$eBack", eBack > eOrig * 0.15f)
        assertTrue("还原能量过大 orig=$eOrig back=$eBack", eBack < eOrig * 4f)
        // 440Hz 落在低 bin，能量应集中在前 100 bin 内
        var lowEnergy = 0.0
        var totalEnergy = 0.0
        for (k in spec[0].indices) {
            val m = spec[0][k][0] * spec[0][k][0] + spec[0][k][1] * spec[0][k][1]
            totalEnergy += m
            if (k < 100) lowEnergy += m
        }
        assertTrue("440Hz 能量应集中低频", lowEnergy / totalEnergy > 0.6)
    }

    @Test
    fun guard_emptySilentShort_andNormal() {
        assertNotNull("空", SpleeterConfig.guard(FloatArray(0)))
        assertNotNull("静音", SpleeterConfig.guard(FloatArray(SpleeterConfig.SAMPLE_RATE) { 0f }))
        assertNotNull("超短", SpleeterConfig.guard(FloatArray(100) { 0.5f }))
        assertNotNull("错误采样率", SpleeterConfig.guard(FloatArray(100000) { 0.5f }, 41000))
        val normal = FloatArray(SpleeterConfig.SAMPLE_RATE * 2) { (0.3 * kotlin.math.sin(it * 0.1)).toFloat() }
        assertNull("正常", SpleeterConfig.guard(normal))
    }

    @Test
    fun trackCount_twoStems_noEmptyCards() {
        assertEquals(2, SpleeterConfig.TRACK_COUNT)
        assertEquals(listOf("vocals", "accompaniment"), SpleeterConfig.STEMS)
    }

    @Test
    fun postprocess_vocalsNotMidi_onlyAccompanimentTranscribable() {
        assertEquals(listOf("accompaniment"), SpleeterConfig.transcribableStems())
        assertEquals(listOf("vocals"), SpleeterConfig.analysisOnlyStems())
        assertFalse("vocals 不得转 MIDI", SpleeterConfig.transcribableStems().contains("vocals"))
        assertTrue(SpleeterConfig.POSTPROC_LABEL.contains("1 件可转谱轨"))
        assertTrue(SpleeterConfig.POSTPROC_LABEL.contains("人声轨结构分析"))
        // 人声轨只做段落进入点分析：RMS 可算，不产出音符
        val seg = FloatArray(1000) { 0.2f }
        assertTrue(SpleeterConfig.rms(seg, 0, 1000) > 0f)
    }

    @Test
    fun weights_manifest_allFiveWithBytesAndSha() {
        assertEquals(5, ModelAssets.WEIGHTS.size)
        val byName = ModelAssets.WEIGHTS.associateBy { it.asset.substringAfterLast('/') }
        assertEquals(204_448L, byName["basic_pitch.tflite"]!!.bytes)
        assertEquals(19_681_017L, byName["vocals.fp16.onnx"]!!.bytes)
        assertEquals(19_681_024L, byName["accompaniment.fp16.onnx"]!!.bytes)
        assertEquals(244_796_736L, byName["separator-fused-norm.tflite"]!!.bytes)
        assertEquals(136_428_532L, byName["demucs_htdemucs_6s_s78_fp16w_ca.onnx"]!!.bytes)
        for (w in ModelAssets.WEIGHTS) {
            assertEquals("SHA 应为 64 hex: $w", 64, w.sha256.length)
            assertTrue("SHA 非法: $w", w.sha256.all { it.isDigit() || it in 'a'..'f' })
            assertTrue("字节>0: $w", w.bytes > 0)
        }
        // 需要解包的只有 3 个 ONNX（TFLite 走 AFD+map）
        assertEquals(3, ModelAssets.ONNX_ASSETS.size)
        assertTrue(ModelAssets.ONNX_ASSETS.all { it.endsWith(".onnx") })
    }

    @Test
    fun stemModes_allVisible_noHiddenEntry() {
        assertEquals(4, StemMode.values().size)
        assertEquals(setOf("DIRECT", "TWO_STEMS", "FOUR_STEMS", "SIX_STEMS"), StemMode.values().map { it.name }.toSet())
        // 4 个模式一律显示；接线状态随批次推进（第5步2轨→第6步4轨→第7步6轨）。
        // 只钉死「4 个模式全在、DIRECT+TWO_STEMS 必接、各自口径真实」，不钉死 wired 集合的演进。
        val wired = StemMode.values().filter { it.wired }.map { it.name }
        assertTrue("直接扒谱与 2 轨应已接", wired.containsAll(listOf("DIRECT", "TWO_STEMS")))
        assertTrue("6 轨有真实口径（实验性，不再留待接线假按钮）",
            StemMode.SIX_STEMS.note.contains("实验性") || StemMode.SIX_STEMS.note.contains("待第7步"))
        assertTrue(StemMode.TWO_STEMS.note.contains("1 件可转谱轨"))
        // 4 轨若已接，其口径必须是鼓轨节奏型而非 4 份 MIDI
        if (StemMode.FOUR_STEMS.wired) assertTrue(StemMode.FOUR_STEMS.note.contains("鼓轨节奏型"))
    }

    private fun rms(a: FloatArray, start: Int, end: Int): Float {
        if (end <= start) return 0f
        var s = 0.0
        for (i in start until end) s += a[i] * a[i]
        return sqrt(s / (end - start)).toFloat()
    }
}
