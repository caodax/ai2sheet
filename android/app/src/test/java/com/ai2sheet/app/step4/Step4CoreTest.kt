package com.ai2sheet.app.step4

import com.ai2sheet.app.audio.SystemAudioCapture
import com.ai2sheet.app.export.ScoreImageExporter
import com.ai2sheet.app.score.LocalScoreLibrary
import com.ai2sheet.app.score.MusicXmlReader
import com.ai2sheet.app.score.MusicXmlWriter
import org.junit.Assert.*
import org.junit.Test

/**
 * 第 4 步核心验收（纯 JVM）：曲库真实资产、解析、内录决策两路径、导出分页/命名/守卫。
 * 真机 MediaProjection 抓流与 WebView 渲染属 Android 运行时，另由 Robolectric UI 用例覆盖面。
 */
class Step4CoreTest {

    private val assetsDir = java.io.File("src/main/assets/scores")

    @Test
    fun builtInScores_areRealFiles_withBytes() {
        assertEquals(4, LocalScoreLibrary.BUILT_IN.size)
        for (b in LocalScoreLibrary.BUILT_IN) {
            val f = java.io.File(assetsDir, b.assetPath.removePrefix("scores/"))
            assertTrue("资产缺失: ${b.assetPath}", f.exists())
            assertTrue("资产为空: ${b.assetPath}", f.length() > 500)
            val xml = f.readText(Charsets.UTF_8)
            assertTrue("无版权标注: ${b.title}", xml.contains("Public Domain"))
        }
    }

    @Test
    fun parseAllBuiltInScores_toRealNotes() {
        for (b in LocalScoreLibrary.BUILT_IN) {
            val f = java.io.File(assetsDir, b.assetPath.removePrefix("scores/"))
            val parsed = MusicXmlReader.parse(f.readText(Charsets.UTF_8))
            assertTrue("${b.title} 无音符", parsed.score.notes.isNotEmpty())
            assertTrue("${b.title} 时长<=0", parsed.score.durationSec > 0f)
            assertTrue("${b.title} 标题不符", parsed.title == b.title)
            assertTrue("${b.title} BPM 合理", parsed.score.tempoBpm in 30..300)
            // 音高在 88 键范围
            assertTrue("${b.title} 音高越界", parsed.score.notes.all { it.midi in 21..108 })
        }
    }

    @Test
    fun parseSelfExportedMusicXml_roundTrip() {
        val parsed = MusicXmlReader.parse(ODE_XML)
        assertTrue(parsed.score.notes.size >= 10)
        val rewritten = MusicXmlWriter.write(parsed.score)
        val again = MusicXmlReader.parse(rewritten)
        assertEquals(parsed.score.notes.size, again.score.notes.size)
        assertEquals(parsed.score.keyFifths, again.score.keyFifths)
    }

    @Test
    fun scanExported_emptyDir_returnsNoPlaceholder() {
        val empty = java.io.File("build/no-such-export-dir-${System.currentTimeMillis()}")
        assertTrue(LocalScoreLibrary.scanExported(empty).isEmpty())
        assertTrue(LocalScoreLibrary.scanExported(null).isEmpty())
    }

    @Test
    fun captureDecision_deniedAndUnsupported_degradeWithHumanMessage() {
        val denied = SystemAudioCapture.decide(34, granted = false, captured = false)
        assertFalse(denied.shouldCapture)
        assertTrue(denied.humanMessage.contains("文件"))
        val unsupported = SystemAudioCapture.decide(28, granted = true, captured = false)
        assertFalse(unsupported.shouldCapture)
        assertTrue(unsupported.humanMessage.contains("文件"))
        assertFalse(SystemAudioCapture.isSupported() == false && unsupported.shouldCapture)
    }

    @Test
    fun captureDecision_noCapture_degrades_withoutFakeSuccess() {
        val v = SystemAudioCapture.decide(34, granted = true, captured = false)
        assertFalse(v.shouldCapture)
        assertTrue(v.humanMessage.isNotBlank())
        assertTrue(v.subtitle.contains("抓不到"))
    }

    @Test
    fun captureDecision_ok_captures() {
        val v = SystemAudioCapture.decide(34, granted = true, captured = true)
        assertTrue(v.shouldCapture)
        assertTrue(v.humanMessage.contains("识别"))
    }

    @Test
    fun pdfPng_pagination_and_emptyGuard() {
        val parsed = MusicXmlReader.parse(ODE_XML)
        val ex = ScoreImageExporter()
        assertFalse(ex.canExport(null))
        assertTrue(ex.emptyHint().contains("扒谱"))
        val pages = ex.paginate(parsed.score)
        assertTrue(pages.isNotEmpty())
        assertTrue(pages.all { it.bars.isNotEmpty() })
        assertEquals(pages.indices.toList(), pages.map { it.index - 1 })
        assertTrue(ex.buildPrintHtml(parsed.score).contains("A4 portrait"))
        assertTrue(ex.pdfName("x", 1L).endsWith(".pdf"))
        assertTrue(ex.pngName("x", 1L, 2).contains("p2"))
    }

    private val ODE_XML by lazy {
        java.io.File(assetsDir, "ode_to_joy.musicxml").readText(Charsets.UTF_8)
    }
}
