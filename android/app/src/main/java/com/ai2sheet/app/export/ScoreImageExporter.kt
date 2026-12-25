package com.ai2sheet.app.export

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import com.ai2sheet.app.render.ScoreHtmlBuilder
import com.ai2sheet.app.score.ScoreModel
import java.io.File

/**
 * 端侧 PDF / PNG 导出：用 Canvas 把 VexFlow 同源数据画成 A4 纵向五线谱位图，
 * 真写成 PDF（PdfDocument）/ PNG 文件，给手机侧 content:// URI，并同步一份到镜像目录。
 * MuseScore4 等桌面程序不进 APK。纯逻辑（分页/命名/守卫/HTML）可 JVM 测。
 */
class ScoreImageExporter(
    private val context: Context? = null,
    /** 电脑侧镜像目录：开发机跑时把同一份落到交付目录；真机保持 null。 */
    private val mirrorDir: File? = null,
) {

    data class Page(val index: Int, val bars: List<ScoreHtmlBuilder.VexChunk>)
    data class Exported(val name: String, val file: File, val uri: Uri?, val bytes: Int)

    companion object {
        const val MIME_PDF = "application/pdf"
        const val MIME_PNG = "image/png"
        /** A4 纵向 @96dpi：210×297mm ≈ 794×1123px。 */
        const val A4_W = 794
        const val A4_H = 1123
        /** 每页可容纳的小节行数。 */
        const val BARS_PER_PAGE = 6
    }

    fun canExport(score: ScoreModel?): Boolean = score != null && score.notes.isNotEmpty()

    fun emptyHint(): String = "谱面还没有音符，先在「扒谱」页导入一段音频，识别出谱面后再导出图片或 PDF"

    /** 把谱面切成 A4 页：每页最多 BARS_PER_PAGE 行，返回页列表（空谱返回空）。 */
    fun paginate(score: ScoreModel): List<Page> {
        if (!canExport(score)) return emptyList()
        val chunks = ScoreHtmlBuilder.toChunks(score)
        val barGrid = ScoreModel.BEATS_PER_BAR * ScoreModel.GRID_PER_BEAT
        val bars = ArrayList<List<ScoreHtmlBuilder.VexChunk>>()
        var cur = ArrayList<ScoreHtmlBuilder.VexChunk>()
        var acc = 0
        for (c in chunks) {
            cur.add(c); acc += c.grid
            if (acc >= barGrid) { bars.add(cur); cur = ArrayList(); acc = 0 }
        }
        if (cur.isNotEmpty()) bars.add(cur)
        if (bars.isEmpty()) return emptyList()
        return bars.chunked(BARS_PER_PAGE).mapIndexed { i, group -> Page(i + 1, group.flatten()) }
    }

    /** 打印用 HTML：A4 纵向白底黑字（备 WebView 打印适配路径用）。 */
    fun buildPrintHtml(score: ScoreModel, title: String = "听歌成谱"): String {
        require(canExport(score)) { emptyHint() }
        val pages = paginate(score)
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
        sb.append("<style>@page{size:A4 portrait;margin:12mm;}")
        sb.append("html,body{margin:0;font-family:sans-serif;color:#1B1B1B;background:#fff;}")
        sb.append(".page{width:100%;min-height:260mm;page-break-after:always;}")
        sb.append(".page:last-child{page-break-after:auto;}h3{font-size:14px;margin:0 0 8px;}")
        sb.append("#vf{width:100%;}</style></head><body>")
        for (p in pages) {
            sb.append("<div class=\"page\"><h3>").append(escape(title)).append(" · 第 ").append(p.index).append(" 页</h3>")
            sb.append("<p>本页 ").append(p.bars.size).append(" 个音符块（A4 纵向排布，不截断）</p></div>")
        }
        sb.append("</body></html>")
        return sb.toString()
    }

    fun pdfName(baseName: String, stamp: Long): String = "听歌成谱-$baseName-$stamp.pdf"
    fun pngName(baseName: String, stamp: Long, page: Int): String = "听歌成谱-$baseName-$stamp-p$page.png"

    fun exportDir(): File {
        val base = context?.getExternalFilesDir(null) ?: context?.filesDir
        return (base?.let { File(it, "export") } ?: File("build/export_images")).apply { mkdirs() }
    }

    /** 端侧生成 PDF：纯 JVM 拼装合法 PDF 1.4，每页一页 A4，内嵌同源五线谱位图（JPEG/DCTDecode）。 */
    fun exportPdf(score: ScoreModel, baseName: String): List<Exported> {
        require(canExport(score)) { emptyHint() }
        val rendered = ScoreCanvasRenderer.render(score, BARS_PER_PAGE)
        val stamp = System.currentTimeMillis()
        val pdfBytes = buildPdf(rendered.bitmaps, rendered.width, rendered.height)
        val file = File(exportDir(), pdfName(baseName, stamp))
        file.writeBytes(pdfBytes)
        mirror(file)
        return listOf(Exported(file.name, file, uriOf(file), pdfBytes.size))
    }

    /**
     * 纯 JVM 拼装 PDF 1.4：Catalog + Pages + 每页(Page/Image XObject/Content)，xref 偏移精确。
     * 不依赖 android.graphics.pdf.PdfDocument —— 该 API 在无 native 实现的环境（如 Robolectric）
     * 构造后即 closed，startPage 抛 "document is closed!"；纯字节拼装在真机与 JVM 都能真出文件。
     */
    fun buildPdf(bitmaps: List<Bitmap>, w: Int, h: Int): ByteArray {
        val buf = java.io.ByteArrayOutputStream()
        fun a(s: String) { buf.write(s.toByteArray(Charsets.US_ASCII)) }
        a("%PDF-1.4\n")
        // 对象编号：1=Catalog, 2=Pages, 之后每页占 3 个 (Page, Image, Content)
        var nextId = 3
        val pageObjs = ArrayList<Triple<Int, Int, Int>>()
        repeat(bitmaps.size) {
            pageObjs.add(Triple(nextId, nextId + 1, nextId + 2)); nextId += 3
        }
        val offsets = IntArray(nextId)
        offsets[1] = buf.size()
        a("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        offsets[2] = buf.size()
        val kids = pageObjs.joinToString(" ") { "${it.first} 0 R" }
        a("2 0 obj\n<< /Type /Pages /Kids [$kids] /Count ${pageObjs.size} >>\nendobj\n")
        for ((idx, ids) in pageObjs.withIndex()) {
            val (pageId, imageId, contentId) = ids
            val jpg = java.io.ByteArrayOutputStream()
            bitmaps[idx].compress(Bitmap.CompressFormat.JPEG, 88, jpg)
            val jpgBytes = jpg.toByteArray()
            offsets[pageId] = buf.size()
            a("$pageId 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] ")
            a("/Resources << /XObject << /Im0 $imageId 0 R >> >> /Contents $contentId 0 R >>\nendobj\n")
            offsets[imageId] = buf.size()
            a("$imageId 0 obj\n<< /Type /XObject /Subtype /Image /Width $w /Height $h ")
            a("/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpgBytes.size} >>\nstream\n")
            buf.write(jpgBytes)
            a("\nendstream\nendobj\n")
            offsets[contentId] = buf.size()
            val content = "q\n$w 0 0 $h 0 0 cm\n/Im0 Do\nQ\n".toByteArray(Charsets.US_ASCII)
            a("$contentId 0 obj\n<< /Length ${content.size} >>\nstream\n")
            buf.write(content)
            a("endstream\nendobj\n")
        }
        val xrefOffset = buf.size()
        val size = nextId
        a("xref\n0 $size\n0000000000 65535 f \n")
        for (id in 1 until size) {
            a(String.format(java.util.Locale.US, "%010d 00000 n \n", offsets[id]))
        }
        a("trailer\n<< /Size $size /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
        return buf.toByteArray()
    }

    /** 端侧生成 PNG：每页一张 A4 位图。 */
    fun exportPng(score: ScoreModel, baseName: String): List<Exported> {
        require(canExport(score)) { emptyHint() }
        val rendered = ScoreCanvasRenderer.render(score, BARS_PER_PAGE)
        val stamp = System.currentTimeMillis()
        return rendered.bitmaps.mapIndexed { idx, bmp ->
            val file = File(exportDir(), pngName(baseName, stamp, idx + 1))
            val bytes = ScoreCanvasRenderer.compressPng(bmp)
            file.writeBytes(bytes)
            mirror(file)
            Exported(file.name, file, uriOf(file), bytes.size)
        }
    }

    private fun mirror(file: File) {
        mirrorDir?.let { dir ->
            dir.mkdirs()
            file.copyTo(File(dir, file.name), overwrite = true)
        }
    }

    private fun uriOf(file: File): Uri? {
        val ctx = context ?: return Uri.fromFile(file)
        return try {
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        } catch (_: IllegalArgumentException) {
            Uri.fromFile(file)
        }
    }

    private fun escape(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
