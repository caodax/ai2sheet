package com.ai2sheet.app.playback

import com.ai2sheet.app.score.NoteEvent
import com.ai2sheet.app.score.ScoreModel

/**
 * 播放调度器（纯 Kotlin，可在 JVM 单测里跑）。
 *
 * 关键点：
 * - 游标 [cursorSec] 是谱面时间，由 [tick] 按 50ms 左右的真实步长推进，播放/暂停真改状态机；
 * - 变速 [speed] 乘在时间推进上，因此音符之间的真实间隔 = 谱面间隔 / speed（0.5x 慢一倍、2x 快一倍）；
 * - 节拍器间隔读 [metronomeIntervalSec] = 实测 BPM 的一拍 / speed，绝不写死 120；
 * - AB 循环按小节起止点换算成谱面秒数，越过终点回卷到起点。
 */
class PlaybackEngine(
    initialScore: ScoreModel,
    initialSpeed: Float = 1f,
) {

    /** 当前谱面模型；移调/撤销后由 [updateScore] 整体替换，播放与 MIDI 音高保持一致。 */
    var score: ScoreModel = initialScore
        private set

    enum class State { IDLE, PLAYING, PAUSED }

    data class TickResult(
        val cursorSec: Float,
        val startedNotes: List<NoteEvent>,
        val metronomeTicks: Int,
        val loopWrapped: Boolean,
        val reachedEnd: Boolean,
    )

    data class LoopRange(val startBar: Int, val endBar: Int, val startSec: Float, val endSec: Float)

    var state: State = State.IDLE
        private set

    var speed: Float = initialSpeed.coerceIn(MIN_SPEED, MAX_SPEED)
        private set

    var cursorSec: Float = 0f
        private set

    var metronomeEnabled: Boolean = false

    var loop: LoopRange? = null
        private set

    private var nextMetronomeSec: Float = 0f

    /** 起播 / 跳转后的第一拍要把正好落在游标上的音符也算进来，否则 0 秒音符永远不响。 */
    private var includeBoundary: Boolean = true

    val bpm: Int get() = score.tempoBpm

    /** 实测 BPM 的一拍（秒）。 */
    val beatSec: Float get() = 60f / score.tempoBpm.toFloat()

    val barSec: Float get() = beatSec * ScoreModel.BEATS_PER_BAR

    val barCount: Int get() = ((score.durationSec / barSec).toInt() + 1).coerceAtLeast(1)

    /** 节拍器真实间隔：实测一拍 / 变速。 */
    val metronomeIntervalSec: Float get() = beatSec / speed

    /**
     * 换谱（移调 / 重置 / 撤销重做后调用）：音符音高与 BPM 一起换掉，
     * 保证“谱面变了、播放也跟着变”，游标夹回新时长内。
     */
    fun updateScore(next: ScoreModel): ScoreModel {
        score = next
        cursorSec = cursorSec.coerceIn(0f, next.durationSec.coerceAtLeast(0f))
        nextMetronomeSec = cursorSec
        if (loop != null) {
            val lp = loop!!
            loop = lp.copy(startSec = (lp.startBar - 1) * barSec, endSec = lp.endBar * barSec)
        }
        return score
    }

    fun setSpeed(value: Float): Float {
        speed = value.coerceIn(MIN_SPEED, MAX_SPEED)
        return speed
    }

    fun play() {
        if (state == State.PLAYING) return
        if (cursorSec >= score.durationSec - 0.001f) cursorSec = loop?.startSec ?: 0f
        state = State.PLAYING
        nextMetronomeSec = cursorSec
        includeBoundary = true
    }

    fun pause() { if (state == State.PLAYING) state = State.PAUSED }

    fun toggle() { if (state == State.PLAYING) pause() else play() }

    fun seek(sec: Float) {
        cursorSec = sec.coerceIn(0f, score.durationSec.coerceAtLeast(0f))
        nextMetronomeSec = cursorSec
        includeBoundary = true
    }

    fun setLoopByBars(startBar: Int, endBar: Int) {
        val s = (startBar.coerceAtLeast(1) - 1)
        val e = endBar.coerceAtLeast(startBar)
        loop = LoopRange(s + 1, e, s * barSec, e * barSec)
    }

    fun clearLoop() { loop = null }

    /** 谱面时间 → 真实播放时间（变速后）。 */
    fun realtimeOffsetSec(scoreSec: Float): Float = scoreSec / speed

    /** 某个音符在真实播放里相对起点的位置（秒），用于验证变速真改间隔。 */
    fun realtimeOnsetSec(note: NoteEvent): Float = realtimeOffsetSec(note.startSec)

    fun tick(deltaMs: Long): TickResult {
        val start = cursorSec
        if (state != State.PLAYING) {
            return TickResult(start, emptyList(), 0, false, false)
        }
        val advance = (deltaMs.coerceAtLeast(0L) / 1000f) * speed
        var target = start + advance
        var wrapped = false
        var reachedEnd = false

        val lp = loop
        if (lp != null) {
            val len = (lp.endSec - lp.startSec).coerceAtLeast(0.001f)
            if (target >= lp.endSec) {
                while (target >= lp.endSec) target -= len
                wrapped = true
                nextMetronomeSec = lp.startSec
            }
        } else if (target >= score.durationSec) {
            target = score.durationSec
            reachedEnd = true
        }

        val started = notesStartingBetween(start, target, wrapped)
        includeBoundary = false
        cursorSec = target
        if (reachedEnd) state = State.PAUSED

        var ticks = 0
        if (metronomeEnabled) {
            val interval = metronomeIntervalSec
            if (interval > 0.001f) {
                var guard = 0
                while (nextMetronomeSec <= cursorSec + 0.0001f && guard++ < 64) {
                    ticks++
                    nextMetronomeSec += interval
                }
            }
        }
        return TickResult(cursorSec, started, ticks, wrapped, reachedEnd)
    }

    private fun notesStartingBetween(from: Float, to: Float, wrapped: Boolean): List<NoteEvent> {
        if (to <= from) return emptyList()
        val lp = loop
        val lowOpen = if (includeBoundary) from - 0.0001f else from
        return if (wrapped && lp != null) {
            score.notes.filter {
                (it.startSec > lowOpen && it.startSec <= lp.endSec) ||
                    (it.startSec >= lp.startSec - 0.0001f && it.startSec <= to)
            }
        } else {
            score.notes.filter { it.startSec > lowOpen && it.startSec <= to }
        }
    }

    companion object {
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 2.0f
        val SPEED_STEPS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    }
}
