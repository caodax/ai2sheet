package com.ai2sheet.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai2sheet.app.score.MusicXmlReader
import com.ai2sheet.app.ui.nav.AppRoute
import com.ai2sheet.app.ui.nav.NavState
import com.ai2sheet.app.ui.page.EditPage
import com.ai2sheet.app.ui.page.MinePage
import com.ai2sheet.app.ui.page.RecordPage
import com.ai2sheet.app.ui.page.SheetPage
import com.ai2sheet.app.ui.page.TranscribeSession
import com.ai2sheet.app.ui.page.TranscribeState
import com.ai2sheet.app.ui.theme.Ai2Motion
import java.io.File

private val RAIL_BREAKPOINT = 600.dp

/**
 * 应用外壳：窄屏底部 4 项导航，宽屏（≥600dp）切 NavigationRail，同样 4 项。
 * 本步只搭壳，页面内不填任何业务内容。
 */
@Composable
fun AppShell(navState: NavState) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wide = maxWidth >= RAIL_BREAKPOINT
        val current = navState.current

        if (wide) {
            Row(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 2.dp
                ) {
                    NavigationRail(
                        modifier = Modifier.widthIn(min = 88.dp),
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        header = {
                            Spacer(modifier = Modifier.size(8.dp))
                        }
                    ) {
                        Spacer(modifier = Modifier.size(12.dp))
                        AppRoute.entries.forEach { route ->
                            NavigationRailItem(
                                selected = current == route,
                                onClick = { navState.select(route) },
                                icon = {
                                    Icon(
                                        imageVector = if (current == route) route.selectedIcon else route.unselectedIcon,
                                        contentDescription = null,
                                        modifier = Modifier.size(24.dp)
                                    )
                                },
                                label = { Text(stringResource(route.labelRes), style = MaterialTheme.typography.labelMedium) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier
                                    .heightIn(min = 56.dp)
                                    .testTag("tab_${route.route}")
                            )
                        }
                    }
                }
                PageHost(
                    route = current,
                    navState = navState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 16.dp)
                )
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        tonalElevation = 3.dp
                    ) {
                        AppRoute.entries.forEach { route ->
                            NavigationBarItem(
                                selected = current == route,
                                onClick = { navState.select(route) },
                                icon = {
                                    Icon(
                                        imageVector = if (current == route) route.selectedIcon else route.unselectedIcon,
                                        contentDescription = null,
                                        modifier = Modifier.size(24.dp)
                                    )
                                },
                                label = { Text(stringResource(route.labelRes), style = MaterialTheme.typography.labelMedium) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("tab_${route.route}")
                            )
                        }
                    }
                }
            ) { innerPadding ->
                PageHost(
                    route = current,
                    navState = navState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 24.dp, vertical = 16.dp)
                )
            }
        }
    }
}

@Composable
private fun PageHost(route: AppRoute, navState: NavState, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = route,
        transitionSpec = {
            (fadeIn(animationSpec = Ai2Motion.soft) + scaleIn(
                initialScale = 0.96f,
                animationSpec = Ai2Motion.snappy
            )).togetherWith(fadeOut(animationSpec = Ai2Motion.soft))
        },
        label = "page",
        modifier = modifier
    ) { target ->
        PageContent(route = target, navState = navState)
    }
}

@Composable
private fun PageContent(route: AppRoute, navState: NavState) {
    val context = LocalContext.current
    when (route) {
        AppRoute.Record -> RecordPage(onOpenSheet = { navState.select(AppRoute.Sheet) })
        AppRoute.Sheet -> SheetPage()
        AppRoute.Edit -> EditPage()
        AppRoute.Mine -> MinePage(onOpenScore = { key, source ->
            val xml = try {
                if (source == "assets") {
                    context.assets.open(key).bufferedReader().use { it.readText() }
                } else {
                    File(key).readText(Charsets.UTF_8)
                }
            } catch (_: Throwable) { "" }
            if (xml.isNotBlank()) {
                try {
                    val parsed = MusicXmlReader.parse(xml)
                    if (parsed.score.notes.isNotEmpty()) {
                        val fakeFile = File(context.getExternalFilesDir(null) ?: context.filesDir, "曲库-${parsed.title}.musicxml")
                        fakeFile.writeText(xml, Charsets.UTF_8)
                        TranscribeSession.state = TranscribeState.Ready(
                            score = parsed.score,
                            noteCount = parsed.score.notes.size,
                            durationSec = parsed.score.durationSec,
                            musicXml = fakeFile,
                            sourceDesc = "${parsed.title} · ${parsed.composer} · ${parsed.rights}（本地乐谱）",
                            fileName = parsed.title,
                        )
                        TranscribeSession.ensureSession(parsed.score)
                        navState.select(AppRoute.Sheet)
                    }
                } catch (_: Throwable) {
                    // 解析失败不造空谱、不弹假成功；留在我的页
                }
            }
        })
    }
}
