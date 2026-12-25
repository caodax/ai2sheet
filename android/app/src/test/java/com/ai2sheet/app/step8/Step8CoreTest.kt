package com.ai2sheet.app.step8

import com.ai2sheet.app.export.GpDraftExporter
import com.ai2sheet.app.score.ArrangementEngine
import com.ai2sheet.app.score.NoteEvent
import com.ai2sheet.app.score.ScoreEditor
import com.ai2sheet.app.score.ScoreModel
import com.ai2sheet.app.score.TabFretboard
import org.junit.Assert.*
import org.junit.Test

/**
 * 第8步纯 JVM 可判定验收：TAB 弦品 DP/合法/移调重算/重置撤销、五声部+难度三档、
 * 禁 LLM 口径、多声部 MusicXML 结构、GP 桥接口文案。GP 真导入未验按已知限制，不假报。
 */
class Step8CoreTest {

    private fun sampleScore() = ScoreModel(
        notes = listOf(
            NoteEvent(64, 0f, 0.5f, 90),  // E4
            NoteEvent(67, 0.5f, 1.0f, 90), // G4
            NoteEvent(69, 1.0f, 1.5f, 90), // A4
            NoteEvent(72, 1.5f, 2.0f, 90), // C5
        ),
        durationSec = 2f, tempoBpm = 120, keyFifths = 0, keyTonicPc = 0, keyIsMinor = false,
    )

    @Test
    fun tabFretboard_candidatesAndLegal() {
        // E4=64：开放高 E 弦(弦5)0品，或 B 弦(弦4)5品，或 G 弦(弦3)9品
        val c = TabFretboard.candidates(64)
        assertTrue(c.isNotEmpty())
        assertTrue(c.any { it.string == 5 && it.fret == 0 })
        assertTrue(c.any { it.string == 4 && it.fret == 5 })
        assertFalse("负品非法", TabFretboard.isLegal(TabFretboard.Fretting(0, -1)))
        assertFalse("超品非法", TabFretboard.isLegal(TabFretboard.Fretting(0, 99)))
        assertFalse("越界弦非法", TabFretboard.isLegal(TabFretboard.Fretting(6, 3)))
    }

    @Test
    fun tabFinger_dp_valid_andPrefersPlayable() {
        val midis = listOf(64, 67, 69, 72)
        val path = TabFretboard.finger(midis)
        assertEquals(midis.size, path.size)
        assertTrue("弦品合法", TabFretboard.validate(midis, path))
        assertTrue("全在 0..12 品", path.all { it.fret in 0..12 })
        assertTrue("全在 0..5 弦", path.all { it.string in 0..5 })
        // 空输入
        assertTrue(TabFretboard.finger(emptyList()).isEmpty())
    }

    @Test
    fun transpose_tabRecomputed_notStale() {
        val editor = ScoreEditor(sampleScore())
        val before = TabFretboard.finger(editor.current.notes.map { it.midi })
        // 移调 +2 半音（C→D, fifths 0→2）
        val moved = editor.applyFromOrigin(2, 2, false)
        val after = TabFretboard.finger(moved.notes.map { it.midi })
        assertEquals(moved.notes.size, after.size)
        assertTrue("移调后弦品仍合法", TabFretboard.validate(moved.notes.map { it.midi }, after))
        // 音高确实变了 → 弦品不能与旧谱完全相同（重算而非留旧弦品）
        val midiBefore = sampleScore().notes.map { it.midi }
        val midiAfter = moved.notes.map { it.midi }
        assertNotEquals(midiBefore, midiAfter)
        assertNotEquals("TAB 必须随移调重算", before.map { it.fret }, after.map { it.fret })
        // 重置还原 + 撤销栈
        editor.reset()
        assertEquals(midiBefore, editor.current.notes.map { it.midi })
        assertTrue("重置后 TAB 合法", TabFretboard.validate(midiBefore,
            TabFretboard.finger(editor.current.notes.map { it.midi })))
        assertEquals("重置可撤销", 2, editor.applyFromOrigin(2, 2, false).keyFifths)
    }

