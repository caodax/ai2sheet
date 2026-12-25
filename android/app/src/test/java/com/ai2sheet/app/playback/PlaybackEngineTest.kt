package com.ai2sheet.app.playback

import com.ai2sheet.app.score.NoteEvent
import com.ai2sheet.app.score.ScoreModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第 3 步播放调度验收（纯 JVM，不需要设备）：
 * - 游标真的随 tick 推进、暂停后冻住；
 * - 0.5x / 2x 的谱面时间推进与真实耗时都是 4:1；
 * - 节拍器间隔来自 score.tempoBpm（实测 BPM），不是写死 120；
 * - AB 循环按小节起止点回卷；
 * - 移调后 updateScore 让播放取到新音高。
 *
 * 注意：这里只证明「调度正确」，真正出声要在有音频设备的机器上跑，不能写成播放出声 ✅。
 */
class PlaybackEngineTest {

    private fun score(bpm: Int, notes: List<NoteEvent>, duration: Float) = ScoreModel(
        notes = notes,
        durationSec = duration,
        tempoBpm = bpm,
    )

    private fun note(midi: Int, start: Float, end: Float) = NoteEvent(midi, start, end, 90)

    private fun sample96(): ScoreModel = score(
        96,
        listOf(note(60, 0f, 0.4f), note(64, 0.625f, 1.0f), note(67, 1.25f, 1.6f)),
        8f,
    )

    @Test
    fun cursorAdvancesOnlyWhilePlaying() {
        val e = PlaybackEngine(sample96())
        assertEquals(PlaybackEngine.State.IDLE, e.state)
        val idle = e.tick(50)
        assertEquals("未播放时游标不许动", 0f, idle.cursorSec, 0.0001f)

        e.play()
        assertEquals(PlaybackEngine.State.PLAYING, e.state)
        var c = 0f
        repeat(10) { c = e.tick(50).cursorSec }
        assertTrue("播放时游标必须前进，实际 $c", c > 0.4f)
        assertEquals("1x 下 10×50ms 应推进 0.5s", 0.5f, c, 0.02f)

        e.pause()
        val frozen = e.cursorSec
        repeat(5) { e.tick(50) }
        assertEquals("暂停后游标必须冻住", frozen, e.cursorSec, 0.0001f)

        e.toggle()
        assertEquals(PlaybackEngine.State.PLAYING, e.state)
    }

    @Test
    fun halfSpeedAndDoubleSpeedDifferByFourToOne() {
        val slow = PlaybackEngine(sample96())
        slow.setSpeed(0.5f)
        slow.play()
        repeat(40) { slow.tick(50) } // 真实 2 秒
        val slowScore = slow.cursorSec

        val fast = PlaybackEngine(sample96())
        fast.setSpeed(2f)
        fast.play()
        repeat(40) { fast.tick(50) } // 同样真实 2 秒
        val fastScore = fast.cursorSec

        assertEquals("0.5x 真实 2 秒只走 1 秒谱面", 1f, slowScore, 0.03f)
        assertEquals("2x 真实 2 秒走 4 秒谱面", 4f, fastScore, 0.05f)
        assertEquals("0.5x : 2x 谱面推进比必须 4:1", 4f, fastScore / slowScore, 0.15f)

        // 真实耗时比：同一段谱面，0.5x 用时是 2x 的 4 倍
        val slowReal = slow.realtimeOffsetSec(4f)
        val fastReal = fast.realtimeOffsetSec(4f)
        assertEquals("真实耗时比 0.5x : 2x 应为 4:1", 4f, slowReal / fastReal, 0.01f)
    }

    @Test
    fun speedIsClampedToRange() {
        val e = PlaybackEngine(sample96())
        assertEquals(0.5f, e.setSpeed(0.1f), 0.0001f)
        assertEquals(2f, e.setSpeed(9f), 0.0001f)
        assertEquals("变速只改时间推进，不改 BPM", 96, e.bpm)
    }

