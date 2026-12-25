package com.ai2sheet.app.score

import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.StringReader
import kotlin.math.roundToInt

/**
 * MusicXML 读取：把 partwise 3.1 的 <note> 还原成内部 ScoreModel。
 * 只读单声部主旋律（本工程只产单声部），兼容本工程 MusicXmlWriter 的自产格式，
 * 也兼容普通 MusicXML（step/alter/octave/duration/divisions/tempo/key）。
 * 纯 JVM 解析，不联网、不依赖 Android，曲库资产与用户导出文件共用。
 */
object MusicXmlReader {

    data class Parsed(val score: ScoreModel, val title: String, val composer: String, val rights: String)

    fun parse(xml: String): Parsed {
        // 剥离 DOCTYPE（外链 DTD 在断网/无缓存环境会触发 SAXParseException）；谱面数据不依赖 DTD
        val clean = xml.replace(Regex("<!DOCTYPE[^>]*>", RegexOption.DOT_MATCHES_ALL), "")
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            // 关闭外部实体，杜绝 XXE；本地资产与用户文件都不可触发网络/文件读取
            try { setFeature("http://apache.org/xml/features/disallow-doctype-decl", false) } catch (_: Exception) {}
            try { setFeature("http://xml.org/sax/features/external-general-entities", false) } catch (_: Exception) {}
            try { setFeature("http://xml.org/sax/features/external-parameter-entities", false) } catch (_: Exception) {}
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(clean)))
        doc.documentElement.normalize()

        val title = textOf(doc.getElementsByTagName("work-title").item(0))
        val composer = firstTextByType(doc, "creator")
        val rights = textOf(doc.getElementsByTagName("rights").item(0))

        var divisions = ScoreModel.DIVISIONS
        doc.getElementsByTagName("divisions").let { if (it.length > 0) textOf(it.item(0)).toIntOrNull()?.let { d -> if (d > 0) divisions = d } }

        var fifths = 0
        var minor = false
        doc.getElementsByTagName("fifths").let { if (it.length > 0) textOf(it.item(0)).toIntOrNull()?.let { fifths = it } }
        doc.getElementsByTagName("mode").let { if (it.length > 0) minor = textOf(it.item(0)).equals("minor", true) }

        var tempo = 120
        doc.getElementsByTagName("per-minute").let { if (it.length > 0) textOf(it.item(0)).toFloatOrNull()?.let { tempo = it.roundToInt().coerceIn(30, 300) } }
        if (tempo == 120) {
            doc.getElementsByTagName("sound").let { sounds ->
                for (i in 0 until sounds.length) {
                    val t = sounds.item(i).attributes?.getNamedItem("tempo")?.nodeValue?.toFloatOrNull()
                    if (t != null) { tempo = t.roundToInt().coerceIn(30, 300); break }
                }
            }
        }

        val stepBase = mapOf("C" to 0, "D" to 2, "E" to 4, "F" to 5, "G" to 7, "A" to 9, "B" to 11)
        val notes = ArrayList<NoteEvent>()
        val nodes = doc.getElementsByTagName("note")
        var cursorGrid = 0
        var secondsPerGrid = 60f / tempo / divisions
        for (i in 0 until nodes.length) {
            val n = nodes.item(i) as? Element ?: continue
            val isRest = n.getElementsByTagName("rest").length > 0
            val durTxt = textOf(n.getElementsByTagName("duration").item(0))
            val durGrid = (durTxt.toIntOrNull() ?: 1).coerceAtLeast(1)
            if (!isRest) {
                val pitchNode = n.getElementsByTagName("pitch").item(0) as? Element ?: continue
                val step = textOf(pitchNode.childNodes.let { cn ->
                    (0 until cn.length).firstOrNull { cn.item(it).nodeName == "step" }?.let { cn.item(it) }
                }).uppercase()
                val alter = textOf(pitchNode.childNodes.let { cn ->
                    (0 until cn.length).firstOrNull { cn.item(it).nodeName == "alter" }?.let { cn.item(it) }
                }).toIntOrNull() ?: 0
                val octave = textOf(pitchNode.childNodes.let { cn ->
                    (0 until cn.length).firstOrNull { cn.item(it).nodeName == "octave" }?.let { cn.item(it) }
                }).toIntOrNull() ?: 4
                val base = stepBase[step] ?: continue
                val midi = (octave + 1) * 12 + base + alter
                val startSec = cursorGrid * secondsPerGrid
                val endSec = (cursorGrid + durGrid) * secondsPerGrid
                notes.add(NoteEvent(midi, startSec, endSec, 96))
            }
            cursorGrid += durGrid
        }
        val durationSec = cursorGrid * secondsPerGrid
        // 主音音级由调号推：无精确 tonic 时按 fifths 落一个可被移调面板手改的默认主音
        val tonicPc = tonicPcFromFifths(fifths, minor)
        val label = title.ifBlank { "本地乐谱" }
        val score = ScoreModel(
            notes = notes.sortedBy { it.startSec },
            durationSec = durationSec,
            tempoBpm = tempo,
            tempoEstimated = false,
            keyFifths = fifths,
            keyTonicPc = tonicPc,
            keyIsMinor = minor,
            keyEstimated = false,
            keySignature = KeySignatureTable.labelOf(fifths, minor),
            sourceLabel = label,
        )
        return Parsed(score, label, composer, rights)
    }

    private fun tonicPcFromFifths(fifths: Int, minor: Boolean): Int {
        // 大调五度圈：C=0,G=7,D=2,A=9,E=4,B=11,F#=6 ...；小调取关系小调主音
        val majorPc = intArrayOf(0, 7, 2, 9, 4, 11, 6, 1, 8, 3, 10, 5)
        val m = majorPc[((fifths % 12) + 12) % 12]
        return if (minor) (m + 9) % 12 else m
    }

    private fun textOf(node: org.w3c.dom.Node?): String =
        node?.textContent?.trim() ?: ""

    private fun firstTextByType(doc: org.w3c.dom.Document, type: String): String {
        val nodes = doc.getElementsByTagName("creator")
        for (i in 0 until nodes.length) {
            val n = nodes.item(i)
            val t = n.attributes?.getNamedItem("type")?.nodeValue
            if (type.equals(t, true)) return textOf(n)
        }
        return ""
    }
}
