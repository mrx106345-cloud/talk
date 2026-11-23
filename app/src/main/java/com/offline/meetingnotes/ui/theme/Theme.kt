package com.offline.meetingnotes.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val Evergreen = Color(0xFF1F6F5C)
private val EvergreenDark = Color(0xFF7FD1B9)
private val Sand = Color(0xFFF6F1E7)
private val Ink = Color(0xFF14181A)

private val LightColors = lightColorScheme(
    primary = Evergreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEDE2),
    onPrimaryContainer = Color(0xFF05201A),
    secondary = Color(0xFF4A635B),
    background = Sand,
    onBackground = Ink,
    surface = Color(0xFFFFFCF6),
    onSurface = Ink,
    surfaceVariant = Color(0xFFE6E1D6),
    error = Color(0xFFB3261E),
)

private val DarkColors = darkColorScheme(
    primary = EvergreenDark,
    onPrimary = Color(0xFF00382C),
    primaryContainer = Color(0xFF005141),
    onPrimaryContainer = Color(0xFFA6F2DA),
    secondary = Color(0xFFB1CCC3),
    background = Color(0xFF0E1413),
    onBackground = Color(0xFFE2E9E6),
    surface = Color(0xFF141A19),
    onSurface = Color(0xFFE2E9E6),
    surfaceVariant = Color(0xFF26302E),
    error = Color(0xFFF2B8B5),
)

@Composable
fun MeetingNotesTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = Color.Transparent.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }
    MaterialTheme(colorScheme = colors, content = content)
}
