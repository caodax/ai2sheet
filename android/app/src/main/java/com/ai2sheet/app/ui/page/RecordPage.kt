package com.ai2sheet.app.ui.page

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ai2sheet.app.audio.AudioFailureKind
import com.ai2sheet.app.audio.AudioProcessingException
import com.ai2sheet.app.audio.CaptureCapability
import com.ai2sheet.app.audio.SystemAudioCapture
import com.ai2sheet.app.transcribe.TranscribePipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val NO_NOTE_HINT = "这段没识别到清晰音符，换段单乐器或靠近点录"

@Composable
fun RecordPage(onOpenSheet: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = TranscribeSession.state

    LaunchedEffect(Unit) {
        if (TranscribeSession.capture == null) {
            val profile = withContext(Dispatchers.IO) { CaptureCapability.probe(context) }
            TranscribeSession.capture = profile
        }
    }
    val capture = TranscribeSession.capture

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            TranscribeSession.state = TranscribeState.Working("正在读入音频…")
            val result = withContext(Dispatchers.IO) { runPipeline(context, uri) }
            TranscribeSession.state = result
        }
    }

    // 系统内录：真拉 MediaProjection 授权；同意→抓系统播放流，拒绝/不支持/抓不到→归因+降级文件导入
    val captureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val granted = result.resultCode == android.app.Activity.RESULT_OK && result.data != null
        scope.launch {
            // 真机：拿授权结果去开 AudioPlaybackCapture；Robolectric 无真实 projection→openCapture 返回 null
            val captured = withContext(Dispatchers.IO) {
                if (granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    SystemAudioCapture.captureToWav(context, result.data!!, result.resultCode)
                } else null
            }
            val verdict = SystemAudioCapture.decide(Build.VERSION.SDK_INT, granted, captured != null)
            TranscribeSession.captureNote = verdict.subtitle
            if (verdict.shouldCapture && captured != null) {
                TranscribeSession.state = TranscribeState.Working("正在识别系统播放声音…")
                val out = withContext(Dispatchers.IO) { runPipeline(context, android.net.Uri.fromFile(captured)) }
                TranscribeSession.state = out
            } else {
                // 拒绝 / 不支持 / 抓不到：明确归因 + 自动降级文件导入，不弹第二次授权
                TranscribeSession.state = TranscribeState.Failed(verdict.humanMessage)
                TranscribeSession.captureNote = verdict.subtitle + " · 已切换到文件导入"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("page_record")
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Top
    ) {
        Text(
            text = "扒谱",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.size(8.dp))
        Text(
            text = TranscribeSession.captureNote.ifBlank { capture?.subtitle ?: "本机采样率探测中…" },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("text_capture_info")
        )
        capture?.fallbackNote?.let { note ->
            Spacer(modifier = Modifier.size(4.dp))
            Text(
                text = note,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.size(16.dp))

        Text(
            text = "分轨模式（四套权重已内置，装好即用，无下载）",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("text_stem_mode_title")
        )
        Spacer(modifier = Modifier.size(8.dp))
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            StemMode.values().forEach { mode ->
                FilterChip(
                    selected = TranscribeSession.stemMode == mode,
                    onClick = {
                        TranscribeSession.stemMode = mode
                        TranscribeSession.captureNote = if (mode.wired) mode.note else mode.note + "（本批未接线）"
                    },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("chip_stem_${mode.name}")
                )
                Spacer(modifier = Modifier.size(8.dp))
            }
        }
        Spacer(modifier = Modifier.size(4.dp))
        Text(
            text = TranscribeSession.stemMode.note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("text_stem_mode_note")
        )
        Spacer(modifier = Modifier.size(16.dp))

        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = "从本机选一首歌或一段录音，本地识别成谱",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = "支持 mp3 / wav / m4a / flac / ogg / aac，全程离线推理",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.size(16.dp))
                Button(
                    onClick = { picker.launch(arrayOf("audio/*")) },
                    modifier = Modifier
                        .height(52.dp)
                        .testTag("button_import"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(Icons.Filled.LibraryMusic, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("选择音频文件")
                }
            }
        }

        Spacer(modifier = Modifier.size(12.dp))

        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = "录手机里正在播放的声音",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = "需要系统录屏授权；抓不到或对方禁止录制时会自动改成文件导入",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.size(14.dp))
                Button(
                    onClick = {
                        val intent = SystemAudioCapture.createScreenCaptureIntent(context)
                        if (intent != null) {
                            captureLauncher.launch(intent)
                        } else {
                            val verdict = SystemAudioCapture.decide(Build.VERSION.SDK_INT, false, false)
                            TranscribeSession.captureNote = verdict.subtitle
                            TranscribeSession.state = TranscribeState.Failed(verdict.humanMessage)
                        }
                    },
                    modifier = Modifier
                        .height(52.dp)
                        .testTag("button_system_capture"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                ) {
                    Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("申请内录")
                }
            }
        }

        Spacer(modifier = Modifier.size(20.dp))

        when (state) {
            is TranscribeState.Working -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = state.stage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("text_status")
                    )
                }
            }
            is TranscribeState.Ready -> {
                Column(modifier = Modifier.testTag("text_status")) {
                    Text(
                        text = "识别完成 · ${state.noteCount} 个音符 · ${"%.1f".format(state.durationSec)} 秒",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = state.sourceDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = "MusicXML 已落盘：${state.musicXml.absolutePath}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.size(12.dp))
                    Button(onClick = onOpenSheet, modifier = Modifier.testTag("button_open_sheet")) {
                        Text("查看谱面")
                    }
                }
            }
            is TranscribeState.Failed -> {
                Column(modifier = Modifier.testTag("text_status")) {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Start
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = "换个文件或换一段更清楚的录音再试一次就好。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            else -> PageEmptyState(
                icon = Icons.Filled.LibraryMusic,
                guide = "导入一段音频，或录一段，开始出谱",
                actionLabel = "选择音频",
                statusLine = "导入已就绪：本地音频导入已接入",
                guideTag = "text_status",
                statusTag = "text_record_status",
                actionTag = "button_record_action",
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 280.dp)
            )
        }
        Spacer(modifier = Modifier.size(24.dp))
    }
}

/** 把异常统一翻成人话，任何空数据都不冒泡成崩溃。 */
private fun runPipeline(context: Context, uri: Uri): TranscribeState = try {
    val outDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "交付")
    val outcome = TranscribePipeline(context).run(uri, outDir)
    TranscribeState.Ready(
        score = outcome.score,
        noteCount = outcome.noteCount,
        durationSec = outcome.durationSec,
        musicXml = outcome.musicXmlFile,
        sourceDesc = outcome.sourceDesc,
        fileName = outcome.score.sourceLabel,
    )
} catch (e: AudioProcessingException) {
    TranscribeState.Failed(
        when (e.kind) {
            AudioFailureKind.NO_NOTES -> NO_NOTE_HINT
            AudioFailureKind.EMPTY -> "这个文件里没有音频，换个文件试试"
            AudioFailureKind.SILENT -> "这段几乎全是静音，换段单乐器或靠近点录"
            AudioFailureKind.TOO_SHORT -> e.message
            AudioFailureKind.UNSUPPORTED -> e.message
            AudioFailureKind.DECODE_FAILED -> e.message
        }
    )
} catch (e: Throwable) {
    TranscribeState.Failed("这段没处理成功（${e.javaClass.simpleName}），换段单乐器或靠近点录")
}
