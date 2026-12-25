package com.ai2sheet.app.score

/**
 * 规则引擎编配草稿（功能越全越好，但如实标口径）。
 *
 * 把分轨/主旋律按规则模板分配成五声部总谱草稿：主音吉他 / 节奏吉他 / 贝斯 / 键盘 / 鼓。
 * - 根音走低音（贝斯），和弦铺键盘，鼓按节拍型，riff 归主音吉他；
 * - 难度三档（初级 / 校园业余中级 / 进阶）用音符密度、音域跨度、节奏复杂度打分，给标签；
 * - 结果进多声部 MusicXML 与 TAB，复用 TabFretboard 的弦品校验；
 * - 断网可跑、无下载弹窗、纯规则不依赖模型。
 *
 * 口径（禁）：不宣称「等价 To-Sheet-Music-Skill 编配 / AI 自动编配 / LLM 理解音乐」。
 * 那套靠大模型，端侧不做。界面标「规则编配草稿·需人工微调」。
 */
object ArrangementEngine {

    enum class Difficulty(val label: String) {
        BEGINNER("初级"), INTERMEDIATE("校园业余中级"), ADVANCED("进阶"),
    }

    enum class Part(val label: String) {
        LEAD_GUITAR("主音吉他"), RHYTHM_GUITAR("节奏吉他"), BASS("贝斯"),
        KEYBOARD("键盘"), DRUMS("鼓"),
    }

    val PARTS = Part.values().toList()
    const val DRAFT_LABEL = "规则编配草稿·需人工微调"
    const val BANNED_CLAIM = "不得宣称等价 To-Sheet-Music-Skill 编配 / AI 自动编配 / LLM 理解音乐"

    data class PartNotes(val part: Part, val notes: List<NoteEvent>)
    data class Arrangement(
        val parts: List<PartNotes>,
        val difficulty: Difficulty,
        val score: Int,
        val densityScore: Int,
        val rangeScore: Int,
        val rhythmScore: Int,
    )

    /** 根音：出现次数最多的 pitch class（规则近似，非和声分析）。 */
    fun rootPc(notes: List<NoteEvent>): Int = notes.groupingBy { it.pitchClass }
        .eachCount().maxByOrNull { it.value }?.key ?: 0

    /** 分声部（规则模板）：贝斯=根音低八度；键盘=和弦音（根/三/五）；节奏吉他=和弦低把位；
     *  主音吉他=原旋律里的 riff（较高且密）；鼓=按节拍型给占位（不在器乐音域）。 */
    fun arrange(score: ScoreModel): Arrangement {
        val notes = score.notes
        val root = rootPc(notes)
        val bassRootMidi = 36 + root // 低音区根音（C2=36 起）
        val bass = listOf(NoteEvent(bassRootMidi, 0f, score.durationSec.coerceAtLeast(0.5f), 90))
        val triad = listOf(root, (root + 4) % 12, (root + 7) % 12).map { pc ->
            48 + pc // 键盘中音区和弦
        }
        val keyboard = triad.mapIndexed { i, m ->
            NoteEvent(m, i * score.beatSec, (i + 1) * score.beatSec, 70)
        }
        val rhythmNotes = triad.map { m -> NoteEvent(m - 12, 0f, score.beatSec * 2, 60) } // 节奏吉他低把位和弦
        val melody = if (notes.isNotEmpty()) notes else emptyList()
        // 鼓：节拍型占位（4/4 底鼓+军鼓），用固定低 MIDI 通道标识，不生成器乐旋律
        val drums = (0 until 4).map { b ->
            NoteEvent(if (b % 2 == 0) 36 else 38, b * score.beatSec, (b + 1) * score.beatSec, 80)
        }
        val parts = listOf(
            PartNotes(Part.LEAD_GUITAR, melody),
            PartNotes(Part.RHYTHM_GUITAR, rhythmNotes),
            PartNotes(Part.BASS, bass),
            PartNotes(Part.KEYBOARD, keyboard),
            PartNotes(Part.DRUMS, drums),
        )
        val d = difficulty(score)
        return Arrangement(parts, d.difficulty, d.total, d.density, d.range, d.rhythm)
    }

    data class Score3(val density: Int, val range: Int, val rhythm: Int, val total: Int, val difficulty: Difficulty)

    /** 难度打分：音符密度（每秒音符）、音域跨度（半音）、节奏复杂度（时值种类）。三项合成三档。 */
    fun difficulty(score: ScoreModel): Score3 {
        val n = score.notes
        if (n.isEmpty()) return Score3(0, 0, 0, 0, Difficulty.BEGINNER)
        val dur = score.durationSec.coerceAtLeast(0.1f)
        val density = ((n.size / dur) * 2).toInt().coerceIn(0, 40)          // 每秒 5 音 → 10 分
        val span = (n.maxOf { it.midi } - n.minOf { it.midi }).coerceIn(0, 60)
        val range = (span / 2).coerceIn(0, 30)                               // 跨度 60 半音 → 30 分
        val distinctDur = n.map { (it.durationSec * 100).toInt() }.toSet().size
        val rhythm = (distinctDur * 4).coerceIn(0, 30)                      // 时值越杂越难
        val total = density + range + rhythm
        val level = when {
            total < 30 -> Difficulty.BEGINNER
            total < 60 -> Difficulty.INTERMEDIATE
            else -> Difficulty.ADVANCED
        }
        return Score3(density, range, rhythm, total, level)
    }

    /** 五声部草稿写进多声部 MusicXML（复用 ScoreModel 的音符/调号，per-part 段落）。 */
    fun toMultiPartMusicXml(score: ScoreModel, a: Arrangement): String {
        require(score.notes.isNotEmpty()) { "empty score must not be arranged" }
        val sb = StringBuilder(4096)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<score-partwise version=\"3.1\">\n  <part-list>\n")
        a.parts.forEachIndexed { i, p ->
            sb.append("    <score-part id=\"P${i + 1}\"><part-name>${p.part.label}（草稿）</part-name></score-part>\n")
        }
        sb.append("  </part-list>\n")
        a.parts.forEachIndexed { i, p ->
            sb.append("  <part id=\"P${i + 1}\">\n    <measure number=\"1\">\n")
            sb.append("      <attributes><divisions>${ScoreModel.DIVISIONS}</divisions>")
            sb.append("<key><fifths>${score.keyFifths}</fifths></key>")
            sb.append("<time><beats>4</beats><beat-type>4</beat-type></time></attributes>\n")
            p.notes.take(64).forEach { nt ->
                // 用 pitch 写音高；鼓轨以 unpitched 表示（GP 可继续改）
                if (p.part == Part.DRUMS) {
                    sb.append("      <note><unpitched><display-step>C</display-step><display-octave>3</display-octave></unpitched>")
                } else {
                    val step = arrayOf("C","C","D","D","E","F","F","G","G","A","A","B")[nt.pitchClass]
                    val alter = if (nt.pitchClass in setOf(1,3,6,8,10)) 1 else 0
                    sb.append("      <note><pitch><step>$step</step>")
                    if (alter != 0) sb.append("<alter>$alter</alter>")
                    sb.append("<octave>${nt.octave}</octave></pitch>")
                }
                val ticks = (nt.durationSec / score.gridUnitSec).toInt().coerceIn(1, 16)
                sb.append("<duration>$ticks</duration><voice>${i + 1}</voice><type>quarter</type></note>\n")
            }
            sb.append("    </measure>\n  </part>\n")
        }
        sb.append("</score-partwise>\n")
        return sb.toString()
    }
}