    @Test
    fun noteIntervalsReallyChangeWithSpeed() {
        val e = PlaybackEngine(sample96())
        val second = e.score.notes[1]
        assertEquals("1x 下第二音在 0.625s", 0.625f, e.realtimeOnsetSec(second), 0.001f)
        e.setSpeed(0.5f)
        assertEquals("0.5x 下应落到 1.25s", 1.25f, e.realtimeOnsetSec(second), 0.001f)
        e.setSpeed(2f)
        assertEquals("2x 下应落到 0.3125s", 0.3125f, e.realtimeOnsetSec(second), 0.001f)
    }

    @Test
    fun metronomeIntervalFollowsEstimatedBpmNotFixed120() {
        val slowSong = PlaybackEngine(score(96, listOf(note(60, 0f, 0.4f)), 8f))
        val fastSong = PlaybackEngine(score(150, listOf(note(60, 0f, 0.4f)), 8f))

        assertEquals("96BPM 一拍 0.625s", 0.625f, slowSong.metronomeIntervalSec, 0.001f)
        assertEquals("150BPM 一拍 0.4s", 0.4f, fastSong.metronomeIntervalSec, 0.001f)
        assertTrue("节拍器间隔不能等于写死 120 的 0.5s", Math.abs(slowSong.metronomeIntervalSec - 0.5f) > 0.01f)

        slowSong.metronomeEnabled = true
        slowSong.play()
        var ticks = 0
        repeat(40) { ticks += slowSong.tick(50).metronomeTicks } // 真实 2 秒
        assertEquals("96BPM 2 秒约 3.2 拍", 3.0, ticks.toDouble(), 1.0)

        fastSong.metronomeEnabled = true
        fastSong.play()
        var fastTicks = 0
        repeat(40) { fastTicks += fastSong.tick(50).metronomeTicks }
        assertEquals("150BPM 2 秒约 5 拍", 5.0, fastTicks.toDouble(), 1.0)
        assertTrue("更快的实测 BPM 必须打更多拍", fastTicks > ticks)

        // 变速后拍间隔同步变长/变短
        slowSong.setSpeed(0.5f)
        assertEquals("0.5x 时拍间隔翻倍", 1.25f, slowSong.metronomeIntervalSec, 0.001f)
    }

    @Test
    fun loopWrapsInsideBarRange() {
        val e = PlaybackEngine(sample96()) // 96BPM → 一拍 0.625s，一小节 2.5s
        val barSec = e.barSec
        assertEquals(2.5f, barSec, 0.001f)
        e.setLoopByBars(1, 2)
        val lp = e.loop
        assertNotNull(lp)
        assertEquals("第 1 小节起点", 0f, lp!!.startSec, 0.001f)
        assertEquals("第 2 小节终点", barSec * 2, lp.endSec, 0.001f)

        e.seek(lp.endSec - 0.1f)
        e.play()
        val r = e.tick(200) // 越过终点
        assertTrue("越过 AB 终点必须回卷", r.loopWrapped)
        assertTrue("回卷后游标要落回起点附近，实际 ${r.cursorSec}", r.cursorSec in 0f..0.2f)

        e.clearLoop()
        e.seek(0f)
        e.play()
        var last = e.tick(50)
        repeat(1000) { last = e.tick(50) }
        assertTrue("无循环时播到结尾要停", last.reachedEnd || e.state == PlaybackEngine.State.PAUSED)
    }

    @Test
    fun updateScoreKeepsPlaybackOnTransposedPitches() {
        val origin = score(96, listOf(note(61, 0f, 0.5f), note(63, 0.625f, 1.0f)), 8f)
        val e = PlaybackEngine(origin)
        val shifted = origin.transposedBy(2, -3, 3, false)
        e.updateScore(shifted)

        assertEquals("引擎必须持有移调后的谱面", 63, e.score.notes[0].midi)
        assertEquals("BPM 不受移调影响", 96, e.bpm)

        e.play()
        val started = ArrayList<Int>()
        repeat(40) { started += e.tick(50).startedNotes.map { n -> n.midi } }
        assertTrue("播放必须按新音高触发", started.contains(63) && started.contains(65))
        assertFalse("不许还在用原调音高", started.contains(61))
    }
}
