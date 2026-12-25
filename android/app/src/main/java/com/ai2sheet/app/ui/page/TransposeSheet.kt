package com.ai2sheet.app.ui.page

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.ai2sheet.app.score.KeySignatureTable
import com.ai2sheet.app.score.ScoreModel

/**
 * 移调面板：按五度圈列目标调，每行同列关系大调 / 关系小调（共用同一 <fifths>）。
 * 弹窗宽 320dp，不拉满全宽；每个可点条目高度 ≥48dp。
 */
@Composable
fun TransposeSheet(
    origin: ScoreModel,
    current: ScoreModel,
    onDismiss: () -> Unit,
    onApply: (fifths: Int, tonicPc: Int, minor: Boolean) -> Unit,
    onReset: () -> Unit,
) {
    var selFifths by remember { mutableIntStateOf(current.keyFifths) }
    var selTonic by remember { mutableIntStateOf(current.keyTonicPc) }
    var selMinor by remember { mutableStateOf(current.keyIsMinor) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .width(320.dp)
                .testTag("sheet_transpose"),
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 3.dp,
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "移调",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.size(2.dp))
                Text(
                    text = "原调 ${origin.keyLabel}（${if (origin.keyEstimated) "估计，可手改" else "无法估计，默认 C，可手改"}）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("text_transpose_origin")
                )
                Spacer(modifier = Modifier.size(8.dp))

                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    KeySignatureTable.CIRCLE.forEach { entry ->
                        val majorSel = selFifths == entry.fifths && !selMinor && selTonic == entry.majorPc
                        val minorSel = selFifths == entry.fifths && selMinor && selTonic == entry.minorPc
                        val isOrigin = entry.fifths == origin.keyFifths
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            KeyCell(
                                text = "${entry.majorName} 大调",
                                selected = majorSel,
                                isOrigin = isOrigin && !origin.keyIsMinor,
                                tag = "key_major_${entry.fifths}",
                                modifier = Modifier.weight(1f)
                            ) {
                                selFifths = entry.fifths; selTonic = entry.majorPc; selMinor = false
                            }
                            KeyCell(
                                text = "${entry.minorName} 小调",
                                selected = minorSel,
                                isOrigin = isOrigin && origin.keyIsMinor,
                                tag = "key_minor_${entry.fifths}",
                                modifier = Modifier.weight(1f)
                            ) {
                                selFifths = entry.fifths; selTonic = entry.minorPc; selMinor = true
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = "目标：${KeySignatureTable.labelOf(selFifths, selMinor)}（fifths $selFifths）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("text_transpose_target")
                )
                Spacer(modifier = Modifier.size(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onReset,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("btn_transpose_reset")
                    ) { Text("重置") }
                    Button(
                        onClick = { onApply(selFifths, selTonic, selMinor) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("btn_transpose_apply")
                    ) { Text("应用") }
                }
            }
        }
    }
}

@Composable
private fun KeyCell(
    text: String,
    selected: Boolean,
    isOrigin: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = when {
        selected -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .testTag(tag),
        shape = RoundedCornerShape(10.dp),
        color = bg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (isOrigin) {
                Spacer(modifier = Modifier.size(4.dp))
                Text(
                    text = "原调",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
