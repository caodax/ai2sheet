package com.ai2sheet.app.audio

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 预处理层真实文件验收：真实 WAV 文件走 WavDecoder → 下混 → 重采样 → 守卫。
 * fixture 由 tools/ml/make_fixtures.py 生成，缺文件时直接失败而不是跳过。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PreprocessGuardTest {

    private val fixtures: File
        get() = File(System.getProperty("ai2sheet.fixtures") ?: "C:\\AI听歌成谱\\tools\\fixtures")

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    private fun uriOf(name: String): Uri {
        val f = File(fixtures, name)
        assertTrue("缺少测试素材: ${f.absolutePath}", f.exists())
        return Uri.fromFile(f)
    }

    @Test
    fun highRateMultiChannelWav_isDownmixedAndResampledToModelRate() {
        val input = AudioPreprocessor(ctx()).prepare(uriOf("quad_96k_24bit.wav"))
        assertEquals(96000, input.sourceSampleRate)
        assertEquals(4, input.sourceChannels)
        assertEquals(24, input.sourceBitsPerSample)
        assertEquals(22050, input.sampleRate)
        assertEquals(22050, AudioPreprocessor.TARGET_RATE)
        assertEquals(3.0f, input.durationSec, 0.15f)
        assertEquals(3.0f * 22050f, input.mono.size.toFloat(), 22050f * 0.15f)
        assertTrue("重采样后幅度应落在 [-1,1]", input.peak in 0.01f..1.0f)
        for (s in input.mono) {
            assertTrue("采样越界: $s", s >= -1.0001f && s <= 1.0001f)
        }
    }

    @Test
    fun emptyFile_isGuarded() {
        assertKind(AudioFailureKind.EMPTY, "empty.wav")
    }

    @Test
    fun silentFile_isGuarded() {
        assertKind(AudioFailureKind.SILENT, "silent.wav")
    }

    @Test
    fun oneSecondClip_isGuardedAsTooShort() {
        assertKind(AudioFailureKind.TOO_SHORT, "short_1s.wav")
    }

    @Test
    fun unsupportedFormat_isGuarded() {
        try {
            AudioPreprocessor(ctx()).prepare(uriOf("unsupported.txt"))
            fail("不支持的文件不应通过预处理")
        } catch (e: AudioProcessingException) {
            assertTrue(
                "期望 UNSUPPORTED，实际 ${e.kind}",
                e.kind == AudioFailureKind.UNSUPPORTED || e.kind == AudioFailureKind.DECODE_FAILED
            )
            assertTrue("必须有给用户看的人话提示", e.message.isNotBlank())
        }
    }

    private fun assertKind(kind: AudioFailureKind, name: String) {
        try {
            val out = AudioPreprocessor(ctx()).prepare(uriOf(name))
            fail("应当被守卫拦住，实际通过：${name} 时长=${out.durationSec}")
        } catch (e: AudioProcessingException) {
            assertEquals("守卫类型不符：${e.message}", kind, e.kind)
            assertTrue("错误文案不能为空", e.message.isNotBlank())
        }
    }
}
