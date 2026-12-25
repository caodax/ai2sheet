package com.ai2sheet.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val Ai2SheetDarkScheme = darkColorScheme(
    primary = Green80,
    onPrimary = Green20,
    primaryContainer = GreenContainer,
    onPrimaryContainer = OnGreenContainer,
    inversePrimary = Green40,
    secondary = Secondary80,
    onSecondary = Secondary20,
    secondaryContainer = Secondary30,
    onSecondaryContainer = Secondary90,
    tertiary = Tertiary80,
    onTertiary = Tertiary20,
    tertiaryContainer = Tertiary30,
    onTertiaryContainer = Tertiary90,
    background = Neutral10,
    onBackground = Neutral90,
    surface = Neutral10,
    onSurface = Neutral90,
    surfaceVariant = NeutralVariant30,
    onSurfaceVariant = NeutralVariant90,
    surfaceTint = Green80,
    inverseSurface = Neutral90,
    inverseOnSurface = Neutral20,
    error = ErrorDark,
    onError = ErrorContainerDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = ErrorDark,
    outline = NeutralVariant70,
    outlineVariant = NeutralVariant30,
    scrim = Neutral10,
    surfaceBright = Neutral40,
    surfaceDim = Neutral10,
    surfaceContainerLowest = androidx.compose.ui.graphics.Color(0xFF0A0D0A),
    surfaceContainerLow = Neutral10,
    surfaceContainer = Neutral20,
    surfaceContainerHigh = Neutral30,
    surfaceContainerHighest = Neutral40
)

/**
 * 深色 M3 Expressive 主题。
 * dynamicColor = true 时（Android 12+）走 Monet 动态取色，失败回落到 #06750A 固定深色色板。
 */
@Composable
fun Ai2SheetTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme: ColorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            runCatching { dynamicDarkColorScheme(context) }.getOrDefault(Ai2SheetDarkScheme)
        }
        darkTheme -> Ai2SheetDarkScheme
        else -> Ai2SheetDarkScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = colorScheme.surfaceContainerLowest.toArgb()
            window.navigationBarColor = colorScheme.surfaceContainerLowest.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Ai2SheetTypography,
        shapes = Ai2SheetShapes,
        content = content
    )
}
