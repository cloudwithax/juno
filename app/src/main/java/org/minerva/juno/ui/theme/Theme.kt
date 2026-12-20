package org.minerva.juno.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.minerva.juno.R

/**
 * Juno's design language: a warm, cozy personal game library.
 *
 * Roasted espresso canvas, warm clay surfaces, soft linen ink, sunlit apricot
 * accent, and calm sage for verified/saved states. Rounded corners and gentle
 * spacing keep the interface inviting and uncluttered on a handheld.
 */
val Bg = Color(0xFF151210) // warm espresso canvas
val SurfaceBar = Color(0xFF1B1714) // warm bar / chrome surface
val Panel = Color(0xFF211C18) // cozy elevated card surface
val PanelHi = Color(0xFF2C2520) // hover / pill / nested surface
val Hair = Color(0x1AF5E6D3) // subtle warm sand hairline
val HairStrong = Color(0x33F5E6D3) // stronger warm border
val Ink = Color(0xFFF6EFE6) // warm linen primary text
val Muted = Color(0xFFB3A699) // warm taupe secondary text
val Faint = Color(0xFF7D7166) // soft ash decorative / icon tint
val Accent = Color(0xFFF0A259) // warm apricot / honey-gold accent
val OnAccent = Color(0xFF241508) // deep espresso on accent
val Sage = Color(0xFF7CC68D) // calm sage — verified / saved
val Amber = Color(0xFFEBC06D) // warm honey — paused / waiting
val Err = Color(0xFFE87A6A) // soft terracotta coral — errors

/** Plus Jakarta Sans — warm, friendly humanist sans for UI and titles. */
val Archivo = FontFamily(
    Font(R.font.pjs_reg, FontWeight.Normal),
    Font(R.font.pjs_med, FontWeight.Medium),
    Font(R.font.pjs_semi, FontWeight.SemiBold),
    Font(R.font.pjs_bold, FontWeight.Bold),
    Font(R.font.pjs_xbold, FontWeight.ExtraBold),
)

/** JetBrains Mono — reserved for technical data: paths, sizes, hashes, rates. */
val JMono = FontFamily(
    Font(R.font.jb_reg, FontWeight.Normal),
    Font(R.font.jb_med, FontWeight.Medium),
    Font(R.font.jb_bold, FontWeight.Bold),
)

val Display = TextStyle(
    fontFamily = Archivo,
    fontWeight = FontWeight.ExtraBold,
    fontSize = 30.sp,
    lineHeight = 34.sp,
    letterSpacing = (-0.4).sp,
)
val Title = TextStyle(
    fontFamily = Archivo,
    fontWeight = FontWeight.Bold,
    fontSize = 18.sp,
    lineHeight = 23.sp,
)
val CardTitle = TextStyle(
    fontFamily = Archivo,
    fontWeight = FontWeight.SemiBold,
    fontSize = 13.5.sp,
    lineHeight = 18.sp,
)
val Body = TextStyle(
    fontFamily = Archivo,
    fontWeight = FontWeight.Normal,
    fontSize = 13.5.sp,
    lineHeight = 20.sp,
)
val Label = TextStyle(
    fontFamily = Archivo,
    fontWeight = FontWeight.SemiBold,
    fontSize = 12.sp,
    lineHeight = 16.sp,
)
val Mono = TextStyle(
    fontFamily = JMono,
    fontSize = 12.sp,
    lineHeight = 17.sp,
)
val MonoSmall = TextStyle(
    fontFamily = JMono,
    fontSize = 11.sp,
    lineHeight = 15.sp,
)
val Tag = TextStyle(
    fontFamily = Archivo,
    fontWeight = FontWeight.SemiBold,
    fontSize = 11.sp,
    letterSpacing = 0.4.sp,
)
val Wordmark = TextStyle(
    fontFamily = Archivo,
    fontWeight = FontWeight.ExtraBold,
    fontSize = 19.sp,
    letterSpacing = 0.5.sp,
)

private val scheme = darkColorScheme(
    primary = Accent,
    onPrimary = OnAccent,
    background = Bg,
    onBackground = Ink,
    surface = Panel,
    onSurface = Ink,
    surfaceVariant = PanelHi,
    onSurfaceVariant = Muted,
    outline = HairStrong,
    outlineVariant = Hair,
    error = Err,
    secondary = Sage,
    onSecondary = OnAccent,
    tertiary = Amber,
    scrim = Bg,
)

private val materialType = Typography(
    displaySmall = Display.copy(fontSize = 26.sp),
    headlineMedium = Title.copy(fontSize = 20.sp),
    headlineSmall = Title.copy(fontSize = 17.sp),
    titleLarge = Title.copy(fontSize = 16.sp),
    titleMedium = CardTitle,
    bodyLarge = Body,
    bodyMedium = Body.copy(fontSize = 13.sp, lineHeight = 18.sp),
    bodySmall = MonoSmall,
    labelLarge = Label,
    labelMedium = Tag,
    labelSmall = Tag,
)

@Composable
fun JunoTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = materialType, content = content)
}

// ——— Console identity colors ————————————————————————————————————————————
// Soft, warm-harmonized hues per console so shelves feel like curated game cases.

private fun fnv(seed: String): Int {
    var h = 2166136261.toInt()
    for (c in seed) { h = h xor c.code; h *= 16777619 }
    return h and 0x7fffffff
}

private fun hsl(hue: Float, sat: Float, light: Float): Color {
    val c = (1f - kotlin.math.abs(2f * light - 1f)) * sat
    val hp = ((hue % 360f) + 360f) % 360f
    val x = c * (1f - kotlin.math.abs((hp / 60f) % 2f - 1f))
    val m = light - c / 2f
    val (r, g, b) = when {
        hp < 60f -> Triple(c, x, 0f)
        hp < 120f -> Triple(x, c, 0f)
        hp < 180f -> Triple(0f, c, x)
        hp < 240f -> Triple(0f, x, c)
        hp < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        ((r + m).coerceIn(0f, 1f)),
        ((g + m).coerceIn(0f, 1f)),
        ((b + m).coerceIn(0f, 1f)),
    )
}

/** Warm pastel tone for console tags and accents. */
fun consoleColor(name: String?): Color {
    if (name.isNullOrBlank()) return Accent
    return hsl(fnv(name.lowercase()).mod(360).toFloat(), 0.46f, 0.70f)
}

/** Cozy tinted surface for generated game cover art. */
fun consolePanel(name: String?): Color {
    if (name.isNullOrBlank()) return Panel
    return hsl(fnv(name.lowercase()).mod(360).toFloat(), 0.24f, 0.16f)
}
