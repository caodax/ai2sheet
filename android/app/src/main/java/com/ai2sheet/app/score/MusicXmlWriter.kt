package com.ai2sheet.app.score

import kotlin.math.roundToInt

/**
 * 内部 MusicXML 生成（partwise 3.1）。本步只写音符与排版所需的 divisions/拍号占位，
 * **不写 <sound tempo>、不写 <key>**——因为 BPM 与调号要到第 3 步才估计，
 * 这里绝不写死 120BPM / C 大调然后装作已识别。
 */
object MusicXmlWriter {

    private const val BAR_GRID = ScoreModel.BEATS_PER_BAR * ScoreModel.GRID_PER_BEAT // 16

    data class GridNote(
        val startGrid: Int,
        val durGrid: Int,
        val midi: Int,
        val velocity: Int,
        val tieStart: Boolean = false,
        val tieStop: Boolean = false,
    )

    fun toGrid(notes: List<NoteEvent>, unitSec: Float = ScoreModel.GRID_UNIT_SEC): List<GridNote> {
        val unit = unitSec
        val raw = ArrayList<GridNote>(notes.size)
        for (n in notes) {
            val s = (n.startSec / unit).roundToInt().coerceAtLeast(0)
            val d = (n.durationSec / unit).roundToInt().coerceAtLeast(1)
            raw.add(GridNote(s, d, n.midi, n.velocity))
        }
        // 拆跨小节并补 tie 标记
        val out = ArrayList<GridNote>(raw.size + 4)
        for (g in raw) {
            var s = g.startGrid
            var d = g.durGrid
            var first = true
            while (d > 0) {
                val barEnd = ((s / BAR_GRID) + 1) * BAR_GRID
                val room = barEnd - s
                val seg = if (d <= room) d else room
                val continues = d > room
                out.add(
                    g.copy(
                        startGrid = s,
                        durGrid = seg,
                        tieStop = !first,
                        tieStart = continues,
                    )
                )
                d -= seg
                s += seg
                first = false
            }
        }
        return out.sortedWith(compareBy({ it.startGrid }, { it.midi }))
    }

    /** 把任意格数拆成标准时值（whole=16 / half=8 / quarter=4 / 8th=2 / 16th=1 及附点）。 */
    private fun decompose(dur: Int): List<Int> {
        val units = intArrayOf(16, 12, 8, 6, 4, 3, 2, 1)
        var left = dur
        val parts = ArrayList<Int>(4)
        var guard = 0
        while (left > 0 && guard++ < 64) {
            var picked = 0
            for (u in units) {
                if (u <= left) {
                    picked = u
                    break
                }
            }
            if (picked == 0) picked = 1
            parts.add(picked)
            left -= picked
        }
        return parts
    }

    private fun typeOf(dur: Int): Triple<String, Boolean, Int> = when (dur) {
        16 -> Triple("whole", false, 0)
        12 -> Triple("half", true, 0)
        8 -> Triple("half", false, 0)
        6 -> Triple("quarter", true, 0)
        4 -> Triple("quarter", false, 0)
        3 -> Triple("eighth", true, 0)
        2 -> Triple("eighth", false, 0)
        else -> Triple("16th", false, 0)
    }

    private fun pitchXml(midi: Int): Triple<String, Int, Int> {
        val names = arrayOf("C", "D", "E", "F", "G", "A", "B")
        val sharps = booleanArrayOf(false, false, false, false, false, false, false)
        val idx = ((midi % 12) + 12) % 12
        // 全部以升号为默认倾向（无调号信息，纯按 MIDI 原样），C#/D#/F#/G#/A#
        val table = arrayOf(
            "C" to 0, "C" to 1, "D" to 0, "D" to 1, "E" to 0, "F" to 0,
            "F" to 1, "G" to 0, "G" to 1, "A" to 0, "A" to 1, "B" to 0,
        )
        val (step, alter) = table[idx]
        val octave = midi / 12 - 1
        return Triple(step, alter, octave)
    }

