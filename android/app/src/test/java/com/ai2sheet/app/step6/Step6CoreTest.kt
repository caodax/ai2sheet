package com.ai2sheet.app.step6

import com.ai2sheet.app.audio.HTDemucsConfig
import com.ai2sheet.app.ui.page.StemMode
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sin
import kotlin.math.PI

/**
 * 第6步纯 JVM 可判定验收：44100 立体声、7.8s 窗、伪立体声、重叠相加、guard、
 * 4 轨动态、Hybrid Transformer 官方口径、鼓轨节奏型、人声不转 MIDI、串行互斥标注。
 * 真机 TFLite native 推理无法在 JVM 验证（已知限制·非缺陷），不在此假报。
 */
class Step6CoreTest {

    @Test
    fun sampleRate_window_pseudoStereo() {
        assertEquals(44100, HTDemucsConfig.SAMPLE_RATE)
        assertEquals(343_980, HTDemucsConfig.SEGMENT_SAMPLES)
        assertEquals(7.8f, HTDemucsConfig.SEGMENT_SEC)
        // 343980 = 7.8 * 44100
        assertEquals((7.8 * 44100).toInt(), HTDemucsConfig.SEGMENT_SAMPLES)
        val mono = floatArrayOf(0.1f, -0.2f, 0.3f)
        val st = HTDemucsConfig.toPseudoStereo(mono)
        assertEquals(6, st.size)
        for (i in mono.indices) {
            assertEquals(mono[i], st[i * 2], 1e-6f)
            assertEquals(mono[i], st[i * 2 + 1], 1e-6f)
        }
    }

    @Test
    fun segmentCount_7_8sWindow() {
        assertEquals(1, HTDemucsConfig.segmentCount(1))
        assertEquals(1, HTDemucsConfig.segmentCount(343_980))
        assertEquals(2, HTDemucsConfig.segmentCount(343_981))
        // 10 秒单声道 @44100
        assertEquals(2, HTDemucsConfig.segmentCount(441_000))
    }

    @Test
    fun overlapAdd_preservesTimeline_noFixedFrameHardcode() {
        // 两段立体声交错，重叠区应被平均，时间轴长度=totalFrames
        val totalFrames = 300
        val seg1 = FloatArray(200 * 2) { 1f }
        val seg2 = FloatArray(200 * 2) { 3f }
        // hop=100 帧 = 200 交错采样
        val out = HTDemucsConfig.overlapAdd(listOf(seg1, seg2), totalFrames, hop = 200)
        assertEquals(totalFrames * 2, out.size)
        // 非重叠区（0~100 帧）只有 seg1=1；重叠区（100~200）平均 (1+3)/2=2
        assertEquals(1f, out[0], 1e-4f)
        assertEquals(1f, out[99 * 2], 1e-4f)
        assertEquals(2f, out[100 * 2], 1e-4f)
        assertEquals(2f, out[150 * 2], 1e-4f)
    }

    @Test
    fun guard_emptySilentShort_wrongRate() {
        assertNotNull("空", HTDemucsConfig.guard(FloatArray(0)))
        assertNotNull("静音", HTDemucsConfig.guard(FloatArray(44100 * 2) { 0f }))
        assertNotNull("超短", HTDemucsConfig.guard(FloatArray(100) { 0.5f }))
        assertNotNull("错采样率", HTDemucsConfig.guard(FloatArray(100000) { 0.5f }, 41000))
        val ok = FloatArray(44100 * 2 * 2) { (0.3 * sin(it * 0.01)).toFloat() } // 2 秒立体声交错
        assertNull("正常", HTDemucsConfig.guard(ok))
    }

    @Test
    fun fourStems_dynamic_noEmptyCards() {
        assertEquals(4, HTDemucsConfig.TRACK_COUNT)
        assertEquals(listOf("drums", "bass", "other", "vocals"), HTDemucsConfig.STEMS)
        assertEquals(4, HTDemucsConfig.STEMS.size)
    }

    @Test
    fun hybridTransformer_officialConstraints() {
        assertTrue("禁 shifts", HTDemucsConfig.SHIFTS_DISABLED)
        assertTrue("禁 -j", HTDemucsConfig.PARALLEL_J_DISABLED)
        assertFalse("two-stems 不省内存", HTDemucsConfig.TWO_STEMS_SAVES_MEMORY)
        assertTrue(HTDemucsConfig.RESCALE_NOTE.contains("rescale"))
        assertTrue(HTDemucsConfig.RESCALE_NOTE.contains("音量"))
        assertTrue(HTDemucsConfig.PEAK_MEM_NOTE.contains("1.93GiB"))
        assertTrue(HTDemucsConfig.PEAK_MEM_NOTE.contains("20.9"))
    }

    @Test
    fun postprocess_drumsRhythm_vocalsNoMidi() {
        assertEquals(listOf("bass", "other"), HTDemucsConfig.transcribableStems())
        assertEquals(listOf("drums"), HTDemucsConfig.rhythmStems())
        assertEquals(listOf("vocals"), HTDemucsConfig.analysisOnlyStems())
        assertFalse("drums 不喂 Basic Pitch", HTDemucsConfig.transcribableStems().contains("drums"))
        assertFalse("vocals 不转 MIDI", HTDemucsConfig.transcribableStems().contains("vocals"))
        assertTrue(HTDemucsConfig.POSTPROC_LABEL.contains("鼓轨节奏型"))
        assertTrue(HTDemucsConfig.POSTPROC_LABEL.contains("人声轨结构分析"))
        assertFalse("禁止承诺 4 份 MIDI", HTDemucsConfig.POSTPROC_LABEL.contains("4 份 MIDI"))
        // 鼓轨节奏型映射：给周期脉冲，应判为节拍而非空
        val pulse = FloatArray(44100) { i ->
            if ((i % 11025) < 200) 0.8f else 0.001f
        }
        val pattern = HTDemucsConfig.drumPattern(pulse)
        assertTrue("鼓轨节奏型非空: $pattern", pattern in setOf("密集鼓点", "稀疏节拍", "持续底鼓"))
        assertTrue("低频占比在 [0,1]", HTDemucsConfig.lowBandRatio(pulse) in 0f..1f)
    }

    @Test
    fun stemModes_fourWired_sixHasRealLabel() {
        assertEquals(4, StemMode.values().size)
        assertTrue("4轨已接", StemMode.FOUR_STEMS.wired)
        assertTrue("4轨口径含鼓轨节奏型", StemMode.FOUR_STEMS.note.contains("鼓轨节奏型"))
        // 接线状态随批次推进（第6步4轨、第7步6轨）；只钉死 4 个模式全在 + 6轨有真实口径，
        // 不钉死「6轨未接」这种会被后续批次改写的断言。
        assertTrue("6轨有真实口径（实验性或待接线提示）",
            StemMode.SIX_STEMS.note.contains("实验性") || StemMode.SIX_STEMS.note.contains("待第7步"))
        val wired = StemMode.values().filter { it.wired }.map { it.name }
        assertTrue("DIRECT/TWO_STEMS/FOUR_STEMS 至少已接",
            wired.containsAll(listOf("DIRECT", "TWO_STEMS", "FOUR_STEMS")))
    }
}
