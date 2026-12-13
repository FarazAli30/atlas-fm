package com.atlas.fm
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val DarkC = darkColorScheme(
    primary = Color(0xFF8AB4FF), onPrimary = Color(0xFF00255C), primaryContainer = Color(0xFF2B3F6B), onPrimaryContainer = Color(0xFFDCE6FF),
    secondaryContainer = Color(0xFF2A3350), background = Color(0xFF14181C), surface = Color(0xFF1E2327), surfaceVariant = Color(0xFF283037),
    onSurface = Color(0xFFE3E8EC), onSurfaceVariant = Color(0xFF9AA5AE), outline = Color(0xFF3A444C),
    surfaceContainer = Color(0xFF232A30), surfaceContainerHigh = Color(0xFF2A3239), surfaceContainerHighest = Color(0xFF313A42), surfaceContainerLow = Color(0xFF1A1F23)
)
val AmoledC = DarkC.copy(background = Color.Black, surface = Color.Black, surfaceContainer = Color(0xFF0B0B0B), surfaceContainerHigh = Color(0xFF121212), surfaceContainerHighest = Color(0xFF1A1A1A), surfaceContainerLow = Color.Black)
val LightC = lightColorScheme(
    primary = Color(0xFF2F5FD0), primaryContainer = Color(0xFFDCE6FF), onPrimaryContainer = Color(0xFF0B2A6B),
    background = Color(0xFFF4F6F8), surface = Color(0xFFFFFFFF), surfaceVariant = Color(0xFFE6EAEE),
    surfaceContainer = Color(0xFFEDF0F3), surfaceContainerHigh = Color(0xFFE7EBEF), surfaceContainerHighest = Color(0xFFE1E5E9), surfaceContainerLow = Color(0xFFF7F9FA)
)

@Composable fun AtlasTheme(mode: Int, c: @Composable () -> Unit) {
    val d = when (mode) { 1 -> false; 2, 3 -> true; else -> isSystemInDarkTheme() }
    MaterialTheme(colorScheme = if (!d) LightC else if (mode == 3) AmoledC else DarkC, content = c)
}
