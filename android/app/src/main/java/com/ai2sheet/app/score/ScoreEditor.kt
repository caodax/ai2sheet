package com.ai2sheet.app.score

/**
 * 移调编辑状态机（纯 Kotlin）：维护当前谱面、初始谱面与撤销/重做栈。
 *
 * 一次 [applyTranspose] 只产生一个「当前谱面」新值，该值同时携带：
 * 平移后的音符 midi（→ 播放、MIDI 导出、VexFlow 重渲染都读它）与目标调 <fifths>（→ MusicXML），
 * 因此不存在「只改显示层」的中间态。
 */
class ScoreEditor(initial: ScoreModel) {

    val origin: ScoreModel = initial

    var current: ScoreModel = initial
        private set

    private val undoStack = ArrayDeque<ScoreModel>()
    private val redoStack = ArrayDeque<ScoreModel>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    var lastSemitones: Int = 0
        private set

    /**
     * 目标调 = (fifths, tonicPc, minor)。N 由主音 pitch class 差决定（D♭→E♭ = +2），
     * 不用五度圈步数 ×7 推算。
     */
    fun applyTranspose(targetFifths: Int, targetTonicPc: Int, targetMinor: Boolean): ScoreModel {
        val n = KeySignatureTable.semitonesBetween(targetTonicPc, current.keyTonicPc)
        val next = current.transposedBy(n, targetFifths, targetTonicPc, targetMinor)
        push(next)
        lastSemitones = n
        return next
    }

    /** 直接从初始谱面重算到目标调，用于避免连续移调累积误差。 */
    fun applyFromOrigin(targetFifths: Int, targetTonicPc: Int, targetMinor: Boolean): ScoreModel {
        val n = KeySignatureTable.semitonesBetween(targetTonicPc, origin.keyTonicPc)
        val next = origin.transposedBy(n, targetFifths, targetTonicPc, targetMinor)
        push(next)
        lastSemitones = n
        return next
    }

    fun undo(): ScoreModel? {
        val prev = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(current)
        current = prev
        return current
    }

    fun redo(): ScoreModel? {
        val next = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(current)
        current = next
        return current
    }

    /** 重置回初始音高与初始 fifths（可撤销）。 */
    fun reset(): ScoreModel {
        push(origin)
        lastSemitones = 0
        return current
    }

    private fun push(next: ScoreModel) {
        if (next == current) return
        undoStack.addLast(current)
        while (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        redoStack.clear()
        current = next
    }

    companion object {
        const val MAX_HISTORY = 20
    }
}
