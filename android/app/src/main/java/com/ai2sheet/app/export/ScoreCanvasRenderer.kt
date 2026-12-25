package com.ai2sheet.app.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.ai2sheet.app.score.ScoreModel
import kotlin.math.roundToInt

/**
 * 端侧五线谱绘制：用 Android Canvas 直接把音符画成五线谱位图，不依赖 WebView 执行 JS，
 * 因此真机与 Robolectric 都能真出图（可校验字节数、页尺寸、不截断）。
 * 谱面数据来自 ScoreModel（与 VexFlow / MusicXML / MIDI 同源），非显示层伪造。
 */
object ScoreCanvasRenderer {

    data class DrawResult(val bitmaps: List<Bitmap>, val width: Int, val height: Int)

    /** 按每小节一行画到 A4 纵向位图，返回每页 bitmap。 */
    fun render(score: ScoreModel, barsPerPage: Int = ScoreImageExporter.BARS_PER_PAGE): DrawResult {
        val w = ScoreImageExporter.A4_W
        val h = ScoreImageExporter.A4_H
        val barGrid = ScoreModel.BEATS_PER_BAR * ScoreModel.GRID_PER_BEAT
        val grids = com.ai2sheet.app.score.MusicXmlWriter.toGrid(score.notes, score.gridUnitSec)
        val barCount = ((grids.maxOfOrNull { it.startGrid + it.durGrid } ?: barGrid) + barGrid - 1) / barGrid
        val out = ArrayList<Bitmap>()
        var bar = 0
        while (bar < barCount) {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(27, 27, 27); style = Paint.Style.STROKE; strokeWidth = 2f }
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(27, 27, 27); style = Paint.Style.FILL }
            val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(27, 27, 27); textSize = 26f }
            val pageBars = minOf(barsPerPage, barCount - bar)
            for (row in 0 until pageBars) {
                val top = 70 + row * ((h - 120) / barsPerPage)
                drawStaff(canvas, ink, w, top)
                val inBar = grids.filter { it.startGrid / barGrid == bar + row }
                for (g in inBar) {
                    val x = 90f + (g.startGrid % barGrid) * ((w - 140f) / barGrid)
                    val y = staffYForMidi(g.midi, top)
                    canvas.drawOval(x - 11f, y - 8f, x + 11f, y + 8f, fill)
                    canvas.drawLine(x + 11f, y, x + 11f, y - 46f, ink)
                }
            }
            canvas.drawText("听歌成谱 · 第 ${out.size + 1} 页", 40f, 40f, label)
            out.add(bmp)
            bar += barsPerPage
        }
        return DrawResult(out, w, h)
    }

    private fun drawStaff(canvas: Canvas, ink: Paint, w: Int, top: Int) {
        for (line in 0..4) {
            val y = (top + line * 14).toFloat()
            canvas.drawLine(40f, y, (w - 40).toFloat(), y, ink)
        }
    }

    /** MIDI 音高 → 五线谱纵向位置（高音谱号：E4=64 落在第一线）。 */
    private fun staffYForMidi(midi: Int, top: Int): Float {
        val stepsFromE4 = midi - 64
        return (top + 56 - stepsFromE4 * 7f)
    }

    fun compressPng(bitmap: Bitmap): ByteArray {
        val baos = java.io.ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
        return baos.toByteArray()
    }
}
