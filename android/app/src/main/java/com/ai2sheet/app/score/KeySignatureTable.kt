package com.ai2sheet.app.score

/**
 * 五度圈表：fifths（-7..7）与关系大调 / 关系小调的主音 pitch class 一一对应。
 * 关系大小调共用同一个 <fifths>，移调面板按此表同列展示。
 */
object KeySignatureTable {

    data class KeyEntry(val fifths: Int, val majorPc: Int, val minorPc: Int) {
        val majorName: String get() = NAMES[(majorPc % 12 + 12) % 12]
        val minorName: String get() = NAMES[(minorPc % 12 + 12) % 12]
    }

    val NAMES = arrayOf("C", "D♭", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")

    /** 五度圈顺序，从 -7（C♭/a♭）到 +7（C♯/a♯）。 */
    val CIRCLE: List<KeyEntry> = listOf(
        KeyEntry(-7, 11, 8),  // C♭ / a♭
        KeyEntry(-6, 6, 3),   // G♭ / e♭
        KeyEntry(-5, 1, 10),  // D♭ / b♭
        KeyEntry(-4, 8, 5),   // A♭ / f
        KeyEntry(-3, 3, 0),   // E♭ / c
        KeyEntry(-2, 10, 7),  // B♭ / g
        KeyEntry(-1, 5, 2),   // F  / d
        KeyEntry(0, 0, 9),    // C  / a
        KeyEntry(1, 7, 4),    // G  / e
        KeyEntry(2, 2, 11),   // D  / b
        KeyEntry(3, 9, 6),    // A  / f♯
        KeyEntry(4, 4, 1),    // E  / c♯
        KeyEntry(5, 11, 8),   // B  / g♯
        KeyEntry(6, 6, 3),    // F♯ / d♯
        KeyEntry(7, 1, 10),   // C♯ / a♯
    )

    private val majorPcToFifths = mapOf(
        0 to 0, 7 to 1, 2 to 2, 9 to 3, 4 to 4, 11 to 5, 6 to 6,
        5 to -1, 10 to -2, 3 to -3, 8 to -4, 1 to -5,
    )

    private val minorPcToFifths = mapOf(
        9 to 0, 4 to 1, 11 to 2, 6 to 3, 1 to 4, 8 to 5, 3 to 6,
        2 to -1, 7 to -2, 0 to -3, 5 to -4, 10 to -5,
    )

    fun fifthsOfMajor(pc: Int): Int = majorPcToFifths[((pc % 12) + 12) % 12] ?: 0

    fun fifthsOfMinor(pc: Int): Int = minorPcToFifths[((pc % 12) + 12) % 12] ?: 0

    fun fifthsOf(tonicPc: Int, minor: Boolean): Int =
        if (minor) fifthsOfMinor(tonicPc) else fifthsOfMajor(tonicPc)

    /** 如「E♭ 大调」「c 小调」。 */
    fun labelOf(fifths: Int, minor: Boolean): String {
        val entry = CIRCLE.firstOrNull { it.fifths == fifths } ?: CIRCLE.first { it.fifths == 0 }
        return if (minor) "${entry.minorName} 小调" else "${entry.majorName} 大调"
    }

    /** 主音 pitch class：目标主音 pitch class − 原主音 pitch class，取 0..11（D♭→E♭ = +2、C→G = +7）。 */
    fun semitonesBetween(targetPc: Int, originPc: Int): Int =
        (((targetPc - originPc) % 12) + 12) % 12

    /** 某 pitch class 在「大调」「小调」下的显示名（移调面板同列展示用）。 */
    fun majorName(pc: Int): String = NAMES[((pc % 12) + 12) % 12]

    fun minorName(pc: Int): String = NAMES[((pc % 12) + 12) % 12].lowercase()
}
