package com.ai2sheet.app.score

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MusicXmlWriterTest {

    private fun note(midi: Int, start: Float, end: Float, vel: Int = 90) =
        NoteEvent(midi = midi, startSec = start, endSec = end, velocity = vel)

    @Test
    fun emptyNoteList_neverWritesEmptyMusicXml() {
        val score = ScoreModel(notes = emptyList(), durationSec = 3f)
        try {
            MusicXmlWriter.write(score)
            fail("空音符列表不允许生成 MusicXML")
        } catch (e: Exception) {
            assertTrue("异常必须带人话说明", (e.message ?: "").isNotBlank())
        }
    }

    @Test
    fun realNotes_produceWellFormedPartwiseXml() {
        val score = ScoreModel(
            notes = listOf(
                note(69, 0f, 0.5f),
                note(72, 0.5f, 1.0f),
                note(76, 1.0f, 1.75f),
            ),
            durationSec = 2f,
            sourceLabel = "unit-test",
        )
        val xml = MusicXmlWriter.write(score)
        assertTrue(xml.contains("<score-partwise"))
        assertTrue(xml.contains("<part-list>"))
        assertTrue(xml.contains("<measure"))
        assertTrue(xml.contains("<divisions>4</divisions>"))
        assertTrue("必须标 4/4 拍号占位", xml.contains("<beats>4</beats>") && xml.contains("<beat-type>4</beat-type>"))
        assertTrue("必须有真实音符节点", xml.contains("<note>"))
        assertTrue("A4 必须写成 step/octave 音名", xml.contains("<step>A</step>"))
        assertTrue(xml.contains("<octave>4</octave>"))
        assertTrue("MIDI 69 与 81 之间应出现 C5", xml.contains("<step>C</step>"))
        // 本步不写死 tempo / key，避免宣称已识别
        assertTrue("第3步起写实测 tempo，且来自 score.tempoBpm 而非常量", xml.contains("<sound tempo=\"${score.tempoBpm}\""))
        assertTrue("第3步起写 <key><fifths>", xml.contains("<fifths>${score.keyFifths}</fifths>"))
    }

    @Test
    fun longNoteAcrossBar_isSplitWithTies() {
        val score = ScoreModel(
            notes = listOf(note(69, 0f, 3.9f)),
            durationSec = 4f,
        )
        val xml = MusicXmlWriter.write(score)
        assertTrue(xml.contains("<tie type=\"start\"/>"))
        assertTrue(xml.contains("<tie type=\"stop\"/>"))
    }
}
