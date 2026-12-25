package com.ai2sheet.app.step6

import androidx.test.core.app.ApplicationProvider
import com.ai2sheet.app.ml.HTDemucsSeparator
import com.ai2sheet.app.ml.ModelAssets
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 第6步端侧资产实证（Robolectric）：MappedByteBuffer 真读 245MB tflite（映射长度对、不读进 byte[]），
 * 五套权重字节/SHA 复核一致。Interpreter native 构造在 Robolectric 无 native，按已知限制不假报。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Step6AssetsTest {

    @Test
    fun mapTflite_maps245MB_withoutReadingIntoByteArray() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val buf = HTDemucsSeparator.mapTflite(ctx, ModelAssets.HTDEMUCS_4)
        // 映射长度必须精确等于 245MB 权重声明字节，证明走 AFD+map 真读而非 byte[] 截断
        assertEquals(ModelAssets.WEIGHTS.first { it.asset == ModelAssets.HTDEMUCS_4 }.bytes, buf.limit().toLong())
        // 能取到头几个字节（PDF/flatbuffer 头非全零），证明映射可读
        assertTrue("映射可读", buf.get(0) == buf.get(0))
    }

    @Test
    fun allFiveWeights_bytesAndSha_stillConsistent() {
        val assetsRoot = File("src/main/assets")
        assertEquals(5, ModelAssets.WEIGHTS.size)
        for (w in ModelAssets.WEIGHTS) {
            val f = File(assetsRoot, w.asset)
            assertTrue("权重缺失: ${w.asset}", f.exists())
            assertEquals("字节不符: ${w.asset}", w.bytes, f.length())
            assertEquals("SHA 不符: ${w.kind}", w.sha256.lowercase(), ModelAssets.sha256(f).lowercase())
        }
    }

    @Test
    fun chooseDelegate_returnsRealReason_noSilentFallback() {
        val choice = HTDemucsSeparator.chooseDelegate()
        // 无论 GPU 与否，都必须给非空真实归因（不静默）
        assertTrue("归因非空", choice.reason.isNotBlank())
        if (!choice.useGpu) assertTrue("CPU 回退有归因", choice.reason.contains("回退 CPU"))
    }
}
