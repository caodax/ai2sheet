package com.ai2sheet.app.ml

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * 大权重交付：四套权重全部实体打进 assets/models/（basic_pitch.tflite 在 assets 根，第2步既有路径），
 * 用户侧不下载、不首次联网拉取。
 *
 * TFLite 侧（basic_pitch / HTDemucs separator）走 AssetFileDescriptor + FileChannel.map()，不读进 byte[]。
 * ONNX Runtime 需要真实文件路径：首次启动把 assets/models/ 下的 .onnx「安装后解包」到 App 私有 filesDir/models/，
 * 已存在且 SHA-256 一致则跳过。这叫解包、不叫下载，全程断网可跑。
 */
object ModelAssets {

    /** assets 内的相对路径（相对 assets/ 根）。 */
    const val BASIC_PITCH = "basic_pitch.tflite"
    const val SPLEETER_VOCALS = "models/vocals.fp16.onnx"
    const val SPLEETER_ACCOMP = "models/accompaniment.fp16.onnx"
    const val HTDEMUCS_4 = "models/separator-fused-norm.tflite"
    const val HTDEMUCS_6 = "models/demucs_htdemucs_6s_s78_fp16w_ca.onnx"

    /** 四套权重清单（文件名 + 期望字节 + 期望 SHA-256 前16位，便于 aapt list / 解包复核）。 */
    data class Weight(val asset: String, val bytes: Long, val sha256: String, val kind: String)

    val WEIGHTS = listOf(
        Weight(BASIC_PITCH, 204_448L,
            "3db297d54af8e01c6e5618245c956b1d71b6a2b978cb2dedb527173186552676", "Basic Pitch"),
        Weight(SPLEETER_VOCALS, 19_681_017L,
            "24cef84aedcd1fe87c0b743ef3370ad34dc1fabf6c9014d6128a75a538c7b668", "Spleeter vocals"),
        Weight(SPLEETER_ACCOMP, 19_681_024L,
            "d14cea55793cc531a5875f5f4da08207d1c5ab9292e8e0099a104eecb014fcc0", "Spleeter accompaniment"),
        Weight(HTDEMUCS_4, 244_796_736L,
            "3b4aeed464fc0ce5cde49a3404d1cb47ff64a33bc51e88f6de98eaa0fa45d445", "HTDemucs 4stems"),
        Weight(HTDEMUCS_6, 136_428_532L,
            "7ce55792e2231c93fbf92de95f5fd5b3a5e6c89f7db690dfd693e8f1dce56869", "htdemucs_6s"),
    )

    /** 需要解包到私有目录的 ONNX（TFLite 用 AFD+map 直接读，不解包）。 */
    val ONNX_ASSETS = listOf(SPLEETER_VOCALS, SPLEETER_ACCOMP, HTDEMUCS_6)

    fun privateDir(context: Context): File = File(context.filesDir, "models").apply { mkdirs() }

    /** 私有目录目标文件名 = assets 相对路径的 basename。 */
    fun targetName(asset: String): String = asset.substringAfterLast('/')

    /** SHA-256 一致则跳过解包。返回 true 表示已就绪（原本就有且 SHA 匹配）。 */
    fun isReady(dir: File, asset: String, expectedSha: String): Boolean {
        val f = File(dir, targetName(asset))
        return f.exists() && f.length() > 0 && sha256(f).equals(expectedSha, ignoreCase = true)
    }

    /**
     * 安装后解包单个 ONNX 到私有目录。返回解包后的真实路径。
     * onProgress 给一次性进度提示（0f..1f），不叫「下载」。
     */
    fun unpackOnnx(
        context: Context,
        asset: String,
        expectedSha: String,
        onProgress: (Float) -> Unit = {},
    ): File {
        val dir = privateDir(context)
        if (isReady(dir, asset, expectedSha)) {
            onProgress(1f)
            return File(dir, targetName(asset))
        }
        val tmp = File(dir, targetName(asset) + ".tmp")
        context.assets.open(asset).use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                var total = 0L
                var n: Int
                val sizeHint = WEIGHTS.firstOrNull { it.asset == asset }?.bytes ?: 0L
                while (true) {
                    n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    total += n
                    if (sizeHint > 0) onProgress((total.toFloat() / sizeHint).coerceIn(0f, 0.99f))
                }
                out.flush()
            }
        }
        val actual = sha256(tmp)
        if (!actual.equals(expectedSha, ignoreCase = true)) {
            tmp.delete()
            throw IllegalStateException("权重校验失败：$asset（SHA $actual ≠ $expectedSha），请重装 App")
        }
        val final = File(dir, targetName(asset))
        if (final.exists()) final.delete()
        if (!tmp.renameTo(final)) throw IllegalStateException("权重落盘失败：$asset")
        onProgress(1f)
        return final
    }

    /** 校验 assets 内实体权重字节数与 SHA（测试/aapt 复核用，读 assets 需 Context）。 */
    fun verifyAsset(context: Context, w: Weight): Boolean = try {
        context.assets.open(w.asset).use { input ->
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(1 shl 16)
            var total = 0L
            var n: Int
            while (true) {
                n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
                total += n
            }
            total == w.bytes && md.digest().joinToString("") { "%02x".format(it) }.equals(w.sha256, true)
        }
    } catch (_: Throwable) { false }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(1 shl 16)
            var n: Int
            while (true) {
                n = fis.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
