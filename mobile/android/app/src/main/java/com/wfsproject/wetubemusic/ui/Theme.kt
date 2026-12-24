package com.wfsproject.wetubemusic.ui

import android.provider.Settings.Global
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wfsproject.wetubemusic.core.Settings

val Accents = listOf(0xFFFF0033, 0xFFFF5A5F, 0xFFF0307E, 0xFF9B5CFF, 0xFF3B82F6, 0xFF14B8A6, 0xFF22C55E, 0xFFF59E0B)

/** The app icon's own colors: the wordmark, and nothing that needs the user's accent. */
val BrandBrush = Brush.horizontalGradient(listOf(Color(0xFFFF5A5F), Color(0xFFF0307E), Color(0xFF9B5CFF)))

val LocalReduceMotion = staticCompositionLocalOf { false }

fun contrast(a: Color, b: Color): Float {
    val (x, y) = a.luminance() to b.luminance()
    return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
}

/** [c], moved toward black or white until text in it can be read on [on]. */
fun readable(c: Color, on: Color, ratio: Float = 4.5f): Color {
    val toward = if (on.luminance() < 0.18f) Color.White else Color.Black
    var x = 0f
    while (x < 1f && contrast(lerp(c, toward, x), on) < ratio) x += 0.05f
    return lerp(c, toward, x.coerceAtMost(1f))
}

fun onColor(c: Color) = if (contrast(Color.White, c) >= 3.6f) Color.White else Color(0xFF140A0C)

private fun scheme(s: Settings, dark: Boolean): ColorScheme {
    val accent = Color(s.accent)
    return if (dark) {
        val base = if (s.oled) Color.Black else Color(0xFF0F0F0F)
        val surface = { n: Int -> Color(n, n, n) }
        val text = if (s.highContrast) Color.White else Color(0xFFF1F1F1)
        val primary = readable(accent, Color(0xFF1C1C1C))
        darkColorScheme(
            primary = primary, onPrimary = onColor(primary),
            primaryContainer = lerp(accent, base, 0.72f), onPrimaryContainer = Color(0xFFFFE9EC),
            secondary = Color(0xFFD5D5D5), onSecondary = Color(0xFF1A1A1A),
            secondaryContainer = surface(0x2E), onSecondaryContainer = text,
            tertiary = Color(0xFF9CC2FF), onTertiary = Color(0xFF0A1B33),
            background = base, onBackground = text, surface = base, onSurface = text,
            surfaceVariant = surface(0x26), onSurfaceVariant = if (s.highContrast) Color(0xFFE0E0E0) else Color(0xFFAEAEAE),
            surfaceDim = base, surfaceBright = surface(0x33),
            surfaceContainerLowest = base, surfaceContainerLow = surface(if (s.oled) 0x0E else 0x16), surfaceContainer = surface(if (s.oled) 0x14 else 0x1C),
            surfaceContainerHigh = surface(if (s.oled) 0x1C else 0x24), surfaceContainerHighest = surface(if (s.oled) 0x26 else 0x2E),
            outline = if (s.highContrast) Color(0xFFBDBDBD) else Color(0xFF7A7A7A), outlineVariant = if (s.highContrast) Color(0xFF7A7A7A) else Color(0xFF333333),
            error = Color(0xFFFFB4AB), onError = Color(0xFF690005), surfaceTint = Color.Transparent,
        )
    } else {
        val text = if (s.highContrast) Color.Black else Color(0xFF0F0F0F)
        val primary = readable(accent, Color(0xFFF2F2F2))
        lightColorScheme(
            primary = primary, onPrimary = onColor(primary),
            primaryContainer = lerp(accent, Color.White, 0.84f), onPrimaryContainer = Color(0xFF3A000C),
            secondary = Color(0xFF3F3F3F), onSecondary = Color.White,
            secondaryContainer = Color(0xFFE8E8E8), onSecondaryContainer = text,
            tertiary = Color(0xFF1D5FBF), onTertiary = Color.White,
            background = Color.White, onBackground = text, surface = Color.White, onSurface = text,
            surfaceVariant = Color(0xFFEFEFEF), onSurfaceVariant = if (s.highContrast) Color(0xFF2B2B2B) else Color(0xFF5C5C5C),
            surfaceDim = Color(0xFFE4E4E4), surfaceBright = Color.White,
            surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7F7F7), surfaceContainer = Color(0xFFF2F2F2),
            surfaceContainerHigh = Color(0xFFECECEC), surfaceContainerHighest = Color(0xFFE5E5E5),
            outline = if (s.highContrast) Color(0xFF444444) else Color(0xFF7A7A7A), outlineVariant = if (s.highContrast) Color(0xFF8A8A8A) else Color(0xFFDADADA),
            surfaceTint = Color.Transparent,
        )
    }
}

private val Type = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        headlineSmall = headlineSmall.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
        titleLarge = titleLarge.copy(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold),
        titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 19.sp, letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(fontSize = 13.5.sp, letterSpacing = 0.sp),
    )
}

@Composable
fun isDark(s: Settings) = when (s.theme) {
    "light" -> false
    "system" -> isSystemInDarkTheme()
    else -> true
}

@Composable
fun MusicTheme(s: Settings, dark: Boolean = isDark(s), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val still = remember(s.reduceMotion) { s.reduceMotion || Global.getFloat(context.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    CompositionLocalProvider(LocalReduceMotion provides still) {
        MaterialTheme(
            colorScheme = remember(s.accent, s.oled, s.highContrast, dark) { scheme(s, dark) },
            typography = Type,
            shapes = Shapes(extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(24.dp)),
            content = content,
        )
    }
}
