package com.ai2sheet.app.pipeline

import com.ai2sheet.app.ml.BasicPitchModel
import com.ai2sheet.app.ml.NoteExtractor
import com.ai2sheet.app.ml.PitchFrames
import com.ai2sheet.app.score.MusicXmlWriter
import com.ai2sheet.app.score.ScoreModel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 真实链路后半段验收：
 * 实体 tflite 的帧输出（onset/note 概率）→ NoteExtractor → ScoreModel → MusicXML 真落盘。
 * 帧数据由 infer_basic_pitch.py 用同一份 models/basic_pitch.tflite 真推理产生。
 */
import com.ai2sheet.app.score.BpmEstimator
import com.ai2sheet.app.score.KeyEstimator

class RealScorePipelineTest {

    private val fixtures = File(System.getProperty("ai2sheet.fixtures") ?: "C:\\AI听歌成谱\\tools\\fixtures")
    private val framesDir = File(fixtures, "frames")
    private val delivery = File(System.getProperty("ai2sheet.delivery") ?: "C:\\AI听歌成谱\\交付")

    private val pitches = 88
    private val rate = 22050
    private val hop = 256

    private fun readFrames(tag: String): Pair<PitchFrames, Double> {
        val csv = File(framesDir, "$tag.csv")
        assertTrue("缺少实体推理帧输出，先跑 infer_basic_pitch.py: ${csv.absolutePath}", csv.exists())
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
        assertTrue("帧数为 0，推理没产出数据", totalFrames > 0)
        var maxO = 0f
        for (row in onsetRows) for (v in row) if (v > maxO) maxO = v
        val frames = PitchFrames(
            frameCount = totalFrames,
            onset = Array(totalFrames) { onsetRows.getOrElse(it) { FloatArray(pitches) } },
            note = Array(totalFrames) { noteRows.getOrElse(it) { FloatArray(pitches) } },
            frameHopSamples = hop,
            sampleRate = rate,
        )
        return frames to maxO.toDouble()
    }

    private fun run(tag: String, expectMidi: Int? = null): ScoreModel {
        val (frames, maxOnset) = readFrames(tag)
        assertTrue("onset 概率全为 0，模型没真正激活", maxOnset > 0.1)
        val notes = NoteExtractor.extract(frames)
        println("TAG=$tag frames=${frames.frameCount} dur=${"%.2f".format(frames.durationSec)}s maxOnset=$maxOnset notes=${notes.size}")
        assertTrue("应当识别出真实音符", notes.isNotEmpty())
        val bpmEst = BpmEstimator.estimate(notes)
        val keyEst = KeyEstimator.estimate(notes)
        println("TAG=$tag bpm=${bpmEst.bpm} stable=${bpmEst.stable} method=${bpmEst.method} key=${keyEst.label} fifths=${keyEst.fifths} keyEstimated=${keyEst.estimated}")
        val score = ScoreModel(
            notes = notes,
            durationSec = frames.durationSec,
            sourceLabel = tag,
            tempoBpm = bpmEst.bpmInt,
            keySignature = keyEst.label,
            tempoEstimated = bpmEst.stable,
            keyEstimated = keyEst.estimated,
            keyFifths = keyEst.fifths,
            keyTonicPc = keyEst.tonicPc,
            keyIsMinor = keyEst.minor,
            tempoConfidence = bpmEst.confidence.toFloat(),
            keyConfidence = keyEst.confidence.toFloat(),
        )
        val xml = MusicXmlWriter.write(score)
        assertTrue(xml.contains("<score-partwise"))
        assertTrue(xml.contains("<note>"))
        assertTrue("第3步起 MusicXML 必须写实测 tempo", xml.contains("<sound tempo=\"${score.tempoBpm}\""))
        assertTrue("第3步起 MusicXML 必须写调号 <fifths>", xml.contains("<fifths>${score.keyFifths}</fifths>"))
        delivery.mkdirs()
        val out = File(delivery, "听歌成谱-$tag.musicxml")
        out.writeText(xml, Charsets.UTF_8)
        println("MUSICXML=$(${out.absolutePath}) bytes=${out.length()} notes=${notes.size}")
        assertTrue("MusicXML 必须真实落盘", out.length() > 200L)
        if (expectMidi != null) {
            val hit = notes.any { it.midi == expectMidi }
            assertTrue("期望出现 MIDI $expectMidi，实际 ${notes.map { it.midi }.distinct().sorted()}", hit)
        }
        return score
    }

    @Test
    fun realMp3Melody_producesNotesAndMusicXml() {
        run("piano")
    }

    @Test
    fun highRateQuadWav_producesNotesAndMusicXml() {
        run("quad")
    }

    @Test
    fun pureTone440HitsA4() {
        run("tone440", expectMidi = 69)
    }
}
