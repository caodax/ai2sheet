package com.ai2sheet.app.ui.page

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ai2sheet.app.export.ScoreExporter
import com.ai2sheet.app.export.ScoreImageExporter
import com.ai2sheet.app.playback.PlaybackEngine
import com.ai2sheet.app.playback.TonePlayer
import com.ai2sheet.app.render.ScoreHtmlBuilder
import com.ai2sheet.app.score.ScoreModel
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun SheetPage() {
    val state = TranscribeSession.state
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("page_sheet")
    ) {
        Text(
            text = "谱面",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.size(8.dp))

        when (state) {
            is TranscribeState.Ready -> {
                val session = TranscribeSession.ensureSession(state.score)
                ReadySheet(session, state.fileName, state.noteCount)
            }
            else -> PageEmptyState(
                icon = Icons.Filled.MusicNote,
                guide = "还没有乐谱，先去扒一段",
                actionLabel = "打开乐谱",
                guideTag = "text_sheet_empty",
                statusTag = "text_sheet_status",
                actionTag = "button_sheet_action",
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }
    }
}

@Composable
private fun ColumnScope.ReadySheet(session: ScoreSession, fileName: String, noteCount: Int) {
    val context = LocalContext.current
    val editor = session.editor
    // 当前谱面来自跨页共享会话：编辑页移调后切回本页，谱面/播放/导出读到同一份
    val current = session.current
    val engine = remember(session) { PlaybackEngine(current) }
    LaunchedEffect(current) { engine.updateScore(current) }

    var playing by remember(session) { mutableStateOf(false) }
    var cursorSec by remember(session) { mutableStateOf(0f) }
    var speed by remember(session) { mutableStateOf(1f) }
    var metronome by remember(session) { mutableStateOf(false) }
    var metronomeTicks by remember(session) { mutableStateOf(0) }
    var loopOn by remember(session) { mutableStateOf(false) }
    var loopStart by remember(session) { mutableStateOf(1) }
    var loopEnd by remember(session) { mutableStateOf(2) }
    var showTranspose by remember(session) { mutableStateOf(false) }
    var exportMsg by remember(session) { mutableStateOf("") }
    var webView by remember(session) { mutableStateOf<WebView?>(null) }

    val exporter = remember { ScoreExporter(context) }
    val imageExporter = remember { ScoreImageExporter(context) }
    val player = remember(session) { TonePlayer() }
    DisposableEffect(player) {
        onDispose { player.release() }
    }

    // playback: cursor advances; notes voiced with current (possibly transposed) midi
    LaunchedEffect(playing, current) {
        while (playing) {
            val r = engine.tick(50)
            cursorSec = r.cursorSec
            metronomeTicks += r.metronomeTicks
            r.startedNotes.forEach { n -> player.playNote(n.midi, n.durationSec / engine.speed, n.velocity / 127f) }
            repeat(r.metronomeTicks) { player.click() }
            if (r.reachedEnd) playing = false
            delay(50)
        }
    }
    LaunchedEffect(cursorSec, current) {
        val total = current.durationSec.coerceAtLeast(0.001f)
        val frac = (cursorSec / total).coerceIn(0f, 1f)
        webView?.evaluateJavascript("window.__ai2Cursor && window.__ai2Cursor($frac)", null)
    }

    Text(
        text = "${fileName} · ${current.notes.size} 个音符",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("text_score_summary")
    )
    Spacer(modifier = Modifier.size(4.dp))
    Text(
        text = tempoLine(current),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("text_tempo_bpm")
    )
    Spacer(modifier = Modifier.size(2.dp))
    Text(
        text = keyLine(current),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("text_key_sig")
    )
    Spacer(modifier = Modifier.size(6.dp))

    // 播放控制
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = {
                engine.metronomeEnabled = metronome
                engine.toggle()
                if (engine.state == PlaybackEngine.State.PLAYING) player.start() else player.stopAll()
                playing = engine.state == PlaybackEngine.State.PLAYING
            },
            modifier = Modifier.testTag("btn_play")
        ) {
            Icon(
                imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (playing) "暂停" else "播放"
            )
        }
        Text(
            text = "${fmt(cursorSec)} / ${fmt(current.durationSec)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("text_cursor")
        )
        Spacer(modifier = Modifier.size(8.dp))
        PlaybackEngine.SPEED_STEPS.forEach { s ->
            AssistChip(
                onClick = {
                    speed = engine.setSpeed(s)
                },
                label = { Text(if (s == 1f) "1x" else "${s}x") },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = if (speed == s) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .testTag("chip_speed_$s")
            )
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        AssistChip(
            onClick = {
                metronome = !metronome
                engine.metronomeEnabled = metronome
                metronomeTicks = 0
            },
            label = { Text("节拍器 ${Math.round(60f / engine.metronomeIntervalSec)}/分") },
            colors = AssistChipDefaults.assistChipColors(
                containerColor = if (metronome) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh
            ),
            modifier = Modifier.testTag("chip_metronome")
        )
        Spacer(modifier = Modifier.size(6.dp))
        AssistChip(
            onClick = {
                loopOn = !loopOn
                if (loopOn) engine.setLoopByBars(loopStart, loopEnd) else engine.clearLoop()
            },
            label = { Text("AB $loopStart-$loopEnd") },
            leadingIcon = { Icon(Icons.Filled.Repeat, contentDescription = null, modifier = Modifier.size(16.dp)) },
            colors = AssistChipDefaults.assistChipColors(
                containerColor = if (loopOn) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh
            ),
            modifier = Modifier.testTag("chip_loop")
        )
        IconButton(
            onClick = {
                if (loopEnd > loopStart) loopEnd -= 1
                if (loopOn) engine.setLoopByBars(loopStart, loopEnd)
            },
            modifier = Modifier.testTag("btn_loop_end_minus")
        ) { Text("−", fontWeight = FontWeight.Bold) }
        IconButton(
            onClick = {
                if (loopEnd < engine.barCount) loopEnd += 1
                if (loopOn) engine.setLoopByBars(loopStart, loopEnd)
            },
            modifier = Modifier.testTag("btn_loop_end_plus")
        ) { Text("+", fontWeight = FontWeight.Bold) }
    }

    Spacer(modifier = Modifier.size(4.dp))
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .testTag("surface_score"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        VexFlowScore(
            html = withCursor(ScoreHtmlBuilder.build(current)),
            onReady = { webView = it },
            modifier = Modifier.fillMaxSize()
        )
    }

    Spacer(modifier = Modifier.size(6.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = { showTranspose = true },
            modifier = Modifier
                .height(48.dp)
                .testTag("btn_transpose")
        ) { Text("移调") }
        FilledTonalButton(
            onClick = {
                exportMsg = if (!exporter.canExport(current)) exporter.emptyHint()
                else {
                    val r = exporter.export(current, "听歌成谱")
                    "MusicXML 已导出：${r.musicXml.uri}\nMIDI 已导出：${r.midi.uri}"
                }
            },
            enabled = exporter.canExport(current),
            modifier = Modifier
                .height(48.dp)
                .testTag("btn_export_musicxml")
        ) { Text("导出 MusicXML") }
        FilledTonalButton(
            onClick = {
                exportMsg = if (!exporter.canExport(current)) exporter.emptyHint()
                else {
                    val r = exporter.export(current, "听歌成谱-midi")
                    "MIDI 已导出：${r.midi.uri}"
                }
            },
            enabled = exporter.canExport(current),
            modifier = Modifier
                .height(48.dp)
                .testTag("btn_export_midi")
        ) { Text("导出 MIDI") }
        FilledTonalButton(
            onClick = {
                exportMsg = if (!imageExporter.canExport(current)) imageExporter.emptyHint()
                else {
                    val r = imageExporter.exportPdf(current, "听歌成谱")
                    "PDF 已导出：${r.first().uri}（${r.size} 页）"
                }
            },
            enabled = imageExporter.canExport(current),
            modifier = Modifier
                .height(48.dp)
                .testTag("btn_export_pdf")
        ) { Text("导出 PDF") }
        FilledTonalButton(
            onClick = {
                exportMsg = if (!imageExporter.canExport(current)) imageExporter.emptyHint()
                else {
                    val r = imageExporter.exportPng(current, "听歌成谱")
                    "PNG 已导出：${r.size} 页 · ${r.first().file.parent}"
                }
            },
            enabled = imageExporter.canExport(current),
            modifier = Modifier
                .height(48.dp)
                .testTag("btn_export_png")
        ) { Text("导出 PNG") }
        Spacer(modifier = Modifier.weight(1f))
        IconButton(
            onClick = {
                val s = session.undo()
                if (s != null) { engine.updateScore(s); engine.seek(0f); cursorSec = 0f; playing = false; player.stopAll() }
            },
            enabled = editor.canUndo,
            modifier = Modifier
                .size(48.dp)
                .testTag("btn_undo")
        ) { Icon(Icons.Filled.Undo, contentDescription = "撤销") }
        IconButton(
            onClick = {
                val s = session.redo()
                if (s != null) { engine.updateScore(s); engine.seek(0f); cursorSec = 0f; playing = false; player.stopAll() }
            },
            enabled = editor.canRedo,
            modifier = Modifier
                .size(48.dp)
                .testTag("btn_redo")
        ) { Icon(Icons.Filled.Redo, contentDescription = "重做") }
    }
    if (!exporter.canExport(current)) {
        Text(
            text = exporter.emptyHint(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .testTag("text_export_empty_hint")
        )
    }
    if (exportMsg.isNotBlank()) {
        Text(
            text = exportMsg,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .testTag("text_export_result")
        )
    }
    if (metronome && metronomeTicks > 0) {
        Text(
            text = "节拍器已打 ${metronomeTicks} 拍",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("text_metronome_ticks")
        )
    }

    if (showTranspose) {
        TransposeSheet(
            origin = session.origin,
            current = current,
            onDismiss = { showTranspose = false },
            onApply = { fifths, tonicPc, minor ->
                // 一次应用三处同步：score model 音高已平移 → 交给播放引擎 → 发声/MIDI/导出同步
                val next = session.apply(fifths, tonicPc, minor)
                engine.updateScore(next)
                engine.seek(cursorSec)
                player.stopAll()
                showTranspose = false
            },
            onReset = {
                val next = session.reset()
                engine.updateScore(next)
                engine.seek(cursorSec)
                player.stopAll()
                showTranspose = false
            }
        )
    }
}

