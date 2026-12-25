package com.ai2sheet.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 端侧冒烟：Robolectric 在 JVM 里加载真实 Android 框架跑 MainActivity。
 * 覆盖冷启动不崩 + 底部 4 页逐个点击不崩。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ColdStartSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun coldStartLandsOnRecordPage() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("page_record").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_record").assertIsDisplayed()
    }

    @Test
    fun switchThroughFourPages() {
        composeRule.waitForIdle()
        val routes = listOf("sheet", "edit", "mine", "record")
        for (route in routes) {
            composeRule.onNodeWithTag("tab_$route").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("page_$route").assertIsDisplayed()
        }
    }
}
