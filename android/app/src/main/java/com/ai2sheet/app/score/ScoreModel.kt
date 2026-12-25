package com.ai2sheet.app.score

/** 一个识别出的音符事件。midi 采用标准编号，88 键模型覆盖 21(A0) ~ 108(C8)。 */
data class NoteEvent(
    val midi: Int,
    val startSec: Float,
    val endSec: Float,
    val velocity: Int,
) {
    val durationSec: Float get() = (endSec - startSec).coerceAtLeast(0f)

    val stepName: String
        get() {
            val names = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
            return names[((midi % 12) + 12) % 12]
        }

    val octave: Int get() = midi / 12 - 1

    val pitchLabel: String get() = "$stepName$octave"

    val pitchClass: Int get() = ((midi % 12) + 12) % 12

    fun shifted(semitones: Int): NoteEvent = copy(midi = (midi + semitones).coerceIn(0, 127))
}

/**
 * 内部谱面模型。
 * 第 3 步起 tempoBpm / keyFifths 由 [BpmEstimator] 与 [KeyEstimator] 实测，
 * [tempoEstimated] / [keyEstimated] 表示该值是否来自真实估计（false 时 UI 必须提示可手改）。
 */
data class ScoreModel(
    val notes: List<NoteEvent>,
    val durationSec: Float,
    val tempoBpm: Int = 120,
    val keySignature: String = "",
    val tempoEstimated: Boolean = false,
    val keyEstimated: Boolean = false,
    val sourceLabel: String = "",
    val keyFifths: Int = 0,
    val keyTonicPc: Int = 0,
    val keyIsMinor: Boolean = false,
    val tempoConfidence: Float = 0f,
    val keyConfidence: Float = 0f,
    /** 调号是否由用户手动指定（移调面板设定），此时 [keyEstimated] 必然为 false。 */
    val keyManual: Boolean = false,
) {
    /** 版面 16 分网格时长（秒）= 一拍 60/bpm 的四分之一；120BPM 时仍是 0.125s。 */
    val gridUnitSec: Float get() = 60f / tempoBpm.toFloat() / GRID_PER_BEAT

    val beatSec: Float get() = 60f / tempoBpm.toFloat()

    val barSec: Float get() = beatSec * BEATS_PER_BAR

    val barCount: Int get() = ((durationSec / barSec).toInt() + 1).coerceAtLeast(1)

    /** 调号中文名，如「E♭ 大调」/「c 小调」。 */
    val keyLabel: String
        get() = KeySignatureTable.labelOf(keyFifths, keyIsMinor)

    /**
     * 移调：一次调用同时平移音符音高与调号。
     * semitones 由 [KeySignatureTable.semitonesBetween] 计算，禁止用五度圈步数 ×7 推算。
     */
    fun transposedBy(semitones: Int, targetFifths: Int, targetTonicPc: Int, targetMinor: Boolean): ScoreModel {
        val moved = notes.map { it.shifted(semitones) }
        return copy(
            notes = moved,
            keyFifths = targetFifths,
            keyTonicPc = ((targetTonicPc % 12) + 12) % 12,
            keyIsMinor = targetMinor,
            keySignature = KeySignatureTable.labelOf(targetFifths, targetMinor),
            keyEstimated = false,
            keyConfidence = 0f,
            keyManual = true,
        )
    }

    companion object {
        /** 排版网格：4/4、每拍 4 个 divisions（16 分音符网格）。 */
        const val DIVISIONS = 4
        const val BEATS_PER_BAR = 4
        const val GRID_PER_BEAT = 4
        /** 120BPM 下的 16 分音符时长，保留给第 2 步版面常量与兼容用例。 */
        const val GRID_UNIT_SEC = 0.125f
    }
}
