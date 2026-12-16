package com.atlas.fm
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

val THEMES = listOf("System", "Atlas Light", "Graphite", "Midnight", "Nord", "Dracula", "Rosé Pine", "Glass", "Atlas Ember", "Custom")

class Pal(val dark: Boolean, val bg: Long, val fg: Long, val pri: Long, val onPri: Long, val muted: Long, val mutedFg: Long, val line: Long, val glass: Boolean = false)

fun hx(s: String): Long {
    val h = s.trim().removePrefix("#"); if (h.length != 6 && h.length != 8) return -1
    val rgb = h.substring(0, 6).toLongOrNull(16) ?: return -1
    val a = if (h.length == 8) h.substring(6, 8).toLongOrNull(16) ?: return -1 else 255L
    return (a shl 24) or rgb
}
fun hs(c: Long) = "#%06X%02X".format(c and 0xFFFFFF, (c shr 24) and 0xFF)

val PALS = mapOf(
    1 to Pal(false, 0xFFFFFFFF, 0xFF1D1D1F, 0xFF007AFF, 0xFFFFFFFF, 0xFFF2F2F7, 0xFF626268, 0xFFE5E5EA),
    2 to Pal(true, 0xFF1C1C1E, 0xFFF5F5F7, 0xFF0A84FF, 0xFFFFFFFF, 0xFF2C2C2E, 0xFF98989D, 0xFF38383A),
    3 to Pal(true, 0xFF000000, 0xFFE5E5EA, 0xFF0A84FF, 0xFFFFFFFF, 0xFF1C1C1E, 0xFF8E8E93, 0xFF1C1C1E),
    4 to Pal(true, 0xFF2E3440, 0xFFD8DEE9, 0xFF88C0D0, 0xFF2E3440, 0xFF3B4252, 0xFFA3ADC2, 0xFF3B4252),
    5 to Pal(true, 0xFF282A36, 0xFFF8F8F2, 0xFFBD93F9, 0xFF282A36, 0xFF44475A, 0xFF9AA5CE, 0xFF44475A),
    6 to Pal(true, 0xFF191724, 0xFFE0DEF4, 0xFFEBBCBA, 0xFF191724, 0xFF26233A, 0xFF908CAA, 0xFF26233A),
    7 to Pal(true, hx("#1c1c1e59"), 0xFFF5F5F7, 0xFF0A84FF, 0xFFFFFFFF, hx("#2c2c2ecc"), 0xFFC7C7CC, hx("#00000080"), true),
    8 to Pal(true, 0xFF0B0B0C, 0xFFEDEDED, 0xFFE5481E, 0xFFFFFFFF, 0xFF161617, 0xFF8F8F94, 0xFF222224)
)
val DEF_CUSTOM = Pal(true, 0xFF101114, 0xFFF5F5F7, 0xFF4CAF50, 0xFFFFFFFF, 0xFF1C1D22, 0xFF9A9AA0, 0xFF2A2B30)

fun palJson(p: Pal) = JSONObject().put("dark", p.dark).put("glass", p.glass).put("bg", hs(p.bg)).put("fg", hs(p.fg)).put("pri", hs(p.pri)).put("onPri", hs(p.onPri)).put("muted", hs(p.muted)).put("mutedFg", hs(p.mutedFg)).put("line", hs(p.line)).toString()
fun palOf(j: String): Pal = runCatching {
    val o = JSONObject(j); fun c(k: String, d: Long) = hx(o.optString(k)).let { if (it < 0) d else it }
    Pal(o.optBoolean("dark", true), c("bg", DEF_CUSTOM.bg), c("fg", DEF_CUSTOM.fg), c("pri", DEF_CUSTOM.pri), c("onPri", DEF_CUSTOM.onPri), c("muted", DEF_CUSTOM.muted), c("mutedFg", DEF_CUSTOM.mutedFg), c("line", DEF_CUSTOM.line), o.optBoolean("glass", false))
}.getOrDefault(DEF_CUSTOM)

private fun th(p: Pal): ColorScheme {
    val b = Color(p.bg); val f = Color(p.fg); val pr = Color(p.pri); val m = Color(p.muted)
    return (if (p.dark) darkColorScheme() else lightColorScheme()).copy(
        primary = pr, onPrimary = Color(p.onPri), primaryContainer = pr.copy(alpha = .24f), onPrimaryContainer = f,
        secondaryContainer = m, onSecondaryContainer = f, background = b, onBackground = f, surface = b, onSurface = f,
        surfaceVariant = m, onSurfaceVariant = Color(p.mutedFg), outline = Color(p.line), outlineVariant = Color(p.line),
        surfaceContainerLowest = b, surfaceContainerLow = b, surfaceContainer = m, surfaceContainerHigh = m, surfaceContainerHighest = m,
        surfaceTint = Color.Transparent
    )
}

@Composable fun AtlasTheme(mode: Int, custom: Pal, c: @Composable () -> Unit) {
    val sys = isSystemInDarkTheme()
    val p = if (mode == 9) custom else PALS[if (mode == 0) (if (sys) 2 else 1) else mode] ?: PALS.getValue(2)
    val m = Modifier.fillMaxSize().let { if (p.glass) it.background(Brush.linearGradient(listOf(Color(0xFF16213E), Color(0xFF3A1C71), Color(0xFF0F3460)))) else it }
    Box(m) { MaterialTheme(colorScheme = th(p), typography = AtlasType, shapes = AtlasShapes, content = c) }
}

private val SF = FontFamily.SansSerif
val AtlasType = Typography(
    headlineSmall = TextStyle(fontFamily = SF, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, letterSpacing = (-0.4).sp),
    titleMedium = TextStyle(fontFamily = SF, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, letterSpacing = (-0.2).sp),
    bodyLarge = TextStyle(fontFamily = SF, fontSize = 15.sp, letterSpacing = (-0.1).sp),
    bodyMedium = TextStyle(fontFamily = SF, fontSize = 14.sp, letterSpacing = (-0.1).sp),
    labelLarge = TextStyle(fontFamily = SF, fontWeight = FontWeight.Medium, fontSize = 13.sp),
    labelMedium = TextStyle(fontFamily = SF, fontWeight = FontWeight.Medium, fontSize = 12.sp),
    labelSmall = TextStyle(fontFamily = SF, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.2.sp)
)
val AtlasShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(28.dp)
)
