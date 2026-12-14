package com.atlas.fm
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val THEMES = listOf("System", "Atlas Light", "Graphite", "Midnight", "Nord", "Dracula", "Rosé Pine")

// Palette values from Atlas's atlas-themes.json
private fun th(dark: Boolean, bg: Long, fg: Long, pri: Long, onPri: Long, muted: Long, mutedFg: Long, line: Long): ColorScheme {
    val b = Color(bg); val f = Color(fg); val p = Color(pri); val m = Color(muted)
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = p, onPrimary = Color(onPri), primaryContainer = p.copy(alpha = .24f), onPrimaryContainer = f,
        secondaryContainer = m, onSecondaryContainer = f, background = b, onBackground = f, surface = b, onSurface = f,
        surfaceVariant = m, onSurfaceVariant = Color(mutedFg), outline = Color(line), outlineVariant = Color(line),
        surfaceContainerLowest = b, surfaceContainerLow = b, surfaceContainer = m, surfaceContainerHigh = m, surfaceContainerHighest = m
    )
}

@Composable fun AtlasTheme(mode: Int, c: @Composable () -> Unit) {
    val s = when (if (mode == 0) (if (isSystemInDarkTheme()) 2 else 1) else mode) {
        1 -> th(false, 0xFFFFFFFF, 0xFF1D1D1F, 0xFF007AFF, 0xFFFFFFFF, 0xFFF2F2F7, 0xFF626268, 0xFFE5E5EA)
        3 -> th(true, 0xFF000000, 0xFFE5E5EA, 0xFF0A84FF, 0xFFFFFFFF, 0xFF1C1C1E, 0xFF8E8E93, 0xFF1C1C1E)
        4 -> th(true, 0xFF2E3440, 0xFFD8DEE9, 0xFF88C0D0, 0xFF2E3440, 0xFF3B4252, 0xFFA3ADC2, 0xFF3B4252)
        5 -> th(true, 0xFF282A36, 0xFFF8F8F2, 0xFFBD93F9, 0xFF282A36, 0xFF44475A, 0xFF9AA5CE, 0xFF44475A)
        6 -> th(true, 0xFF191724, 0xFFE0DEF4, 0xFFEBBCBA, 0xFF191724, 0xFF26233A, 0xFF908CAA, 0xFF26233A)
        else -> th(true, 0xFF1C1C1E, 0xFFF5F5F7, 0xFF0A84FF, 0xFFFFFFFF, 0xFF2C2C2E, 0xFF98989D, 0xFF38383A)
    }
    MaterialTheme(colorScheme = s, content = c)
}
