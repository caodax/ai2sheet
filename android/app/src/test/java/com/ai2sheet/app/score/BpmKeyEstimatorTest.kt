package com.ai2sheet.app.score

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第 3 步 BPM / 调号真实估计验收。
 * 关键约束：估不出必须回退 120 并标 stable=false；单个纯音禁止当调号结论（440Hz 曾被误判 D 大调）。
 */
class BpmKeyEstimatorTest {

    private fun onsets(bpm: Double, count: Int, subdiv: Int = 1): List<NoteEvent> {
        val step = 60.0 / bpm / subdiv
        return (0 until count).map { i ->
            val start = (i * step).toFloat()
            NoteEvent(midi = 60 + (i % 5), startSec = start, endSec = start + 0.15f, velocity = 90)
        }
    }

    @Test
    fun steadyOnsetsGiveRealBpm() {
        for (expect in listOf(72, 96, 128, 150)) {
            val est = BpmEstimator.estimate(onsets(expect.toDouble(), 16))
            assertTrue("$expect BPM 必须估出稳定节拍，实际 ${est.bpm}（${est.method}）", est.stable)
            assertEquals("$expect BPM 误差不超过 3", expect.toDouble(), est.bpm.toDouble(), 3.0)
            assertTrue("估出稳定节拍就不能等于写死 120（除非本来就是 120）", expect == 120 || est.bpm != 120.0)
        }
    }

    @Test
    fun eighthNoteGridStillResolvesBeatNotSubdivision() {
        val est = BpmEstimator.estimate(onsets(110.0, 24, subdiv = 2))
        assertTrue("八分音符网格也要能定拍", est.stable)
        assertEquals("不能把八分音符当成拍（110 而非 220）", 110.0, est.bpm.toDouble(), 5.0)
    }

    @Test
    fun tooFewOnsetsFallBackTo120AndSayUnstable() {
        val est = BpmEstimator.estimate(listOf(NoteEvent(60, 0f, 0.4f, 90)))
        assertFalse("单个音符不许宣称测到节拍", est.stable)
        assertEquals("回退值必须是 120", 120.0, est.bpm, 0.001)
        assertEquals("fallback", est.method)

        val est2 = BpmEstimator.estimate(onsets(96.0, 2))
        assertFalse("两个音符也不够", est2.stable)
    }

    @Test
    fun manualBpmIsMarkedNotEstimated() {
        val m = BpmEstimator.manual(BpmEstimator.estimate(onsets(96.0, 12)), 88)
        assertEquals(88.0, m.bpm, 0.001)
        assertFalse("手改值不能标成实测", m.stable)
    }

    private fun scaleNotes(tonicPc: Int, count: Int = 24, dur: Float = 0.4f): List<NoteEvent> {
        // 大调音阶 + 强调主/属，喂给 Krumhansl 模板
        val degrees = intArrayOf(0, 2, 4, 5, 7, 9, 11)
        var t = 0f
        val out = ArrayList<NoteEvent>()
        for (i in 0 until count) {
            val pc = (tonicPc + degrees[i % degrees.size]) % 12
            val midi = 60 + pc
            val weight = if (i % degrees.size == 0) dur * 2 else dur
            out.add(NoteEvent(midi, t, t + weight, 90))
            t += weight
        }
        return out
    }

    @Test
    fun majorScaleHistogramGivesFifths() {
        val c = KeyEstimator.estimate(scaleNotes(0))
        assertTrue("C 大调应可估计", c.estimated)
        assertEquals("C 大调 fifths=0", 0, c.fifths)
        assertFalse(c.minor)

        val g = KeyEstimator.estimate(scaleNotes(7))
        assertTrue("G 大调应可估计", g.estimated)
        assertEquals("G 大调 fifths=1", 1, g.fifths)

        val f = KeyEstimator.estimate(scaleNotes(5))
        assertTrue("F 大调应可估计", f.estimated)
        assertEquals("F 大调 fifths=-1", -1, f.fifths)

        val db = KeyEstimator.estimate(scaleNotes(1)) // D♭ 大调，fifths=-5
        assertTrue("D♭ 大调应可估计", db.estimated)
        assertEquals("D♭ 大调 fifths=-5", -5, db.fifths)
    }

    @Test
    fun singlePureToneNeverClaimsAKey() {
        // 440Hz = A4（MIDI 69）。曾经的错误是把它判成 D 大调。
        val one = KeyEstimator.estimate(listOf(NoteEvent(69, 0f, 3f, 90)))
        assertFalse("单音不许给调号结论", one.estimated)
        assertEquals("不可估计时回退 C 大调 fifths=0", 0, one.fifths)

        val two = KeyEstimator.estimate(listOf(NoteEvent(69, 0f, 3f, 90), NoteEvent(69, 3f, 6f, 90)))
        assertFalse("同音重复也不许给调号结论", two.estimated)
    }

    @Test
    fun semitoneShiftUsesPitchClassDifferenceNotCircleSteps() {
        // D♭(1) → E♭(3)：必须 +2 半音，不是五度圈步数 ×7
        assertEquals(2, KeySignatureTable.semitonesBetween(3, 1))
        // C(0) → G(7)：上行 +7
        assertEquals(7, KeySignatureTable.semitonesBetween(7, 0))
        // B(11) → C(0)：+1
        assertEquals(1, KeySignatureTable.semitonesBetween(0, 11))
        // 关系大小调共用同一 fifths：a 小调与 C 大调都是 0
        assertEquals(0, KeySignatureTable.fifthsOf(9, true))
        assertEquals(0, KeySignatureTable.fifthsOf(0, false))
    }
}
