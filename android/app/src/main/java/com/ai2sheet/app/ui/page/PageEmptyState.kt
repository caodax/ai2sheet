package com.ai2sheet.app.ui.page

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * 空态骨架：居中 M3 icon + 一句人话引导 + 一个 disabled 主按钮轮廓。
 * 只做视觉骨架，不含任何业务动作；按钮始终 disabled，不是能点的假按钮。
 */
@Composable
fun PageEmptyState(
    icon: ImageVector,
    guide: String,
    actionLabel: String,
    statusLine: String? = null,
    guideTag: String = "",
    statusTag: String = "",
    actionTag: String = "",
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Box(
                    modifier = Modifier.padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.size(16.dp))
            Text(
                text = guide,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = if (guideTag.isEmpty()) Modifier else Modifier.testTag(guideTag)
            )
            if (!statusLine.isNullOrEmpty()) {
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = statusLine,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    modifier = if (statusTag.isEmpty()) Modifier else Modifier.testTag(statusTag)
                )
            }
            Spacer(modifier = Modifier.size(20.dp))
            OutlinedButton(
                onClick = {},
                enabled = false,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .let { if (actionTag.isEmpty()) it else it.testTag(actionTag) }
            ) {
                Text(text = actionLabel, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
