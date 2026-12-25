package com.ai2sheet.app.edit

import com.ai2sheet.app.ml.NoteExtractor
import com.ai2sheet.app.ml.PitchFrames
import com.ai2sheet.app.score.BpmEstimator
import com.ai2sheet.app.score.KeyEstimator
import com.ai2sheet.app.score.KeySignatureTable
import com.ai2sheet.app.score.MidiWriter
import com.ai2sheet.app.score.MusicXmlWriter
import com.ai2sheet.app.score.ScoreModel
import com.ai2sheet.app.ui.page.ScoreSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第 3 步收尾验收：移调会话提升到跨页共享层后，编辑页复用同一弹窗的应用结果
 * 必须与谱面页/导出/播放读到的 current 是同一份，且三处同步、重置可还原。
 * 原调与目标调全部按真实帧数据经 NoteExtractor + KeyEstimator 动态算出，
 * 不钉死 Db→Eb 示例，也不手写抽音符阈值。
 */
class SharedSessionTransposeTest {

    private val fixtures = File(System.getProperty("ai2sheet.fixtures") ?: "C:\\AI听歌成谱\\tools\\fixtures")
    private val pitches = 88

    private fun readFrames(tag: String): PitchFrames {
        val csv = File(File(fixtures, "frames"), "$tag.csv")
        assertTrue("缺少实体推理帧: ${csv.absolutePath}", csv.exists())
        var totalFrames = 0
        val onsetRows = ArrayList<FloatArray>()
        val noteRows = ArrayList<FloatArray>()
        csv.useLines { lines ->
            lines.drop(1).forEach { line ->
                if (line.isBlank()) return@forEach
                val p = line.split(',')
                if (p.size < 4) return@forEach
                val fi = p[0].toInt(); val pi = p[1].toInt()
                if (pi < 0 || pi >= pitches) return@forEach
                while (onsetRows.size <= fi) {
                    onsetRows.add(FloatArray(pitches)); noteRows.add(FloatArray(pitches))
                }
                onsetRows[fi][pi] = p[2].toFloat()
                noteRows[fi][pi] = p[3].toFloat()
                if (fi + 1 > totalFrames) totalFrames = fi + 1
            }
        }
        assertTrue("帧数为 0", totalFrames > 0)
        return PitchFrames(
            frameCount = totalFrames,
            onset = Array(totalFrames) { onsetRows.getOrElse(it) { FloatArray(pitches) } },
            note = Array(totalFrames) { noteRows.getOrElse(it) { FloatArray(pitches) } },
            frameHopSamples = 256,
            sampleRate = 22050,
        )
    }

    private fun vlq(b: ByteArray, p0: Int): Pair<Int, Int> {
        var v = 0; var p = p0
        while (p < b.size) {
            val x = b[p].toInt() and 0xFF
            v = (v shl 7) or (x and 0x7F); p++
            if (x and 0x80 == 0) break
        }
        return v to p
    }

    private fun midiNotes(bytes: ByteArray): List<Int> {
        val out = ArrayList<Int>()
        val i = String(bytes, Charsets.ISO_8859_1).indexOf("MTrk")
        if (i < 0) return out
        var p = i + 4
        val len = ((bytes[p].toInt() and 0xFF) shl 24) or ((bytes[p + 1].toInt() and 0xFF) shl 16) or
            ((bytes[p + 2].toInt() and 0xFF) shl 8) or (bytes[p + 3].toInt() and 0xFF)
        p += 4
        val end = minOf(bytes.size, p + len)
        var status = 0
        while (p < end) {
            val (_, np) = vlq(bytes, p); p = np
            if (p >= end) break
            var st = bytes[p].toInt() and 0xFF
            if (st >= 0x80) { status = st; p++ } else st = status
            when {
                st == 0xFF -> {
                    val t = bytes[p].toInt() and 0xFF
                    val (ml, mp) = vlq(bytes, p + 1); p = mp
                    if (t == 0x2F) break
                    p += ml
                }
                st == 0xF0 || st == 0xF7 -> { val (sl, sp) = vlq(bytes, p); p = sp + sl }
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

    private fun realScore(): Pair<ScoreModel, Int> {
        val frames = readFrames("piano")
        val notes = NoteExtractor.extract(frames)
        assertTrue("应当识别出真实音符", notes.isNotEmpty())
        val bpm = BpmEstimator.estimate(notes)
        val key = KeyEstimator.estimate(notes)
        val score = ScoreModel(
            notes = notes,
            durationSec = frames.durationSec,
            tempoBpm = bpm.bpmInt,
            keyEstimated = key.estimated,
            keyFifths = key.fifths,
            keyTonicPc = key.tonicPc,
            keyIsMinor = key.minor,
            keySignature = key.label,
        )
        return score to key.tonicPc
    }

    @Test
    fun editPageApplyUpdatesSharedCurrentWithThreeWaySync() {
        val (origin, originPc) = realScore()
        // 目标调由实测原调动态推出：主音 +5 半音，调式不变
        val step = 5
        val targetPc = (originPc + step) % 12
        val targetFifths = KeySignatureTable.fifthsOf(targetPc, origin.keyIsMinor)

        val session = ScoreSession(origin)
        assertSame("谱面页与编辑页共享同一 current", origin, session.current)

        val applied = session.apply(targetFifths, targetPc, origin.keyIsMinor)
        // ① score model 音高整体平移
        assertEquals(origin.notes.map { it.midi + step }, applied.notes.map { it.midi })
        assertNotEquals("只改调号标签不改音符判 ❌", origin.notes.map { it.midi }, applied.notes.map { it.midi })
        // ② MusicXML <fifths> 落到目标调，不留原调
        val xml = MusicXmlWriter.write(applied)
        assertTrue("MusicXML 目标 fifths=$targetFifths", xml.contains("<fifths>$targetFifths</fifths>"))
        if (targetFifths != origin.keyFifths) {
            assertTrue("不得残留原调 fifths=${origin.keyFifths}", !xml.contains("<fifths>${origin.keyFifths}</fifths>"))
        }
        // ③ MIDI note number 同步
        assertEquals("MIDI 必须与谱面同音高", applied.notes.map { it.midi }, midiNotes(MidiWriter.write(applied)))
        // 跨页共享：谱面页再读到的是编辑页刚改的同一份
        assertSame("编辑页 apply 后谱面页读到同一份 current", applied, session.current)
        println("SHARED originPc=$originPc targetPc=$targetPc N=$step fifths ${origin.keyFifths}->$targetFifths notes=${applied.notes.size}")
    }

    @Test
    fun resetAndUndoRedoRestoreSharedCurrent() {
        val (origin, originPc) = realScore()
        val session = ScoreSession(origin)

        val targetPc = (originPc + 5) % 12
        session.apply(KeySignatureTable.fifthsOf(targetPc, origin.keyIsMinor), targetPc, origin.keyIsMinor)
        val transposed = session.current

        val reset = session.reset()
        assertEquals("重置还原音高", origin.notes.map { it.midi }, reset.notes.map { it.midi })
        assertEquals("重置还原 fifths", origin.keyFifths, reset.keyFifths)
        assertSame("重置后仍是同一份 current", reset, session.current)

        // 重置本身可撤销（回到刚移调那份）；再重做回到重置态
        val undone = session.undo()
        assertSame("撤销重置 → 回到移调态", transposed, undone)
        val redone = session.redo()
        assertSame("重做 → 回到重置态", reset, redone)
    }
}