private fun tempoLine(score: ScoreModel): String {
    val bpm = score.tempoBpm
    return if (score.tempoEstimated) "BPM $bpm（估计，可手改）"
    else "未测到稳定节拍，默认 $bpm，可手改"
}

private fun keyLine(score: ScoreModel): String {
    return when {
        score.keyManual -> "调号 ${score.keyLabel}（手改，可手改）"
        score.keyEstimated && score.keyConfidence < 0.30f ->
            "调号 ${score.keyLabel}（估计 ${(score.keyConfidence * 100).toInt()}%，置信度低，可手改）"
        score.keyEstimated -> "调号 ${score.keyLabel}（估计，可手改）"
        else -> "调号 ${score.keyLabel}（无法估计，默认 C，可手改）"
    }
}

private fun fmt(sec: Float): String {
    val s = sec.coerceAtLeast(0f)
    return String.format(Locale.US, "%d:%04.1f", (s / 60).toInt(), (s % 60))
}

/** 在 VexFlow 产物里注入游标层，只做定位，不改谱面渲染逻辑。 */
internal fun withCursor(html: String): String {
    val inject = "<style>#wrap{position:relative;}</style>" +
        "<div id=\"ai2sheet-cursor\" style=\"position:absolute;top:0;left:0;width:2px;height:100%;" +
        "background:#06750A;opacity:0.85;pointer-events:none;display:block;\"></div>" +
        "<script>window.__ai2Cursor=function(f){var w=document.getElementById('wrap');" +
        "var c=document.getElementById('ai2sheet-cursor');if(!w||!c){return;}" +
        "c.style.left=(Math.max(0,Math.min(1,f||0))*w.clientWidth)+'px';};</script>"
    return if (html.contains("</body>")) html.replace("</body>", inject + "</body>") else html + inject
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun VexFlowScore(
    html: String,
    onReady: (WebView) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = true
                settings.domStorageEnabled = true
                settings.blockNetworkLoads = true // 断网必须渲染：只读本地 assets/vexflow-min.js
                webViewClient = WebViewClient()
                setBackgroundColor(0x00000000)
                loadDataWithBaseURL("file:///android_asset/", html, "text/html", "UTF-8", null)
                onReady(this)
            }
        },
        update = { wv ->
            wv.loadDataWithBaseURL("file:///android_asset/", html, "text/html", "UTF-8", null)
            onReady(wv)
        }
    )
}
