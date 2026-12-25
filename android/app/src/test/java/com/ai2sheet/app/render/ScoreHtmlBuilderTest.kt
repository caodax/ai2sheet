package com.ai2sheet.app.render

import com.ai2sheet.app.score.NoteEvent
import com.ai2sheet.app.score.ScoreModel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreHtmlBuilderTest {

    private val score = ScoreModel(
        notes = listOf(
            NoteEvent(69, 0f, 0.5f, 90),
            NoteEvent(72, 0.5f, 1.25f, 80),
        ),
        durationSec = 2f,
        sourceLabel = "unit-test",
    )

    @Test
    fun htmlUsesLocalVexFlowOnly_offlineRenderable() {
        val html = ScoreHtmlBuilder.build(score)
        assertTrue(
            "必须引用本地 assets 里的 vexflow",
            html.contains("file:///android_asset/vexflow-min.js")
        )
        assertFalse("禁止 CDN", html.contains("http://"))
        assertFalse("禁止 CDN", html.contains("https://"))
        assertFalse("禁止 CDN", html.contains("cdn."))
        assertTrue(html.contains("Vex.Flow"))
        assertTrue("必须自动执行渲染", html.contains("render()"))
    }

    @Test
    fun emptyScore_rendersNoFakeNotes() {
        val html = ScoreHtmlBuilder.build(ScoreModel(notes = emptyList(), durationSec = 0f))
        assertTrue(html.contains("还没有音符"))
        assertTrue(html.contains("file:///android_asset/vexflow-min.js"))
    }
}
