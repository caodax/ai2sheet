package com.ai2sheet.app.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁死 Basic Pitch 官方分窗常量，防时间轴被改坏。
 * 这些数值已用实体 basic_pitch.tflite 实测（输入 [1,43844,1]，输出 [1,172,88]/[1,172,264]）。
 */
class WindowTimelineTest {

    @Test
    fun windowConstantsMatchRealModelShape() {
        assertEquals(43844, BasicPitchModel.WINDOW_SAMPLES)
        assertEquals(172, BasicPitchModel.FRAMES_PER_WINDOW)
        assertEquals(30, BasicPitchModel.OVERLAP_FRAMES)
        assertEquals(256, BasicPitchModel.FRAME_HOP)
        assertEquals(88, BasicPitchModel.PITCH_COUNT)
        assertEquals(21, BasicPitchModel.LOWEST_MIDI)
    }

    @Test
    fun hopEqualsWindowMinusOverlap() {
        // 官方：窗步 = 43844 - 30×256 = 36164，重叠 7680 采样
        assertEquals(36164, BasicPitchModel.WINDOW_HOP)
        assertEquals(30 * 256, BasicPitchModel.WINDOW_SAMPLES - BasicPitchModel.WINDOW_HOP)
        // 每窗新增可用帧 142
        assertEquals(142, BasicPitchModel.FRAMES_PER_WINDOW - BasicPitchModel.OVERLAP_FRAMES)
        assertTrue(BasicPitchModel.WINDOW_HOP > 0)
    }

    @Test
    fun frameRateMatchesAnnotationsFps() {
        // 22050 / 256 ≈ 86.13 fps，与 Basic Pitch ANNOTATIONS_FPS 一致
        val fps = 22050f / BasicPitchModel.FRAME_HOP
        assertTrue("帧率应≈86.13fps，实际 $fps", fps > 86.0f && fps < 86.3f)
    }
}
