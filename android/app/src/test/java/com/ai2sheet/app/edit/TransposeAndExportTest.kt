package com.ai2sheet.app.edit

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ai2sheet.app.export.ScoreExporter
import com.ai2sheet.app.playback.PlaybackEngine
import com.ai2sheet.app.score.KeySignatureTable
import com.ai2sheet.app.score.MidiWriter
import com.ai2sheet.app.score.MusicXmlWriter
import com.ai2sheet.app.score.NoteEvent
import com.ai2sheet.app.score.ScoreEditor
import com.ai2sheet.app.score.ScoreModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 第 3 步移调 + 导出验收：
 * 一次「应用」必须同时改三处 —— score model 音高、MusicXML <fifths>、MIDI/播放音高；
 * 重置要完整还原；导出要真落盘、能拿到 URI；空谱禁用。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TransposeAndExportTest {

    /** D♭ 大调（fifths=-5）的一段旋律，模拟第 2 步估计出来的原调。 */
    private fun dbMajorScore(): ScoreModel = ScoreModel(
        notes = listOf(
            NoteEvent(61, 0f, 0.5f, 90),   // D♭4
            NoteEvent(65, 0.625f, 1.0f, 90), // F4
            NoteEvent(68, 1.25f, 1.75f, 90), // A♭4
            NoteEvent(73, 2.0f, 2.5f, 90),   // D♭5
        ),
        durationSec = 5f,
        tempoBpm = 96,
        keySignature = KeySignatureTable.labelOf(-5, false),
        tempoEstimated = true,
        keyEstimated = true,
        keyFifths = -5,
        keyTonicPc = 1,
        keyIsMinor = false,
    )

    private fun vlq(b: ByteArray, p0: Int): Pair<Int, Int> {
        var value = 0
        var p = p0
        while (p < b.size) {
            val x = b[p].toInt() and 0xFF
            value = (value shl 7) or (x and 0x7F)
            p++
            if (x and 0x80 == 0) break
        }
        return value to p
    }

    /** 真解析 MTrk：跳过 delta/元事件，只收 NoteOn 的 note number（running status 也支持）。 */
    private fun midiNoteNumbers(bytes: ByteArray): List<Int> {
        val out = ArrayList<Int>()
        val ascii = String(bytes, Charsets.ISO_8859_1)
        val ev = ascii.indexOf("MTrk")
        if (ev < 0) return out
        var p = ev + 4
        // MTrk 长度是 4 字节大端整数，不是 VLQ
        val len = ((bytes[p].toInt() and 0xFF) shl 24) or ((bytes[p + 1].toInt() and 0xFF) shl 16) or
            ((bytes[p + 2].toInt() and 0xFF) shl 8) or (bytes[p + 3].toInt() and 0xFF)
        p += 4
        val end = minOf(bytes.size, p + len)
        var status = 0
        while (p < end) {
            val (_, np) = vlq(bytes, p)
            p = np
            if (p >= end) break
            var st = bytes[p].toInt() and 0xFF
            if (st >= 0x80) { status = st; p++ } else st = status
            when {
                st == 0xFF -> {
                    val type = bytes[p].toInt() and 0xFF
                    val (mlen, mp) = vlq(bytes, p + 1)
                    p = mp
                    if (type == 0x2F) { p = end; break }
                    p += mlen
                }
                st == 0xF0 || st == 0xF7 -> {
                    val (slen, sp) = vlq(bytes, p)
                    p = sp + slen
                }
                else -> {
                    val d1 = bytes[p].toInt() and 0xFF
                    val d2 = if (p + 1 < end) bytes[p + 1].toInt() and 0xFF else 0
                    p += 2
                    if (st and 0xF0 == 0x90 && d2 > 0) out.add(d1)
                }
            }
        }
        return out
    }

    @Test
    fun applyTransposeChangesThreePlacesAtOnce() {
        val editor = ScoreEditor(dbMajorScore())
        val next = editor.applyFromOrigin(-3, 3, false) // E♭ 大调

        assertEquals("D♭→E♭ 必须 +2 半音", 2, editor.lastSemitones)
        // ① score model 音符平移
        assertEquals(listOf(63, 67, 70, 75), next.notes.map { it.midi })
        // ② 调号换到目标调
        assertEquals(-3, next.keyFifths)
        assertEquals(3, next.keyTonicPc)
        assertFalse(next.keyIsMinor)

        val xml = MusicXmlWriter.write(next)
        assertTrue("MusicXML 必须写目标调 <fifths>-3", xml.contains("<fifths>-3</fifths>"))
        assertFalse("不许还留原调 -5", xml.contains("<fifths>-5</fifths>"))

        // ③ MIDI note number 同步平移
        val midi = midiNoteNumbers(MidiWriter.write(next))
        assertEquals("MIDI 音符必须与谱面同音高", listOf(63, 67, 70, 75), midi)

        // 播放引擎换谱后也取新音高
        val engine = PlaybackEngine(dbMajorScore())
        engine.updateScore(next)
        assertEquals(63, engine.score.notes[0].midi)
    }

    @Test
    fun resetRestoresPitchesAndFifthsExactly() {
        val origin = dbMajorScore()
        val editor = ScoreEditor(origin)
        editor.applyFromOrigin(-3, 3, false)
        val back = editor.reset()

        assertEquals("重置必须回到原音高", origin.notes.map { it.midi }, back.notes.map { it.midi })
        assertEquals("重置必须回到原 fifths", -5, back.keyFifths)
        assertEquals(1, back.keyTonicPc)
        assertTrue("原调估计标记要保留", back.keyEstimated)

        val xml = MusicXmlWriter.write(back)
        assertTrue(xml.contains("<fifths>-5</fifths>"))
        assertEquals(origin.notes.map { it.midi }, midiNoteNumbers(MidiWriter.write(back)))
    }

    @Test
    fun undoRedoRoundTripKeepsDataAndNotJustLabels() {
        val editor = ScoreEditor(dbMajorScore())
        val a = editor.applyFromOrigin(-3, 3, false)
        val b = editor.applyFromOrigin(2, 10, false) // B♭ 大调
        assertTrue("B♭ 相对 D♭ 是 +9 半音", editor.lastSemitones == 9)
        assertEquals(b.notes.map { it.midi }, editor.current.notes.map { it.midi })

        val undone = editor.undo()!!
        assertEquals("撤销回到 E♭", a.notes.map { it.midi }, undone.notes.map { it.midi })
        assertEquals(-3, undone.keyFifths)

        val redone = editor.redo()!!
        assertEquals("重做回到 B♭", b.notes.map { it.midi }, redone.notes.map { it.midi })
        assertEquals(2, redone.keyFifths)
        assertTrue(redone.notes.map { it.midi }.all { it > 60 })
    }

    @Test
    fun exportWritesRealFilesAndUris() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        val delivery = File(System.getProperty("ai2sheet.delivery") ?: "C:\\AI听歌成谱\\交付")
        val exporter = ScoreExporter(ctx, mirrorDir = delivery)
        val transposed = ScoreEditor(dbMajorScore()).applyFromOrigin(-3, 3, false)

        val pair = exporter.export(transposed, "unit-test.mp3")

        assertTrue("MusicXML 必须真落盘", pair.musicXml.file.exists() && pair.musicXml.file.length() > 100)
        assertTrue("MIDI 必须真落盘", pair.midi.file.exists() && pair.midi.file.length() > 20)
        assertTrue("手机侧必须拿到可用 URI: ${pair.musicXml.uri}", pair.musicXml.uri.scheme in setOf("content", "file"))
        assertTrue("手机侧必须拿到可用 URI: ${pair.midi.uri}", pair.midi.uri.scheme in setOf("content", "file"))

        val xml = pair.musicXml.file.readText()
        assertTrue("导出的 MusicXML 带目标调", xml.contains("<fifths>-3</fifths>"))
        assertTrue("导出的 MusicXML 带实测 BPM", xml.contains("<sound tempo=\"96\""))
        assertEquals(
            "导出的 MIDI 与谱面同音高",
            listOf(63, 67, 70, 75),
            midiNoteNumbers(pair.midi.file.readBytes()),
        )

        val mirrored = File(delivery, pair.musicXml.file.name)
        assertTrue("电脑侧要同步一份到交付目录: ${mirrored.absolutePath}", mirrored.exists())
        assertTrue(File(delivery, pair.midi.file.name).exists())

        pair.musicXml.file.delete()
        pair.midi.file.delete()
        mirrored.delete()
        File(delivery, pair.midi.file.name).delete()
    }

    @Test
    fun emptyScoreCannotExportAndGetsHumanHint() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        val exporter = ScoreExporter(ctx)
        val empty = ScoreModel(notes = emptyList(), durationSec = 0f)
        assertFalse("空谱必须禁用导出", exporter.canExport(empty))
        assertFalse(exporter.canExport(null))
        assertTrue("空谱要有可读提示", exporter.emptyHint().contains("音符"))
        try {
            exporter.export(empty, "empty")
            throw AssertionError("空谱不许真的导出")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("音符"))
        }
    }
}
