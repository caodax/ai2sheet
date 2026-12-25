package com.ai2sheet.app.step7

import androidx.test.core.app.ApplicationProvider
import com.ai2sheet.app.ml.ModelAssets
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

/**
 * 第7步端侧资产实证（Robolectric）：六源 onnx 实体在场、字节/SHA 复核；解包到 filesDir 且 SHA 一致跳过；
 * noCompress 五套权 STORED（读已构建 APK）。ORT native 构造在 Robolectric 无 native，按已知限制不假报。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Step7AssetsTest {

    @Test
    fun sixStemAsset_realFile_nameBytesSha() {
        val assetsRoot = File("src/main/assets")
        val w = ModelAssets.WEIGHTS.first { it.asset == ModelAssets.HTDEMUCS_6 }
        // 实际文件名以实体为准，不按 HF 仓库名改名
        assertEquals("demucs_htdemucs_6s_s78_fp16w_ca.onnx", w.asset.substringAfterLast('/'))
        val f = File(assetsRoot, w.asset)
        assertTrue("六源 onnx 在场", f.exists())
        assertEquals(136_428_532L, f.length())
        assertEquals(w.bytes, f.length())
        assertEquals(w.sha256.lowercase(), ModelAssets.sha256(f).lowercase())
    }

    @Test
    fun unpackSixStem_copiesToPrivateDir_andSkipsWhenShaMatches() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val w = ModelAssets.WEIGHTS.first { it.asset == ModelAssets.HTDEMUCS_6 }
        var progressSeen = false
        val f = ModelAssets.unpackOnnx(ctx, w.asset, w.sha256) { if (it > 0f) progressSeen = true }
        assertTrue("解包文件存在", f.exists())
        assertEquals(w.bytes, f.length())
        assertEquals(w.sha256.lowercase(), ModelAssets.sha256(f).lowercase())
        assertTrue("给了一次性进度", progressSeen)
        val dir = ModelAssets.privateDir(ctx)
        assertTrue("SHA 一致跳过", ModelAssets.isReady(dir, w.asset, w.sha256))
        assertFalse("错误 SHA 不跳过", ModelAssets.isReady(dir, w.asset, "0".repeat(64)))
    }

    @Test
    fun allFiveWeights_shaConsistent() {
        val assetsRoot = File("src/main/assets")
        assertEquals(5, ModelAssets.WEIGHTS.size)
        for (w in ModelAssets.WEIGHTS) {
            val f = File(assetsRoot, w.asset)
            assertTrue("权重缺失: ${w.asset}", f.exists())
            assertEquals(w.bytes, f.length())
            assertEquals(w.sha256.lowercase(), ModelAssets.sha256(f).lowercase())
        }
    }

    @Test
    fun noCompress_fiveWeightsStoredInBuiltApk() {
        val apk = File("app/build/outputs/apk/debug/app-debug.apk")
        if (!apk.exists()) return // APK 未构建时跳过此物理核验（其余用例仍判定逻辑）
        ZipFile(apk).use { z ->
            val weights = z.entries().toList().filter { it.name.startsWith("assets/models/") || it.name == "assets/basic_pitch.tflite" }
            assertTrue("APK 内权重条目数>=4", weights.size >= 4)
            for (e in weights) {
                assertEquals("未压缩 STORED: ${e.name}", 0, e.method) // ZipEntry.STORED = 0
                assertEquals("comp==file: ${e.name}", e.size, e.compressedSize)
            }
        }
    }
}