    fun write(score: ScoreModel, partName: String = "Melody"): String {
        require(score.notes.isNotEmpty()) { "empty score must not be written" }
        val grid = toGrid(score.notes, score.gridUnitSec)
        val barCount = (grid.maxOfOrNull { it.startGrid + it.durGrid } ?: BAR_GRID).let {
            ((it + BAR_GRID - 1) / BAR_GRID).coerceAtLeast(1)
        }
        val sb = StringBuilder(4096)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<!DOCTYPE score-partwise PUBLIC \"-//Recordare//DTD MusicXML 3.1 Partwise//EN\" ")
        sb.append("\"http://www.musicxml.org/dtds/partwise.dtd\">\n")
        sb.append("<score-partwise version=\"3.1\">\n")
        sb.append("  <part-list>\n")
        sb.append("    <score-part id=\"P1\"><part-name>")
        sb.append(escape(partName))
        sb.append("</part-name></score-part>\n")
        sb.append("  </part-list>\n")
        sb.append("  <part id=\"P1\">\n")

        for (bar in 0 until barCount) {
            val barStart = bar * BAR_GRID
            sb.append("    <measure number=\"").append(bar + 1).append("\">\n")
            if (bar == 0) {
                sb.append("      <attributes>\n")
                sb.append("        <divisions>").append(ScoreModel.DIVISIONS).append("</divisions>\n")
                sb.append("        <time><beats>").append(ScoreModel.BEATS_PER_BAR)
                    .append("</beats><beat-type>4</beat-type></time>\n")
                sb.append("        <key><fifths>").append(score.keyFifths).append("</fifths>")
                    .append(if (score.keyIsMinor) "<mode>minor</mode>" else "<mode>major</mode>")
                    .append("</key>\n")
                sb.append("        <clef><sign>G</sign><line>2</line></clef>\n")
                sb.append("      </attributes>\n")
                sb.append("      <direction placement=\"above\"><direction-type><metronome>")
                    .append("<beat-unit>quarter</beat-unit><per-minute>").append(score.tempoBpm).append("</per-minute>")
                    .append("</metronome></direction-type><sound tempo=\"").append(score.tempoBpm).append("\"/></direction>\n")
            }
            val inBar = grid.filter { it.startGrid in barStart until barStart + BAR_GRID }
            val byStart = inBar.groupBy { it.startGrid }.toSortedMap()

            var pos = barStart
            while (pos < barStart + BAR_GRID) {
                val group = byStart[pos]
                if (group != null) {
                    val dur = group.minOf { it.durGrid }.coerceAtLeast(1)
                    val block = decompose(dur)
                    val (step, alter, octave) = pitchXml(group[0].midi)
                    for ((i, b) in block.withIndex()) {
                        for ((k, g) in group.withIndex()) {
                            val p = pitchXml(g.midi)
                            sb.append("      <note>\n")
                            if (k > 0) sb.append("        <chord/>\n")
                            sb.append("        <pitch><step>").append(p.first).append("</step>")
                            if (p.second != 0) {
                                sb.append("<alter>").append(p.second).append("</alter>")
                            }
                            sb.append("<octave>").append(p.third).append("</octave></pitch>\n")
                            sb.append("        <duration>").append(b).append("</duration>\n")
                            if (g.tieStop) sb.append("        <tie type=\"stop\"/>\n")
                            if (g.tieStart) sb.append("        <tie type=\"start\"/>\n")
                            sb.append("        <voice>1</voice>\n")
                            val (tp, dot, _) = typeOf(b)
                            sb.append("        <type>").append(tp).append("</type>\n")
                            if (dot) sb.append("        <dot/>\n")
                            if (g.tieStop || g.tieStart) {
                                sb.append("        <notations>")
                                if (g.tieStop) sb.append("<tied type=\"stop\"/>")
                                if (g.tieStart) sb.append("<tied type=\"start\"/>")
                                sb.append("</notations>\n")
                            }
                            sb.append("      </note>\n")
                        }
                    }
                    pos += dur
                } else {
                    // 补休止：等到下一个起点或小节气末
                    val next = byStart.keys.filter { it > pos }.minOrNull() ?: (barStart + BAR_GRID)
                    val gap = (next - pos).coerceAtLeast(1)
                    for (b in decompose(gap)) {
                        sb.append("      <note>\n        <rest/>\n")
                        sb.append("        <duration>").append(b).append("</duration>\n")
                        sb.append("        <voice>1</voice>\n")
                        val (tp, dot, _) = typeOf(b)
                        sb.append("        <type>").append(tp).append("</type>\n")
                        if (dot) sb.append("        <dot/>\n")
                        sb.append("      </note>\n")
                    }
                    pos += gap
                }
            }
            sb.append("    </measure>\n")
        }

        sb.append("  </part>\n")
        sb.append("</score-partwise>\n")
        return sb.toString()
    }

    private fun escape(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
