package com.ai2sheet.app.audio

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 把真实音频素材过一遍与 App 完全相同的 Kotlin 预处理链路，
 * 导出 22050Hz 单声道 float32 裸流，供实体 tflite 推理消费。
 * 这一步只搬数据，步骤数据由后续 RealScorePipelineTest 消费。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PreprocessExportTest {

    private val fixtures = File(System.getProperty("ai2sheet.fixtures") ?: "C:\\AI听歌成谱\\tools\\fixtures")

    @Test
    fun exportModelReadyStreamsForRealAudio() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        val outDir = File(fixtures, "raw").apply { mkdirs() }
        val cases = listOf(
            "quad_96k_24bit.wav" to "quad",
            "piano_melody_decoded.wav" to "piano",
            "tone440.wav" to "tone440",
        )
        for ((name, tag) in cases) {
            val f = File(fixtures, name)
            if (!f.exists()) {
                println("SKIP missing fixture: ${f.absolutePath}")
                continue
            }
            val input = AudioPreprocessor(ctx).prepare(Uri.fromFile(f))
            val buf = ByteBuffer.allocate(input.mono.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (s in input.mono) buf.putFloat(s)
            val out = File(outDir, "$tag.f32")
            FileOutputStream(out).use { it.write(buf.array()) }
            File(outDir, "$tag.json").writeText(
                """{"tag":"$tag","sourceSampleRate":${input.sourceSampleRate},"sourceChannels":${input.sourceChannels},"bits":${input.sourceBitsPerSample},"sampleRate":${input.sampleRate},"samples":${input.mono.size},"durationSec":${input.durationSec},"peak":${input.peak}}""",
                Charsets.UTF_8
            )
            println("EXPORT $tag rate=${input.sourceSampleRate} ch=${input.sourceChannels} bits=${input.sourceBitsPerSample} -> ${input.mono.size} samples ${"%.2f".format(input.durationSec)}s peak=${input.peak}")
            assertTrue("导出流必须非空", out.length() > 0L)
        }
    }
}
