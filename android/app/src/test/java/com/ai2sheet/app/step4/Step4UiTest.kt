package com.ai2sheet.app.step4

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.ai2sheet.app.MainActivity
import com.ai2sheet.app.ui.page.TranscribeSession
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 第 4 步 UI 路径（Robolectric 真跑 Compose）：曲库分区、点开渲染、导出四按钮、内录授权入口。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class Step4UiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun reset() {
        TranscribeSession.reset()
        composeRule.waitForIdle()
    }

    @Test
    fun minePage_showsBuiltInScores_noPlaceholder() {
        composeRule.onNodeWithTag("tab_mine").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("page_mine").assertIsDisplayed()
        composeRule.onNodeWithTag("song_scores/ode_to_joy.musicxml").assertIsDisplayed()
        composeRule.onNodeWithTag("song_scores/twinkle.musicxml").assertIsDisplayed()
        composeRule.onNodeWithTag("song_scores/fur_elise.musicxml").assertIsDisplayed()
        composeRule.onNodeWithTag("song_scores/canon.musicxml").assertIsDisplayed()
        // 空谱占位不应出现
        composeRule.onNodeWithTag("text_mine_empty").assertDoesNotExist()
    }

    @Test
    fun recordPage_hasSystemCaptureButton() {
        composeRule.onNodeWithTag("button_system_capture").assertIsDisplayed()
    }

    @Test
    fun emptySheet_noExportButtons_andShowsEmptyState() {
        composeRule.onNodeWithTag("tab_sheet").performClick()
        composeRule.waitForIdle()
        // 空谱：谱面区为 PageEmptyState，四个导出按钮都不应出现（不是假入口）
        composeRule.onNodeWithTag("text_sheet_empty").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_export_musicxml").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_export_midi").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_export_pdf").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_export_png").assertDoesNotExist()
    }

    @Test
    fun nonEmptySheet_allFourExportButtonsEnabled() {
        // 注入一份真实谱，验证四个导出按钮在出谱后全部可用
        val xml = java.io.File("src/main/assets/scores/ode_to_joy.musicxml").readText(Charsets.UTF_8)
        val parsed = com.ai2sheet.app.score.MusicXmlReader.parse(xml)
        val f = java.io.File("build/test-step4-ui")
        f.mkdirs()
        val mf = java.io.File(f, "欢乐颂.musicxml")
        mf.writeText(xml, Charsets.UTF_8)
        TranscribeSession.state = com.ai2sheet.app.ui.page.TranscribeState.Ready(
            score = parsed.score, noteCount = parsed.score.notes.size,
            durationSec = parsed.score.durationSec, musicXml = mf,
            sourceDesc = "测试", fileName = "欢乐颂",
        )
        TranscribeSession.ensureSession(parsed.score)
        composeRule.onNodeWithTag("tab_sheet").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_export_musicxml").assertIsEnabled()
        composeRule.onNodeWithTag("btn_export_midi").assertIsEnabled()
        composeRule.onNodeWithTag("btn_export_pdf").assertIsEnabled()
        composeRule.onNodeWithTag("btn_export_png").assertIsEnabled()
    }
}
