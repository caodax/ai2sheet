package com.ai2sheet.app.edit

import androidx.test.core.app.ApplicationProvider
import com.ai2sheet.app.ml.NoteExtractor
import com.ai2sheet.app.ml.PitchFrames
import com.ai2sheet.app.score.BpmEstimator
import com.ai2sheet.app.score.KeyEstimator
import com.ai2sheet.app.score.KeySignatureTable
import com.ai2sheet.app.score.MidiWriter
import com.ai2sheet.app.score.MusicXmlWriter
import com.ai2sheet.app.score.ScoreEditor
import com.ai2sheet.app.score.ScoreModel
import com.ai2sheet.app.export.ScoreExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * 第 3 步真实验收：用第 2 步同一份实体推理帧（mp3 旋律）跑 音符→BPM/调号估计→导出→移调→再导出，
 * 断言三处同步（score model / MusicXML fifths / MIDI note number），并把真实文件同步到电脑侧交付目录。
 */
@RunWith(RobolectricTestRunner::class)
class RealDataExportTest {

    private val fixtures = File(System.getProperty("ai2sheet.fixtures") ?: "C:\\AI听歌成谱\\tools\\fixtures")
    private val delivery = File(System.getProperty("ai2sheet.delivery") ?: "C:\\AI听歌成谱\\交付")
    private val pitches = 88
    private val rate = 22050
    private val hop = 256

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
            frameHopSamples = hop,
            sampleRate = rate,
        )
    }

    private fun realScore(tag: String): ScoreModel {
        val frames = readFrames(tag)
        val notes = NoteExtractor.extract(frames)
        assertTrue("应当识别出真实音符", notes.isNotEmpty())
        val bpm = BpmEstimator.estimate(notes)
        val key = KeyEstimator.estimate(notes)
        println("REAL tag=$tag notes=${notes.size} midi=${notes.map { it.midi }}")
        println("REAL bpm=${bpm.bpm} stable=${bpm.stable} method=${bpm.method} conf=${"%.2f".format(bpm.confidence)}")
        println("REAL key=${key.label} fifths=${key.fifths} estimated=${key.estimated} conf=${"%.2f".format(key.confidence)}")
        return ScoreModel(
            notes = notes,
            durationSec = frames.durationSec,
            sourceLabel = tag,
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
    fun realMp3DataExportsAndTransposesInThreePlaces() {
        val score = realScore("piano")
        val exporter = ScoreExporter(ApplicationProvider.getApplicationContext(), delivery)
        assertTrue("真实谱面必须可导出", exporter.canExport(score))

        val first = exporter.export(score, "第3步真实")
        assertTrue("MusicXML 必须真落盘", first.musicXml.file.length() > 200L)
        assertTrue("MIDI 必须真落盘", first.midi.file.length() > 40L)
        assertTrue("电脑侧必须同步一份", File(delivery, first.musicXml.file.name).exists())
        assertTrue("电脑侧必须同步 MIDI", File(delivery, first.midi.file.name).exists())

        val xmlBefore = first.musicXml.file.readText()
        assertTrue("MusicXML 必须写调号", xmlBefore.contains("<fifths>${score.keyFifths}</fifths>"))
        assertTrue("MusicXML 必须写实测 tempo", xmlBefore.contains("<sound tempo=\"${score.tempoBpm}\""))
        assertEquals("初始 MIDI 音高必须等于谱面", score.notes.map { it.midi }, midiNoteNumbers(first.midi.file.readBytes()))

        // 找一个与原调相差 +2 半音的目标调（按 pitch class 差，不是五度圈步数 × 7）
        val target = KeySignatureTable.CIRCLE.first {
            KeySignatureTable.semitonesBetween(it.majorPc, score.keyTonicPc) == 2
        }
        val editor = ScoreEditor(score)
        val next = editor.applyFromOrigin(target.fifths, target.majorPc, false)
        assertEquals("移调必须 +2 半音", 2, editor.lastSemitones)
        assertEquals("score model 必须整体平移", score.notes.map { it.midi + 2 }, next.notes.map { it.midi })
        assertEquals("目标 fifths 必须落到数据源", target.fifths, next.keyFifths)

        val second = exporter.export(next, "第3步真实-移调")
        val xmlAfter = second.musicXml.file.readText()
        assertTrue("MusicXML fifths 必须改成目标调", xmlAfter.contains("<fifths>${target.fifths}</fifths>"))
        if (score.keyFifths != target.fifths) {
            assertTrue("不得残留原调 fifths", !xmlAfter.contains("<fifths>${score.keyFifths}</fifths>"))
        }
        assertEquals("导出 MIDI 必须同步平移", next.notes.map { it.midi }, midiNoteNumbers(second.midi.file.readBytes()))

        // 重置必须完全还原
        val reset = editor.reset()
        assertEquals("重置必须还原音高", score.notes.map { it.midi }, reset.notes.map { it.midi })
        assertEquals("重置必须还原 fifths", score.keyFifths, reset.keyFifths)
        assertEquals("重置后 MIDI 必须还原", score.notes.map { it.midi }, midiNoteNumbers(MidiWriter.write(reset)))
        assertTrue("重置后 MusicXML 必须还原调号", MusicXmlWriter.write(reset).contains("<fifths>${score.keyFifths}</fifths>"))
    }

    @Test
    fun realMp3NotesAreNotEatenByThresholds() {
        val score = realScore("piano")
        println("REAL noteCount=${score.notes.size} durationSec=${"%.2f".format(score.durationSec)}")
        assertTrue("阈值不能把音符吃光", score.notes.size >= 3)
        val sorted = score.notes.sortedBy { it.startSec }
        for (i in 1 until sorted.size) {
            assertTrue("音符必须按时间单调", sorted[i].startSec >= sorted[i - 1].startSec - 1e-4f)
        }
    }
}
