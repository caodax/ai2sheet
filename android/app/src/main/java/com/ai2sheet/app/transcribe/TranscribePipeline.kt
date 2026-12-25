package com.ai2sheet.app.transcribe

import android.content.Context
import android.net.Uri
import com.ai2sheet.app.audio.AudioFailureKind
import com.ai2sheet.app.audio.AudioPreprocessor
import com.ai2sheet.app.audio.AudioProcessingException
import com.ai2sheet.app.ml.BasicPitchModel
import com.ai2sheet.app.ml.NoteExtractor
import com.ai2sheet.app.score.BpmEstimator
import com.ai2sheet.app.score.KeyEstimator
import com.ai2sheet.app.score.MusicXmlWriter
import com.ai2sheet.app.score.ScoreModel
import java.io.File

data class TranscribeOutcome(
    val score: ScoreModel,
    val musicXmlFile: File,
    val noteCount: Int,
    val durationSec: Float,
    val sourceDesc: String,
)

/**
 * 导入 → 预处理 → Basic Pitch 推理 → 音符事件 → 内部谱面模型 → MusicXML 落盘。
 * 任一步拿到空数据都必须抛 [AudioProcessingException] 走人话提示，不写空 MusicXML。
 */
class TranscribePipeline(private val context: Context) {

    fun run(uri: Uri, outDir: File): TranscribeOutcome {
        val pre = AudioPreprocessor(context)
        val displayName = pre.queryDisplayName(uri) ?: "音频"
        val input = pre.prepare(uri)

        val model = BasicPitchModel(context)
        val notes = try {
            val frames = model.transcribe(input.mono, input.sampleRate)
            if (frames.frameCount <= 0) {
                throw AudioProcessingException(
                    AudioFailureKind.NO_NOTES, "这段没识别到清晰音符，换段单乐器或靠近点录"
                )
            }
            NoteExtractor.extract(frames)
        } finally {
            model.close()
        }

        if (notes.isEmpty()) {
            throw AudioProcessingException(
                AudioFailureKind.NO_NOTES, "这段没识别到清晰音符，换段单乐器或靠近点录"
            )
        }

        val bpmEst = BpmEstimator.estimate(notes)
        val keyEst = KeyEstimator.estimate(notes)
        val score = ScoreModel(
            notes = notes,
            durationSec = input.durationSec,
            tempoBpm = bpmEst.bpmInt,
            keySignature = keyEst.label,
            tempoEstimated = bpmEst.stable,
            keyEstimated = keyEst.estimated,
            sourceLabel = displayName,
            keyFifths = keyEst.fifths,
            keyTonicPc = keyEst.tonicPc,
            keyIsMinor = keyEst.minor,
            tempoConfidence = bpmEst.confidence.toFloat(),
            keyConfidence = keyEst.confidence.toFloat(),
        )

        val xml = MusicXmlWriter.write(score)
        if (xml.isBlank()) {
            throw AudioProcessingException(
                AudioFailureKind.NO_NOTES, "谱面内容为空，没有可保存的 MusicXML"
            )
        }
        if (!outDir.exists()) outDir.mkdirs()
        val safe = displayName.substringBeforeLast('.').ifBlank { "score" }
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val file = File(outDir, "听歌成谱-$safe-${System.currentTimeMillis()}.musicxml")
        file.writeText(xml, Charsets.UTF_8)

        val desc = buildString {
            append(input.sourceSampleRate / 1000).append("kHz/")
            append(input.sourceBitsPerSample).append("bit/")
            append(input.sourceChannels).append("ch → 22050Hz 单声道")
        }
        return TranscribeOutcome(score, file, notes.size, input.durationSec, desc)
    }
}
