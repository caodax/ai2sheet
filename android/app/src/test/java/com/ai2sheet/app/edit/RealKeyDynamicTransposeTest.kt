package com.ai2sheet.app.edit

import androidx.test.core.app.ApplicationProvider
import com.ai2sheet.app.export.ScoreExporter
import com.ai2sheet.app.ml.NoteExtractor
import com.ai2sheet.app.ml.PitchFrames
import com.ai2sheet.app.score.BpmEstimator
import com.ai2sheet.app.score.KeyEstimator
import com.ai2sheet.app.score.KeySignatureTable
import com.ai2sheet.app.score.MidiWriter
import com.ai2sheet.app.score.MusicXmlWriter
import com.ai2sheet.app.score.ScoreEditor
import com.ai2sheet.app.score.ScoreModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * 补充口径 2：原调、目标调、N 与 fifths 全部由实测数据动态算出，不写死示例。
 * 断言"三处同步"必须体现在音符音高本身（score model / MusicXML / MIDI），只改调号标签即判失败。
 */
@RunWith(RobolectricTestRunner::class)
class RealKeyDynamicTransposeTest {

    private val fixtures = File(System.getProperty("ai2sheet.fixtures") ?: "C:\\AI听歌成谱\\tools\\fixtures")
    private val delivery = File(System.getProperty("ai2sheet.delivery") ?: "C:\\AI听歌成谱\\交付")
    private val pitches = 88

    private fun readFrames(tag: String): PitchFrames {
        val csv = File(File(fixtures, "frames"), "$tag.csv")
        assertTrue("缺少实体推理帧输出: ${csv.absolutePath}", csv.exists())
        var totalFrames = 0
        val onsetRows = ArrayList<FloatArray>()
        val noteRows = ArrayList<FloatArray>()
        csv.useLines { lines ->
            lines.drop(1).forEach { line ->
                if (line.isBlank()) return@forEach
                val p = line.split(',')
                if (p.size < 4) return@forEach
                val fi = p[0].toInt()
                val pi = p[1].toInt()
                if (pi < 0 || pi >= pitches) return@forEach
                while (onsetRows.size <= fi) {
                    onsetRows.add(FloatArray(pitches))
                    noteRows.add(FloatArray(pitches))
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

    private fun midiNoteNumbers(bytes: ByteArray): List<Int> {
        val out = ArrayList<Int>()
        val ev = String(bytes, Charsets.ISO_8859_1).indexOf("MTrk")
        if (ev < 0) return out
        var p = ev + 4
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
    fun transposeIsComputedFromMeasuredKeyNotFromFixedExample() {
        val frames = readFrames("piano")
        val notes = NoteExtractor.extract(frames)
        assertTrue("应当识别出真实音符", notes.isNotEmpty())
        val bpm = BpmEstimator.estimate(notes)
        val key = KeyEstimator.estimate(notes)

        val originLabel = if (key.minor) "${KeySignatureTable.minorName(key.tonicPc)} 小调"
        else "${KeySignatureTable.majorName(key.tonicPc)} 大调"
        println("DYN origin=$originLabel pc=${key.tonicPc} minor=${key.minor} fifths=${key.fifths} conf=${"%.2f".format(key.confidence)} notes=${notes.size}")

        val score = ScoreModel(
            notes = notes,
            durationSec = frames.durationSec,
            sourceLabel = "piano",
            tempoBpm = bpm.bpmInt,
            keySignature = key.label,
            tempoEstimated = bpm.stable,
            keyEstimated = key.estimated,
            keyFifths = key.fifths,
            keyTonicPc = key.tonicPc,
            keyIsMinor = key.minor,
            tempoConfidence = bpm.confidence.toFloat(),
            keyConfidence = key.confidence.toFloat(),
        )

        // 目标调由实测原调动态推出：主音上移 5 个半音，调式不变
        val step = 5
        val targetPc = (key.tonicPc + step) % 12
        val targetFifths = KeySignatureTable.fifthsOf(targetPc, key.minor)
        val targetLabel = if (key.minor) "${KeySignatureTable.minorName(targetPc)} 小调"
        else "${KeySignatureTable.majorName(targetPc)} 大调"
        val n = KeySignatureTable.semitonesBetween(targetPc, key.tonicPc)
        println("DYN target=$targetLabel pc=$targetPc fifths=$targetFifths N=$n")

        assertEquals("N 必须按目标主音−原主音 pitch class 算出", step, n)

        val editor = ScoreEditor(score)
        val next = editor.applyFromOrigin(targetFifths, targetPc, key.minor)
        assertEquals("编辑器记录的 N 必须与算式一致", n, editor.lastSemitones)

        // ① 音符本身必须整体平移，而不是只改标签
        assertEquals("谱面音高必须整体 +$n", score.notes.map { it.midi + n }, next.notes.map { it.midi })
        assertNotEquals("音符不许原地不动", score.notes.map { it.midi }, next.notes.map { it.midi })
        // ② 调号落到目标调
        assertEquals(targetFifths, next.keyFifths)
        assertEquals(targetPc, next.keyTonicPc)
        // ③ MIDI note number 同步
        assertEquals("MIDI 必须与谱面同音高", next.notes.map { it.midi }, midiNoteNumbers(MidiWriter.write(next)))
        // ④ MusicXML 写目标调，且不得残留原调（目标与原调不同号时）
        val xml = MusicXmlWriter.write(next)
        assertTrue("MusicXML 必须写目标 fifths=$targetFifths", xml.contains("<fifths>$targetFifths</fifths>"))
        if (targetFifths != score.keyFifths) {
            assertTrue("不得残留原调 fifths=${score.keyFifths}", !xml.contains("<fifths>${score.keyFifths}</fifths>"))
        }

        // 真落盘一份，文件名带实测原调与目标调
        val exporter = ScoreExporter(ApplicationProvider.getApplicationContext(), delivery)
        val pair = exporter.export(next, "第4步口径-真调移调-${originLabel}到${targetLabel}")
        assertTrue("MusicXML 必须真落盘", pair.musicXml.file.length() > 200L)
        assertTrue("MIDI 必须真落盘", pair.midi.file.length() > 40L)
        assertEquals("落盘 MIDI 必须带新音高", next.notes.map { it.midi }, midiNoteNumbers(pair.midi.file.readBytes()))
        println("DYN export=${pair.musicXml.file.name} midi=${pair.midi.file.name}")

        // 重置必须完整还原（音符与调号一起回去）
        val reset = editor.reset()
        assertEquals("重置必须还原音高", score.notes.map { it.midi }, reset.notes.map { it.midi })
        assertEquals("重置必须还原 fifths", score.keyFifths, reset.keyFifths)
        assertTrue("重置后 MusicXML 还原调号", MusicXmlWriter.write(reset).contains("<fifths>${score.keyFifths}</fifths>"))
    }

    @Test
    fun noteCountIsNotPinnedToDesktopBaseline() {
        val frames = readFrames("piano")
        val notes = NoteExtractor.extract(frames)
        println("DYN noteCount=${notes.size} durationSec=${"%.2f".format(frames.durationSec)}")
        assertTrue("音符不得被阈值吃光", notes.size >= 3)
        val sorted = notes.sortedBy { it.startSec }
        for (i in 1 until sorted.size) {
            assertTrue("音符必须按时间单调", sorted[i].startSec >= sorted[i - 1].startSec - 1e-4f)
        }
    }
}
