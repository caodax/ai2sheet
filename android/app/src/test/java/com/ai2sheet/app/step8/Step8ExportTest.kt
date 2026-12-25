package com.ai2sheet.app.step8

import androidx.test.core.app.ApplicationProvider
import com.ai2sheet.app.export.GpDraftExporter
import com.ai2sheet.app.ml.ModelAssets
import com.ai2sheet.app.score.NoteEvent
import com.ai2sheet.app.score.ScoreModel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

/**
 * 第8步端侧实证（Robolectric）：一键三件套 MusicXML/MIDI/TAB 真落盘、结构合法、镜像同步；
 * 空谱禁用；五套权重 SHA 复核 + noCompress STORED。GP 真导入未验按已知限制。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Step8ExportTest {

    private fun score() = ScoreModel(
        notes = listOf(
            NoteEvent(64, 0f, 0.5f, 90), NoteEvent(67, 0.5f, 1.0f, 90),
            NoteEvent(69, 1.0f, 1.5f, 90), NoteEvent(72, 1.5f, 2.0f, 90),
        ),
        durationSec = 2f, tempoBpm = 120, keyFifths = 0, keyTonicPc = 0,
    )

    @Test
    fun oneClick_threeArtifacts_realFiles_validStructure_andMirror() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val mirror = File("build/test-step8-gp")
        mirror.mkdirs()
        val ex = GpDraftExporter(ctx, mirror)
        val b = ex.export(score(), "欢乐颂")

        // 三件套真落盘、字节>0、镜像同步
        for (art in listOf(b.musicXml, b.midi, b.tab)) {
            assertTrue("文件存在: ${art.name}", art.file.exists())
            assertTrue("字节>0: ${art.name}", art.bytes > 0)
            assertEquals(art.bytes.toLong(), art.file.length())
            assertTrue("镜像存在", File(mirror, art.file.name).exists())
        }
        // MusicXML：多声部 + 调号；MIDI：MThd；TAB：六线谱头 + 弦行
        val xml = b.musicXml.file.readText(Charsets.UTF_8)
        assertTrue(xml.contains("<score-partwise"))
        assertEquals(5, xml.split("<score-part ").size - 1)
        assertTrue(xml.contains("<fifths>"))
        val midi = b.midi.file.readBytes()
        assertEquals("MThd", String(midi.copyOfRange(0, 4), Charsets.US_ASCII))
        val tab = b.tab.file.readText(Charsets.UTF_8)
        assertTrue(tab.contains("初稿·待微调"))
        assertTrue(tab.contains("E|-") && tab.contains("e|-")) // 六线谱两外弦
        assertTrue("难度标签", b.arrangementLabel in setOf("初级", "校园业余中级", "进阶"))
    }

    @Test
    fun emptyScore_allButtonsDisabled() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val ex = GpDraftExporter(ctx, File("build/test-step8-empty"))
        assertFalse("空谱禁用", ex.canExport(null))
        assertFalse("空谱禁用", ex.canExport(score().copy(notes = emptyList())))
        assertTrue(ex.emptyHint().contains("扒谱"))
        var threw = false
        try { ex.export(score().copy(notes = emptyList()), "x") }
        catch (_: IllegalArgumentException) { threw = true }
        assertTrue("空谱导出必须拒绝", threw)
    }

    @Test
    fun fiveWeights_shaConsistent_andNoCompressStored() {
        val assetsRoot = File("src/main/assets")
        for (w in ModelAssets.WEIGHTS) {
            val f = File(assetsRoot, w.asset)
            assertTrue(f.exists()); assertEquals(w.bytes, f.length())
            assertEquals(w.sha256.lowercase(), ModelAssets.sha256(f).lowercase())
        }
        val apk = File("app/build/outputs/apk/debug/app-debug.apk")
        if (apk.exists()) {
            ZipFile(apk).use { z ->
                val ws = z.entries().toList().filter { it.name.startsWith("assets/models/") || it.name == "assets/basic_pitch.tflite" }
                assertTrue(ws.size >= 4)
                ws.forEach { assertEquals("STORED ${it.name}", 0, it.method) }
            }
        }
    }
}
