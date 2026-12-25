package com.ai2sheet.app.ui.page

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * 编辑页：未出谱时是空态骨架（按钮 disabled，文案「出谱后可在这里移调」），
 * 出谱后按钮可用，复用谱面页同一 [TransposeSheet] 弹窗——移调结果写回跨页共享会话，
 * 谱面渲染 / 导出 / MIDI / 播放读到同一份，不是点不动的假入口。
 */
@Composable
fun EditPage() {
    val state = TranscribeSession.state
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("page_edit")
    ) {
        Text(
            text = "编辑",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.size(8.dp))
        when (state) {
            is TranscribeState.Ready -> ReadyEdit(state)
            else -> PageEmptyState(
                icon = Icons.Filled.Edit,
                guide = "出谱后可在这里改音符、改时值、移调",
                actionLabel = "移调",
                statusLine = "出谱后可在这里移调",
                guideTag = "text_edit_empty",
                statusTag = "text_edit_status",
                actionTag = "button_edit_action",
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }
    }
}

@Composable
private fun ReadyEdit(ready: TranscribeState.Ready) {
    val session = TranscribeSession.ensureSession(ready.score)
    val current = session.current
    var showTranspose by remember(session) { mutableStateOf(false) }

    Text(
        text = "${ready.fileName} · ${current.notes.size} 个音符",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("text_edit_score_summary")
    )
    Spacer(modifier = Modifier.size(4.dp))
    Text(
        text = "当前调号 ${current.keyLabel}（估计，可手改）",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("text_edit_key")
    )
    Spacer(modifier = Modifier.size(4.dp))
    Text(
        text = "移调是编辑功能，不是自动识别；TAB 弦品待第 8 步重算。",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.size(12.dp))

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        FilledTonalButton(
            onClick = { showTranspose = true },
            modifier = Modifier
                .height(48.dp)
                .testTag("btn_edit_transpose")
        ) { Text("移调") }
        Spacer(modifier = Modifier.size(8.dp))
        OutlinedButton(
            onClick = { session.undo() },
            enabled = session.canUndo,
            modifier = Modifier
                .height(48.dp)
                .testTag("btn_edit_undo")
        ) { Text("撤销") }
        Spacer(modifier = Modifier.size(8.dp))
        OutlinedButton(
            onClick = { session.redo() },
            enabled = session.canRedo,
            modifier = Modifier
                .height(48.dp)
                .testTag("btn_edit_redo")
        ) { Text("重做") }
    }

    Text(
        text = "移调会同时更新谱面、调号与 MIDI，导出与播放同步生效。",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp)
    )

    if (showTranspose) {
        TransposeSheet(
            origin = session.origin,
            current = current,
            onDismiss = { showTranspose = false },
            onApply = { fifths, tonicPc, minor ->
                session.apply(fifths, tonicPc, minor)
                showTranspose = false
            },
            onReset = {
                session.reset()
                showTranspose = false
            }
        )
    }
}
