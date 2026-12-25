package com.ai2sheet.app.step5

import androidx.test.core.app.ApplicationProvider
import com.ai2sheet.app.ml.ModelAssets
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 第5步端侧资产实证（Robolectric）：四套权重真打进 assets、字节与 SHA 可校验；
 * ONNX「安装后解包」到私有目录、SHA 一致跳过、断网可跑（纯文件操作，无网络）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Step5AssetsTest {

    @Test
    fun allFiveWeights_presentInAssets_correctBytesAndSha() {
        // 按「aapt list / 解包复核」口径直接校验落盘实体文件的字节与 SHA。
        // 不用 Robolectric AssetManager.open 读 245MB 未压缩 asset —— 那正是规则源 5.2 明令禁止的读法
        // （真机走 AssetFileDescriptor + MappedByteBuffer，Robolectric 对超大 asset 无 native 支持）。
        val assetsRoot = File("src/main/assets")
        for (w in ModelAssets.WEIGHTS) {
            val f = File(assetsRoot, w.asset)
            assertTrue("权重缺失: ${w.asset}", f.exists())
            assertEquals("字节不符: ${w.asset}", w.bytes, f.length())
            assertEquals("SHA 不符: ${w.kind} ${w.asset}",
                w.sha256.lowercase(), ModelAssets.sha256(f).lowercase())
        }
    }

    @Test
    fun unpackOnnx_copiesToPrivateDir_andSkipsWhenShaMatches() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val w = ModelAssets.WEIGHTS.first { it.asset == ModelAssets.SPLEETER_VOCALS }
        var progressSeen = false
        val f = ModelAssets.unpackOnnx(ctx, w.asset, w.sha256) { if (it > 0f) progressSeen = true }
        assertTrue("解包文件存在", f.exists())
        assertEquals(w.bytes, f.length())
        assertEquals(w.sha256.lowercase(), ModelAssets.sha256(f).lowercase())
        assertTrue("给了一次性进度", progressSeen)

        // SHA 一致 → isReady=true（跳过再次解包）
        val dir = ModelAssets.privateDir(ctx)
        assertTrue("SHA 一致应跳过", ModelAssets.isReady(dir, w.asset, w.sha256))
        assertFalse("错误 SHA 不应跳过", ModelAssets.isReady(dir, w.asset, "0".repeat(64)))
    }

    @Test
    fun unpackOnnx_wrongSha_throwsNoFakeSuccess() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val w = ModelAssets.WEIGHTS.first { it.asset == ModelAssets.SPLEETER_ACCOMP }
        // 用错误期望 SHA 解包必须抛，不能假装成功
        var threw = false
        try {
            ModelAssets.unpackOnnx(ctx, w.asset, "f".repeat(64)) {}
        } catch (_: IllegalStateException) { threw = true }
        assertTrue("SHA 不符必须抛、不许假成功", threw)
    }

    @Test
    fun targetName_mapsAssetBasename() {
        assertEquals("vocals.fp16.onnx", ModelAssets.targetName("models/vocals.fp16.onnx"))
        assertEquals("demucs_htdemucs_6s_s78_fp16w_ca.onnx",
            ModelAssets.targetName("models/demucs_htdemucs_6s_s78_fp16w_ca.onnx"))
    }
}
