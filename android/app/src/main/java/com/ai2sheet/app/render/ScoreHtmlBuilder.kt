package com.ai2sheet.app.render

import com.ai2sheet.app.score.MusicXmlWriter
import com.ai2sheet.app.score.ScoreModel

/**
 * 谱面 HTML：本地 assets/vexflow-min.js + 内联数据，全部离线可用（断网照渲染，无 CDN）。
 * 排版沿用与 MusicXML 相同的 16 分网格与「4/4 占位」策略，BPM/调号在 UI 上明确标注待估。
 */
object ScoreHtmlBuilder {

    private fun vexKey(midi: Int): String {
        val table = arrayOf(
            "c", "c#", "d", "d#", "e", "f", "f#", "g", "g#", "a", "a#", "b",
        )
        val name = table[((midi % 12) + 12) % 12]
        val octave = midi / 12 - 1
        return "$name/$octave"
    }

    private fun vexDuration(dur: Int): String = when (dur) {
        16 -> "w"
        12 -> "hd"
        8 -> "h"
        6 -> "qd"
        4 -> "q"
        3 -> "8d"
        2 -> "8"
        else -> "16"
    }

    data class VexChunk(val keys: List<String>, val duration: String, val grid: Int)

    /** 把音符折成 VexFlow 可直接吃的块序列（含补齐休止）。 */
    fun toChunks(score: ScoreModel): List<VexChunk> {
        if (score.notes.isEmpty()) return emptyList()
        val grid = MusicXmlWriter.toGrid(score.notes)
        val barGrid = ScoreModel.BEATS_PER_BAR * ScoreModel.GRID_PER_BEAT
        val totalGrid = (grid.maxOfOrNull { it.startGrid + it.durGrid } ?: barGrid)
        val out = ArrayList<VexChunk>()
        val byStart = grid.groupBy { it.startGrid }
        var pos = 0
        while (pos < totalGrid) {
            val group = byStart[pos]
            if (group != null) {
                val dur = group.minOf { it.durGrid }.coerceAtLeast(1)
                out.add(
                    VexChunk(
                        keys = group.map { vexKey(it.midi) },
                        duration = vexDuration(dur),
                        grid = dur,
                    )
                )
                pos += dur
            } else {
                val next = byStart.keys.filter { it > pos }.minOrNull() ?: totalGrid
                var gap = (next - pos).coerceAtLeast(1)
                // 休止最长用四分休止循环拼，避免 VexFlow 对超长休止的排版压力
                while (gap > 0) {
                    val take = when {
                        gap >= 16 -> 16
                        gap >= 8 -> 8
                        gap >= 4 -> 4
                        gap >= 2 -> 2
                        else -> 1
                    }
                    out.add(VexChunk(keys = listOf("b/4"), duration = vexDuration(take) + "r", grid = take))
                    gap -= take
                    pos += take
                }
                continue
            }
            // 小节边界补齐
            val barLeft = barGrid - (pos % barGrid)
            if (barLeft in 1 until barGrid && pos + barLeft <= totalGrid) {
                var gap = barLeft
                while (gap > 0) {
                    val take = when {
                        gap >= 4 -> 4
                        gap >= 2 -> 2
                        else -> 1
                    }
                    out.add(VexChunk(keys = listOf("b/4"), duration = vexDuration(take) + "r", grid = take))
                    gap -= take
                    pos += take
                }
            }
        }
        return out
    }

    fun build(score: ScoreModel, dark: Boolean = true): String {
        val chunks = toChunks(score)
        val json = StringBuilder()
        json.append("[")
        for ((i, c) in chunks.withIndex()) {
            if (i > 0) json.append(",")
            json.append("{\"keys\":[")
            for ((j, k) in c.keys.withIndex()) {
                if (j > 0) json.append(",")
                json.append("\"").append(k).append("\"")
            }
            json.append("],\"dur\":\"").append(c.duration).append("\",\"grid\":").append(c.grid).append("}")
        }
        json.append("]")

        val ink = if (dark) "#E8F5E9" else "#1B1B1B"
        val html = StringBuilder()
        html.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
        html.append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,maximum-scale=1\">")
        html.append("<style>html,body{margin:0;padding:0;background:transparent;}")
        html.append("#wrap{padding:6px 2px 10px 2px;}#vf{width:100%;}</style>")
        html.append("<script src=\"file:///android_asset/vexflow-min.js\"></script>")
        html.append("</head><body><div id=\"wrap\"><div id=\"vf\"></div></div>")
        html.append("<script>\nvar DATA=").append(json).append(";\n")
        html.append(
            """
var INK = "$ink";
function render() {
  var w = Math.max(320, document.getElementById('vf').clientWidth || window.innerWidth || 360);
  var barGrid = 16, perRow = w >= 640 ? 2 : 1;
  var bars = [], cur = [], acc = 0;
  for (var i = 0; i < DATA.length; i++) {
    cur.push(DATA[i]);
    acc += DATA[i].grid;
    if (acc >= barGrid) { bars.push(cur); cur = []; acc = 0; }
  }
  if (cur.length > 0) bars.push(cur);
  if (bars.length === 0) { document.body.innerHTML = '<div style="color:' + INK + ';font:14px sans-serif;padding:12px">还没有音符</div>'; return; }
  var rows = Math.ceil(bars.length / perRow);
  var staveH = 130, topPad = 14;
  var height = rows * staveH + topPad * 2;
  var renderer = new Vex.Flow.Renderer(document.getElementById('vf'), Vex.Flow.Renderer.Backends.SVG);
  renderer.resize(w, height);
  var ctx = renderer.getContext();
  ctx.setFillStyle(INK); ctx.setStrokeStyle(INK);
  for (var b = 0; b < bars.length; b++) {
    var row = Math.floor(b / perRow), col = b % perRow;
    var barW = Math.floor((w - 10) / perRow) - 6;
    var x = 6 + col * (barW + 6);
    var y = topPad + row * staveH;
    var stave = new Vex.Flow.Stave(x, y, barW);
    if (b % perRow === 0) { stave.addClef('treble'); }
    if (b === 0) { stave.addTimeSignature('4/4'); }
    stave.setContext(ctx).draw();
    var vnotes = [];
    for (var k = 0; k < bars[b].length; k++) {
      var n = bars[b][k];
      var isRest = n.dur.indexOf('r') >= 0;
      vnotes.push(new Vex.Flow.StaveNote({clef: 'treble', keys: n.keys, duration: n.dur, auto_stem: true}));
    }
    if (vnotes.length === 0) { vnotes.push(new Vex.Flow.StaveNote({clef:'treble', keys:['b/4'], duration:'wr'})); }
    try {
      var voice = new Vex.Flow.Voice({num_beats: 4, beat_value: 4}).setMode(Vex.Flow.Voice.Mode.SOFT);
      voice.addTickables(vnotes);
      new Vex.Flow.Formatter().joinVoices([voice]).format([voice], barW - 40);
      voice.draw(ctx, stave);
    } catch (e) { }
  }
  document.title = 'ok:' + bars.length;
  if (window.__report) { window.__report(height); }
}
render();
"""
        )
        html.append("</script></body></html>")
        return html.toString()
    }
}
