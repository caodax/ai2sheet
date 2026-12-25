package com.ai2sheet.app.export

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.ai2sheet.app.score.ArrangementEngine
import com.ai2sheet.app.score.MidiWriter
import com.ai2sheet.app.score.ScoreModel
import com.ai2sheet.app.score.TabFretboard
import com.ai2sheet.app.score.TabFretboard.Fretting
import java.io.File

/**
 * Guitar Pro 初稿桥接：一键处理产物 = 多声部 MusicXML + MIDI + TAB（吉他六线谱），
 * 真落盘给手机侧 URI，电脑侧同步镜像到交付目录。
 *
 * 文案写死「导出 → 用 Guitar Pro 打开继续改」、产物标「初稿·待微调」。
 * 禁宣称「直出 .gp / 导出 GP 文件」：GP7/8 的 .gp 是 ZIP+score.gpif 专有格式，端侧无可靠写出库。
 * 如实说明：MIDI 导入不含指法排版、MusicXML 不含 GP 全部专有记号。
 * 复用第 3 步 MusicXML/MIDI 导出与第 4 步 PDF/PNG（由调用方继续提供），本类不重写它们。
 */
class GpDraftExporter(
    private val context: Context,
    private val mirrorDir: File? = null,
) {
    data class DraftBundle(
        val musicXml: Exported,
        val midi: Exported,
        val tab: Exported,
        val arrangementLabel: String,
    )
    data class Exported(val name: String, val file: File, val uri: Uri, val bytes: Int)

    companion object {
        const val ACTION_LABEL = "导出 → 用 Guitar Pro 打开继续改"
        const val DRAFT_TAG = "初稿·待微调"
        const val GP_DIRECT_CLAIM_BANNED = "不宣称直出 .gp / 导出 GP 文件"
        const val LIMITATION_NOTE = "MIDI 导入不含指法排版；MusicXML 不含 Guitar Pro 全部专有记号"
        const val MUSICXML_MIME = "application/vnd.recordare.musicxml+xml"
        const val MIDI_MIME = "audio/midi"
        const val TAB_MIME = "text/plain"
    }

    fun canExport(score: ScoreModel?): Boolean = score != null && score.notes.isNotEmpty()
    fun emptyHint(): String = "谱面还没有音符，先在「扒谱」页导入一段音频，识别出谱面后再导出初稿"

    fun exportDir(): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "gp_draft").apply { mkdirs() }
    }

    /** 一键三件套：多声部 MusicXML + MIDI + TAB 六线谱。 */
    fun export(score: ScoreModel, baseName: String): DraftBundle {
        require(canExport(score)) { emptyHint() }
        val dir = exportDir()
        val safe = baseName.substringBeforeLast('.').ifBlank { "score" }
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val stamp = System.currentTimeMillis()

        // 多声部 MusicXML：规则编配草稿（5 声部）
        val arrangement = ArrangementEngine.arrange(score)
        val xml = ArrangementEngine.toMultiPartMusicXml(score, arrangement)
        val xmlFile = File(dir, "听歌成谱-$safe-$stamp-初稿.musicxml")
        xmlFile.writeText(xml, Charsets.UTF_8)

        // MIDI：复用第 3 步 MidiWriter（音高时值，移调后为目标调）
        val midiBytes = MidiWriter.write(score)
        val midiFile = File(dir, "听歌成谱-$safe-$stamp-初稿.mid")
        midiFile.writeBytes(midiBytes)

        // TAB 六线谱：按当前谱面音高重算弦品（移调后即为新调）
        val lead = score.notes.map { it.midi }
        val fretting = TabFretboard.finger(lead)
        val tabText = buildTab(score, fretting)
        val tabFile = File(dir, "听歌成谱-$safe-$stamp-初稿.tab.txt")
        tabFile.writeText(tabText, Charsets.UTF_8)

        mirrorDir?.let { m ->
            m.mkdirs()
            listOf(xmlFile, midiFile, tabFile).forEach { f -> f.copyTo(File(m, f.name), overwrite = true) }
        }
        return DraftBundle(
            Exported(xmlFile.name, xmlFile, uriOf(xmlFile), xmlFile.length().toInt()),
            Exported(midiFile.name, midiFile, uriOf(midiFile), midiBytes.size),
            Exported(tabFile.name, tabFile, uriOf(tabFile), tabFile.length().toInt()),
            arrangement.difficulty.label,
        )
    }

    /** 生成吉他六线谱文本（6 行弦，按音序排布指位），每音标弦品；空指位用 '-'。 */
    fun buildTab(score: ScoreModel, fretting: List<Fretting>): String {
        val sb = StringBuilder()
        sb.append("# 听歌成谱 TAB 初稿·待微调（标准调弦 E A D G B e，1-12 品）\n")
        sb.append("# 调号：").append(score.keyLabel).append("  BPM：").append(score.tempoBpm).append("\n")
        sb.append("# 弦品由当前调音高重算（移调后已同步），可用 Guitar Pro 打开 MusicXML 继续改指法\n")
        for (s in 0 until TabFretboard.STRING_COUNT) {
            sb.append(TabFretboard.STRING_NAMES[s]).append("|-")
            for (f in fretting) {
                if (f.string == s) sb.append(f.fret.toString().padStart(2, '-')).append('-') else sb.append("--")
            }
            sb.append("|\n")
        }
        return sb.toString()
    }

    private fun uriOf(file: File): Uri {
        val authority = "${context.packageName}.fileprovider"
        return try {
            FileProvider.getUriForFile(context, authority, file)
        } catch (_: IllegalArgumentException) {
            val internal = File(File(context.filesDir, "gp_draft").apply { mkdirs() }, file.name)
            if (!internal.exists()) file.copyTo(internal, overwrite = true)
            try { FileProvider.getUriForFile(context, authority, internal) }
            catch (_: IllegalArgumentException) { Uri.fromFile(internal) }
        }
    }
}
