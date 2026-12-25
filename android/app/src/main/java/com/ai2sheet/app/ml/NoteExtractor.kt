package com.ai2sheet.app.ml

import com.ai2sheet.app.score.NoteEvent
import kotlin.math.max
import kotlin.math.min

/**
 * 帧后处理：把 onset/note 概率矩阵（172 帧 × 88 键）转成音符事件。
 * 88 键索引 0 = MIDI 21(A0)，87 = MIDI 108(C8)。
 * 不假造：所有事件必须有真实 onset 峰支撑，概率阈值以下一律丢弃。
 */
object NoteExtractor {

    data class Params(
        val onsetThreshold: Float = 0.30f,
        val frameThreshold: Float = 0.30f,
        val minFrames: Int = 3,
        val maxGapFrames: Int = 2,
    )

    fun extract(frames: PitchFrames, params: Params = Params()): List<NoteEvent> {
        if (frames.frameCount <= 0) return emptyList()
        val frameSec = frames.frameSec
        val result = ArrayList<NoteEvent>()
        val pitches = min(frames.onset.firstOrNull()?.size ?: 0, BasicPitchModel.PITCH_COUNT)
        if (pitches <= 0) return emptyList()

        for (p in 0 until pitches) {
            var f = 0
            while (f < frames.frameCount) {
                val o = frames.onset[f][p]
                if (o < params.onsetThreshold) {
                    f++
                    continue
                }
                // 从 onset 帧开始沿 note 概率延展
                var end = f
                var gap = 0
                var lastOn = f
                var j = f
                while (j < frames.frameCount) {
                    val nv = max(frames.note[j][p], frames.onset[j][p] * 0.9f)
                    if (nv >= params.frameThreshold) {
                        lastOn = j
                        gap = 0
                    } else {
                        gap++
                        if (gap > params.maxGapFrames) break
                    }
                    j++
                }
                end = lastOn
                val length = end - f + 1
                if (length >= params.minFrames) {
                    val startSec = f * frameSec
                    val endSec = min((end + 1) * frameSec, frames.durationSec)
                    if (endSec > startSec) {
                        var peak = 0f
                        for (k in f..end) {
                            val v = max(frames.note[k][p], frames.onset[k][p])
                            if (v > peak) peak = v
                        }
                        val velocity = (40 + (peak.coerceIn(0f, 1f) * 87f)).toInt().coerceIn(1, 127)
                        result.add(
                            NoteEvent(
                                midi = BasicPitchModel.LOWEST_MIDI + p,
                                startSec = startSec,
                                endSec = endSec,
                                velocity = velocity,
                            )
                        )
                    }
                }
                f = end + 1
            }
        }
        return mergeOverlaps(result)
    }

    /** 同音高重叠合并，避免谱面出现同位重叠符头。 */
    private fun mergeOverlaps(notes: List<NoteEvent>): List<NoteEvent> {
        if (notes.size <= 1) return notes
        val byPitch = notes.groupBy { it.midi }
        val out = ArrayList<NoteEvent>(notes.size)
        for ((_, list) in byPitch) {
            val sorted = list.sortedBy { it.startSec }
            var cur: NoteEvent? = null
            for (n in sorted) {
                val c = cur
                if (c != null && n.startSec <= c.endSec + 0.02f) {
                    cur = c.copy(
                        endSec = max(c.endSec, n.endSec),
                        velocity = max(c.velocity, n.velocity),
                    )
                } else {
                    if (c != null) out.add(c)
                    cur = n
                }
            }
            if (cur != null) out.add(cur)
        }
        return out.sortedWith(compareBy({ it.startSec }, { it.midi }))
    }
}