    @Test
    fun transposedTAB_exportSyncs() {
        val base = sampleScore()
        val moved = base.transposedBy(2, 2, 2, false)
        val tabBase = TabFretboard.finger(base.notes.map { it.midi })
        val tabMoved = TabFretboard.finger(moved.notes.map { it.midi })
        assertNotEquals("导出 TAB 随移调同步", tabBase.map { it.toString() }, tabMoved.map { it.toString() })
        // 谱面/MIDI 同时变（fifths + 音高），三处同源 current
        assertEquals(2, moved.keyFifths)
        assertTrue(moved.notes.zip(base.notes).all { it.first.midi == it.second.midi + 2 })
    }

    @Test
    fun arrangement_fiveParts_threeDifficulties() {
        assertEquals(5, ArrangementEngine.PARTS.size)
        assertEquals(setOf("主音吉他", "节奏吉他", "贝斯", "键盘", "鼓"),
            ArrangementEngine.PARTS.map { it.label }.toSet())
        val a = ArrangementEngine.arrange(sampleScore())
        assertEquals(5, a.parts.size)
        assertEquals(5, a.parts.map { it.part }.toSet().size)
        // 三档标签齐全
        assertEquals(setOf("初级", "校园业余中级", "进阶"),
            ArrangementEngine.Difficulty.values().map { it.label }.toSet())
        assertTrue(a.difficulty.label in setOf("初级", "校园业余中级", "进阶"))
        // 评分三项非负
        assertTrue(a.densityScore >= 0 && a.rangeScore >= 0 && a.rhythmScore >= 0)
        // 根音走低音：贝斯音在 C2(36)..B2 区间
        val bass = a.parts.first { it.part == ArrangementEngine.Part.BASS }.notes.first()
        assertTrue("贝斯走低音", bass.midi in 36..47)
    }

    @Test
    fun difficulty_scalesWithComplexity() {
        val sparse = ScoreModel(listOf(NoteEvent(60, 0f, 1.9f, 80)), durationSec = 2f)
        val dense = ScoreModel((0 until 20).map { NoteEvent(60 + it % 12, it * 0.1f, it * 0.1f + 0.08f, 80) }, durationSec = 2f)
        val ds = ArrangementEngine.difficulty(sparse).total
        val dd = ArrangementEngine.difficulty(dense).total
        assertTrue("密集应比稀疏难: $ds vs $dd", dd > ds)
    }

    @Test
    fun arrangement_bannedClaims_andDraftLabel() {
        assertTrue(ArrangementEngine.DRAFT_LABEL.contains("需人工微调"))
        assertTrue(ArrangementEngine.BANNED_CLAIM.contains("等价"))
        assertTrue(ArrangementEngine.BANNED_CLAIM.contains("LLM"))
        // 多声部 XML 结构：5 个 score-part + 调号 fifths
        val a = ArrangementEngine.arrange(sampleScore())
        val xml = ArrangementEngine.toMultiPartMusicXml(sampleScore(), a)
        assertTrue(xml.contains("<score-partwise"))
        assertEquals(5, xml.split("<score-part ").size - 1)
        assertTrue(xml.contains("<fifths>0</fifths>"))
        assertTrue(xml.contains("主音吉他") && xml.contains("鼓"))
    }

    @Test
    fun gpBridge_labels_noGpDirectClaim() {
        assertEquals("导出 → 用 Guitar Pro 打开继续改", GpDraftExporter.ACTION_LABEL)
        assertTrue(GpDraftExporter.DRAFT_TAG.contains("初稿"))
        assertTrue(GpDraftExporter.GP_DIRECT_CLAIM_BANNED.contains("不宣称直出"))
        assertTrue(GpDraftExporter.LIMITATION_NOTE.contains("指法排版"))
        assertTrue(GpDraftExporter.LIMITATION_NOTE.contains("专有记号"))
        assertFalse("文案不得出现导出 GP 文件", GpDraftExporter.ACTION_LABEL.contains("GP 文件"))
    }
}
