package com.ai2sheet.app.score

import kotlin.math.abs

/**
 * 吉他六线谱 TAB 弦品重算（3.7 留到本批的项）。纯规则算法，不依赖模型、不联网。
 *
 * 标准调弦 E2/A2/D3/G3/B3/E4 的 MIDI 开放弦音：40/45/50/55/59/64。
 * 一个音（midi）可在多根弦的多个品上弹出；用动态规划选一条「可演奏」路径：
 * 减少品位差与换把、偏好高把位（规则 1..12 品区间）、校验弦品范围（0..MAX_FRET）。
 *
 * 移调「应用」后由新 ScoreModel 的音高重新计算弦品，绝不复用旧弦品；
 * 重置/撤销/重做由 ScoreEditor 的栈驱动（每个 ScoreModel 派生对应 TAB）。
 */
object TabFretboard {

    const val STRING_COUNT = 6
    const val MAX_FRET = 12
    /** 标准调弦开放弦 MIDI（低 E 到高 E）。 */
    val OPEN_STRINGS = intArrayOf(40, 45, 50, 55, 59, 64)
    val STRING_NAMES = arrayOf("E", "A", "D", "G", "B", "e")

    data class Fretting(val string: Int, val fret: Int) {
        val valid: Boolean get() = string in 0 until STRING_COUNT && fret in 0..MAX_FRET
        override fun toString(): String = "${STRING_NAMES.getOrElse(string) { "?" }}$fret"
    }

    /** 某个 midi 在所有弦上的合法按法（弦 0..5，品 0..12）。 */
    fun candidates(midi: Int): List<Fretting> {
        val out = ArrayList<Fretting>()
        for (s in 0 until STRING_COUNT) {
            val fret = midi - OPEN_STRINGS[s]
            if (fret in 0..MAX_FRET) out.add(Fretting(s, fret))
        }
        return out
    }

    /** 非法弦品判定：负品 / 超品 / 跨弦不可达（按开放弦+品是否落在该弦合法范围判定）。 */
    fun isLegal(f: Fretting): Boolean = f.valid && (OPEN_STRINGS[f.string] + f.fret) in 0..127

    /**
     * 动态规划给一串 midi 选弦品路径。
     * 代价 = 换弦惩罚 + 品位移动 + 偏离偏好把位（4..9 品）惩罚；偏好高把位但不出 MAX_FRET。
     * 返回与输入等长的按法列表；空输入返回空。
     */
    fun finger(notes: List<Int>): List<Fretting> {
        if (notes.isEmpty()) return emptyList()
        val options = notes.map { candidates(it) }
        if (options.any { it.isEmpty() }) return emptyList() // 有音超出六弦 12 品可弹范围 → 交给上层提示
        // dp[i][j] = 第 i 个音选 options[i][j] 时的最小累计代价
        var prevCost = DoubleArray(options[0].size) { 0.0 }
        val prevIdx = Array(options.size) { IntArray(options[it].size) }
        for (i in 1 until options.size) {
            val curCost = DoubleArray(options[i].size) { Double.MAX_VALUE }
            for (j in options[i].indices) {
                val cur = options[i][j]
                for (k in options[i - 1].indices) {
                    val last = options[i - 1][k]
                    val cost = prevCost[k] + transition(last, cur)
                    if (cost < curCost[j]) { curCost[j] = cost; prevIdx[i][j] = k }
                }
            }
            prevCost = curCost
        }
        var best = 0
        for (j in 1 until prevCost.size) if (prevCost[j] < prevCost[best]) best = j
        val path = arrayOfNulls<Fretting>(options.size)
        var idx = best
        for (i in options.size - 1 downTo 0) {
            path[i] = options[i][idx]
            if (i > 0) idx = prevIdx[i][idx]
        }
        return path.map { it!! }
    }

    /** 相邻两音的转移代价：换弦 + 品位移动 + 偏低把位惩罚。 */
    private fun transition(a: Fretting, b: Fretting): Double {
        val stringChange = if (a.string != b.string) 2.0 else 0.0
        val fretMove = abs(a.fret - b.fret).toDouble() * 0.6
        // 偏好 4..9 品（高把位但不过头）；0 品开放弦轻微偏好
        val positionBias = when {
            b.fret in 4..9 -> 0.0
            b.fret == 0 -> 0.3
            else -> (if (b.fret < 4) 4 - b.fret else b.fret - 9) * 0.4
        }
        return stringChange + fretMove + positionBias
    }

    /** 合法性校验：全部按法在范围内且确实能弹出对应 midi。 */
    fun validate(notes: List<Int>, path: List<Fretting>): Boolean {
        if (notes.size != path.size) return false
        return notes.indices.all { i ->
            val f = path[i]
            f.valid && OPEN_STRINGS[f.string] + f.fret == notes[i]
        }
    }

    /** 生成 MusicXML 的 <notations><technical> TAB 指法片段（弦/品），供 GP 打开续改。 */
    fun toTabTechnical(f: Fretting): String =
        "<technical><string>${f.string + 1}</string><fret>${f.fret}</fret></technical>"
}
