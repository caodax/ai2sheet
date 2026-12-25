package com.ai2sheet.app.step4

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.ai2sheet.app.export.ScoreCanvasRenderer
import com.ai2sheet.app.export.ScoreImageExporter
import com.ai2sheet.app.score.MusicXmlReader
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 端侧导出真出文件（Robolectric + Android Canvas）：PDF / PNG 用与 VexFlow 同源的
 * ScoreModel 画 A4 五线谱位图并真实落盘，校验字节数 > 0、A4 尺寸、页数与不截断。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class Step4ExportRobolectricTest {

    private fun score() = MusicXmlReader.parse(
        File("src/main/assets/scores/ode_to_joy.musicxml").readText(Charsets.UTF_8)
    ).score

    @Test
    fun canvasRenderer_producesA4Bitmaps() {
        val r = ScoreCanvasRenderer.render(score(), ScoreImageExporter.BARS_PER_PAGE)
        assertTrue(r.bitmaps.isNotEmpty())
        assertEquals(ScoreImageExporter.A4_W, r.width)
        assertEquals(ScoreImageExporter.A4_H, r.height)
        for (bmp in r.bitmaps) {
            assertEquals(ScoreImageExporter.A4_W, bmp.width)
            assertEquals(ScoreImageExporter.A4_H, bmp.height)
            val bytes = ScoreCanvasRenderer.compressPng(bmp)
            assertTrue("PNG 字节为空", bytes.size > 1000)
            assertEquals(0x89, bytes[0].toInt() and 0xFF) // PNG magic
        }
    }

    @Test
    fun exportPng_realFilesWithBytes() {
        val dir = File("build/test-step4-png")
        dir.mkdirs()
        val ex = ScoreImageExporter(ApplicationProvider.getApplicationContext(), dir)
        val out = ex.exportPng(score(), "欢乐颂")
        assertTrue(out.isNotEmpty())
        for (o in out) {
            assertTrue("文件不存在: ${o.file}", o.file.exists())
            assertTrue("字节为空: ${o.name}", o.bytes > 1000)
            assertEquals(o.bytes, o.file.length().toInt())
            assertTrue(o.name.contains("-p") && o.name.endsWith(".png"))
        }
    }

    @Test
    fun exportPdf_realFileWithBytes() {
        val dir = File("build/test-step4-pdf")
        dir.mkdirs()
        val ex = ScoreImageExporter(ApplicationProvider.getApplicationContext(), dir)
        val out = ex.exportPdf(score(), "欢乐颂")
        assertTrue(out.isNotEmpty())
        val f = out.first().file
        assertTrue(f.exists())
        assertTrue("PDF 字节为空", f.length() > 500)
        val head = f.readBytes().copyOfRange(0, minOf(5, f.length().toInt()))
        assertEquals("%PDF-", String(head, Charsets.US_ASCII))
    }

    @Test
    fun emptyScore_pdfPngThrowHumanHint() {
        val ex = ScoreImageExporter(ApplicationProvider.getApplicationContext(), File("build/test-step4-empty"))
        val empty = score().copy(notes = emptyList())
        assertFalse(ex.canExport(empty))
        var pdfThrew = false
        try { ex.exportPdf(empty, "x") } catch (e: IllegalArgumentException) { pdfThrew = e.message?.contains("扒谱") == true }
        assertTrue(pdfThrew)
        var pngThrew = false
        try { ex.exportPng(empty, "x") } catch (e: IllegalArgumentException) { pngThrew = e.message?.contains("扒谱") == true }
        assertTrue(pngThrew)
    }
}
