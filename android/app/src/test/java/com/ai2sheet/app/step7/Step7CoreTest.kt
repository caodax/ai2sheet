package com.ai2sheet.app.step7

import com.ai2sheet.app.audio.SixStemConfig
import com.ai2sheet.app.ui.page.StemMode
import org.junit.Assert.*
import org.junit.Test

/**
 * 第7步纯 JVM 可判定验收：mix→stems 规格、44100/7.8s窗、伪立体声、重叠相加、guard、
 * 6 轨动态、实验性官方口径、6轨分流（鼓轨节奏型/人声不转MIDI/不承诺6份MIDI）、四模式全亮。
 * 真机 ORT native 推理无法在 JVM 验证（已知限制·非缺陷），不在此假报。
 */
class Step7CoreTest {

    @Test
    fun mixStems_spec_44100_78s() {
        assertEquals(44100, SixStemConfig.SAMPLE_RATE)
        assertEquals(343_980, SixStemConfig.SEGMENT_SAMPLES)
        assertEquals((7.8 * 44100).toInt(), SixStemConfig.SEGMENT_SAMPLES)
        assertEquals(2, SixStemConfig.INPUT_CHANNELS)     // mix[1,2,343980]
        assertEquals(6, SixStemConfig.TRACK_COUNT)         // stems[1,6,2,343980]
        assertEquals("mix", SixStemConfig.INPUT_NAME)
        assertEquals("stems", SixStemConfig.OUTPUT_NAME)
    }

    @Test
    fun sixStems_fixedOrder_dynamicNoEmptyCards() {
        assertEquals(listOf("drums", "bass", "other", "vocals", "guitar", "piano"), SixStemConfig.STEMS)
        assertEquals(6, SixStemConfig.STEMS.size)
        assertEquals(6, SixStemConfig.STEMS.distinct().size)
    }

    @Test
    fun pseudoStereo_overlapAdd_guard() {
        val mono = floatArrayOf(0.1f, -0.2f, 0.3f)
        val st = SixStemConfig.toPseudoStereo(mono)
        assertEquals(6, st.size)
        for (i in mono.indices) {
            assertEquals(mono[i], st[i * 2], 1e-6f)
            assertEquals(mono[i], st[i * 2 + 1], 1e-6f)
        }
        // 重叠相加保留时间轴：hop=200 帧，两段各 200 帧，重叠区平均
        val out = SixStemConfig.overlapAdd(
            listOf(FloatArray(400) { 1f }, FloatArray(400) { 3f }), 300, hop = 200)
        assertEquals(600, out.size)
        assertEquals(1f, out[0], 1e-4f)
        assertEquals(2f, out[200], 1e-4f)
        // guard
        assertNotNull("空", SixStemConfig.guard(FloatArray(0)))
        assertNotNull("静音", SixStemConfig.guard(FloatArray(44100 * 2) { 0f }))
        assertNotNull("错采样率", SixStemConfig.guard(FloatArray(100000) { 0.5f }, 41000))
        assertEquals(1, SixStemConfig.segmentCount(1))
        assertEquals(2, SixStemConfig.segmentCount(343_981))
    }

    @Test
    fun experimental_officialClaims_ascribed() {
        assertTrue(SixStemConfig.EXPERIMENTAL_NOTE.contains("实验性"))
        assertTrue(SixStemConfig.EXPERIMENTAL_NOTE.contains("吉他"))
        assertTrue(SixStemConfig.EXPERIMENTAL_NOTE.contains("钢琴"))
        assertTrue(SixStemConfig.EXPERIMENTAL_NOTE.contains("bleeding"))
        assertTrue(SixStemConfig.QUALITY_CLAIM_BANNED.contains("不得宣称"))
        assertTrue(SixStemConfig.QUALITY_CLAIM_BANNED.contains("随轨数提升"))
        assertTrue(SixStemConfig.RESCALE_NOTE.contains("rescale"))
        assertTrue(SixStemConfig.PEAK_MEM_NOTE.contains("发热"))
        assertTrue("禁 shifts", SixStemConfig.SHIFTS_DISABLED)
        assertTrue("禁 -j", SixStemConfig.PARALLEL_J_DISABLED)
        assertFalse("two-stems 不省内存", SixStemConfig.TWO_STEMS_SAVES_MEMORY)
    }

    @Test
    fun postprocess_sixStemsSplit_noSixMidiPromise() {
        assertEquals(setOf("bass", "other", "guitar", "piano"), SixStemConfig.transcribableStems().toSet())
        assertEquals(listOf("drums"), SixStemConfig.rhythmStems())
        assertEquals(listOf("vocals"), SixStemConfig.analysisOnlyStems())
        assertFalse("drums 不喂 Basic Pitch", SixStemConfig.transcribableStems().contains("drums"))
        assertFalse("vocals 不转 MIDI", SixStemConfig.transcribableStems().contains("vocals"))
        assertTrue(SixStemConfig.POSTPROC_LABEL.contains("鼓轨节奏型"))
        assertTrue(SixStemConfig.POSTPROC_LABEL.contains("人声轨结构分析"))
        assertFalse("禁止承诺 6 份 MIDI", SixStemConfig.POSTPROC_LABEL.contains("6 份 MIDI"))
        // 鼓轨节奏型映射可用
        val pulse = FloatArray(44100) { i -> if ((i % 11025) < 200) 0.8f else 0.001f }
        assertTrue(SixStemConfig.drumPattern(pulse) in setOf("密集鼓点", "稀疏节拍", "持续底鼓"))
    }

    @Test
    fun allFourModesWired_noPendingLabel() {
        assertEquals(4, StemMode.values().size)
        assertTrue("四模式全接", StemMode.values().all { it.wired })
        assertFalse("六轨不再标待接线", StemMode.SIX_STEMS.note.contains("待第"))
        assertFalse("六轨不再标未接线", StemMode.SIX_STEMS.note.contains("未接"))
        assertTrue("六轨实验性口径", StemMode.SIX_STEMS.note.contains("实验性"))
        assertTrue("六轨吉他口径", StemMode.SIX_STEMS.note.contains("吉他"))
    }
}
