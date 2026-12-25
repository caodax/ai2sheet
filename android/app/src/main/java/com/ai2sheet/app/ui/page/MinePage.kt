package com.ai2sheet.app.ui.page

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ai2sheet.app.score.LocalScoreLibrary
import java.io.File

/**
 * 我的页：本地乐谱分区（assets 内置公有领域曲目 + 用户导出的 MusicXML，按时间倒序）。
 * 4 页导航不变、不新建发现页。点开交给 [onOpenScore]（AppShell 注入会话并跳谱面页复用播放/移调/导出）。
 */
@Composable
fun MinePage(onOpenScore: (key: String, source: String) -> Unit) {
    val context = LocalContext.current
    val builtIn = remember { LocalScoreLibrary.builtInEntries() }
    val exportDir = remember {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        File(base, "export")
    }
    val exported = remember { LocalScoreLibrary.scanExported(exportDir) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("page_mine")
    ) {
        Text(
            text = "我的",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.size(8.dp))
        Text(
            text = "本地乐谱",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.size(6.dp))
        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
            items(builtIn, key = { it.key }) { e ->
                ScoreRow(title = e.title, subtitle = e.subtitle, tag = "song_${e.key}") {
                    onOpenScore(e.key, "assets")
                }
            }
            if (exported.isNotEmpty()) {
                item { HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp)) }
                items(exported, key = { it.key }) { e ->
                    ScoreRow(title = e.title, subtitle = e.subtitle, tag = "export_song") {
                        onOpenScore(e.key, "file")
                    }
                }
            }
            if (builtIn.isEmpty() && exported.isEmpty()) {
                item {
                    PageEmptyState(
                        icon = Icons.Filled.Person,
                        guide = "暂无乐谱，先去扒一段",
                        actionLabel = "导出记录",
                        guideTag = "text_mine_empty",
                        actionTag = "button_mine_action",
                        modifier = Modifier.fillMaxWidth().height(280.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ScoreRow(title: String, subtitle: String, tag: String, onClick: () -> Unit) {
    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(modifier = Modifier.padding(16.dp)) {
            Column {
                Text(text = title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(modifier = Modifier.size(4.dp))
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
