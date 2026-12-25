package com.ai2sheet.app.export

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.ai2sheet.app.score.MidiWriter
import com.ai2sheet.app.score.MusicXmlWriter
import com.ai2sheet.app.score.ScoreModel
import java.io.File

/**
 * 导出 MusicXML / MIDI 到 App 私有外部目录，并通过 FileProvider 给出手机侧可直接拿到的 content:// URI。
 * 空谱一律拒绝导出（UI 用 [emptyHint] 出人话提示）。
 */
class ScoreExporter(
    private val context: Context,
    /** 电脑侧镜像目录：验收/开发机跑时把同一份文件再落一份到交付目录，手机端保持 null 不影响行为。 */
    private val mirrorDir: File? = null,
) {

    data class Exported(val name: String, val file: File, val uri: Uri)

    data class ExportPair(val musicXml: Exported, val midi: Exported)

    fun canExport(score: ScoreModel?): Boolean = score != null && score.notes.isNotEmpty()

    fun emptyHint(): String = "谱面还没有音符，先在「扒谱」页导入一段音频，识别出谱面后再导出"

    fun exportDir(): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "export").apply { if (!exists()) mkdirs() }
    }

    fun export(score: ScoreModel, baseName: String): ExportPair {
        require(canExport(score)) { emptyHint() }
        val dir = exportDir()
        val safe = baseName.substringBeforeLast('.')
            .ifBlank { "score" }
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val stamp = System.currentTimeMillis()

        val xmlFile = File(dir, "听歌成谱-$safe-$stamp.musicxml")
        xmlFile.writeText(MusicXmlWriter.write(score), Charsets.UTF_8)

        val midiFile = File(dir, "听歌成谱-$safe-$stamp.mid")
        midiFile.writeBytes(MidiWriter.write(score))

        mirrorDir?.let { dir2 ->
            dir2.mkdirs()
            xmlFile.copyTo(File(dir2, xmlFile.name), overwrite = true)
            midiFile.copyTo(File(dir2, midiFile.name), overwrite = true)
        }

        return ExportPair(
            Exported(xmlFile.name, xmlFile, uriOf(xmlFile)),
            Exported(midiFile.name, midiFile, uriOf(midiFile)),
        )
    }

    private fun uriOf(file: File): Uri {
        val authority = "${context.packageName}.fileprovider"
        return try {
            FileProvider.getUriForFile(context, authority, file)
        } catch (e: IllegalArgumentException) {
            // 某些环境下外部目录不在 provider 声明的根里（如主机侧运行）：改落内部 export 再取 URI。
            val internal = File(File(context.filesDir, "export").apply { mkdirs() }, file.name)
            if (!internal.exists()) file.copyTo(internal, overwrite = true)
            try {
                FileProvider.getUriForFile(context, authority, internal)
            } catch (e2: IllegalArgumentException) {
                // 主机侧（无真实 ContentProvider 环境）退化为 file:// URI；真机上始终走 content://。
                Uri.fromFile(internal)
            }
        }
    }

    companion object {
        const val MIME_MUSICXML = "application/vnd.recordare.musicxml+xml"
        const val MIME_MIDI = "audio/midi"
    }
}
