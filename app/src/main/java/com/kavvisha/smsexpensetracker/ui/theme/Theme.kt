package com.kavvisha.smsexpensetracker.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

/** Neutral surfaces from the supplied UI redesign. */
@Immutable
data class Palette(
    val bg: Color,
    val card: Color,
    val text: Color,
    val muted: Color,
    val border: Color,
    val accent: Color,
    val accentText: Color,
    val positive: Color,
    val warning: Color,
    val warningBg: Color,
    val danger: Color,
    val dangerBg: Color,
    val success: Color,
    val successBg: Color,
    val chip: Color,
    val overlay: Color,
    val hlAmount: Color,
    val hlMerchant: Color,
    val hlBalance: Color,
    val hlAccount: Color,
    val hlMatch: Color,
)

val LightPalette = Palette(
    bg = Color(0xFFF4F4F2),
    card = Color(0xFFFFFFFF),
    text = Color(0xFF141414),
    muted = Color(0xFF5F5F5B),
    border = Color(0xFFE6E6E3),
    accent = Color(0xFF1F63D6),
    accentText = Color(0xFFFFFFFF),
    positive = Color(0xFF1A7F37),
    warning = Color(0xFF9A4D00),
    warningBg = Color(0xFFFFF1DE),
    danger = Color(0xFFB42318),
    dangerBg = Color(0xFFFDECEA),
    success = Color(0xFF1A7F37),
    successBg = Color(0xFFE3F5E8),
    chip = Color(0xFFECECEA),
    overlay = Color(0x730A0E14),
    hlAmount = Color(0xFFFFE08A),
    hlMerchant = Color(0xFFC2E4FF),
    hlBalance = Color(0xFFCDEFD3),
    hlAccount = Color(0xFFE7D9FF),
    hlMatch = Color(0xFFFFD3C2),
)

val DarkPalette = Palette(
    bg = Color(0xFF0B0B0C),
    card = Color(0xFF161618),
    text = Color(0xFFF1F1EF),
    muted = Color(0xFFA3A39F),
    border = Color(0xFF242427),
    accent = Color(0xFF5B95FF),
    accentText = Color(0xFF0B0B0C),
    positive = Color(0xFF46C266),
    warning = Color(0xFFF2A65A),
    warningBg = Color(0xFF3A2A14),
    danger = Color(0xFFFF7A70),
    dangerBg = Color(0xFF3B1714),
    success = Color(0xFF46C266),
    successBg = Color(0xFF15301D),
    chip = Color(0xFF232326),
    overlay = Color(0x99000000),
    hlAmount = Color(0xFF6B5410),
    hlMerchant = Color(0xFF14405F),
    hlBalance = Color(0xFF1D4A27),
    hlAccount = Color(0xFF3D2B5E),
    hlMatch = Color(0xFF5C2A1A),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

object Space {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
}

object Radius {
    val sm = 12.dp
    val md = 16.dp
    val lg = 20.dp
}

/** Digits of equal width, so amounts line up. */
val Tabular = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val p = if (dark) DarkPalette else LightPalette
    val scheme = if (dark) {
        darkColorScheme(
            primary = p.accent, onPrimary = p.accentText, background = p.bg, onBackground = p.text,
            surface = p.card, onSurface = p.text, surfaceVariant = p.chip, onSurfaceVariant = p.muted,
            surfaceContainerLow = p.card, surfaceContainer = p.card, surfaceContainerHigh = p.card,
            outline = p.border, outlineVariant = p.border, error = p.danger, errorContainer = p.dangerBg,
        )
    } else {
        lightColorScheme(
            primary = p.accent, onPrimary = p.accentText, background = p.bg, onBackground = p.text,
            surface = p.card, onSurface = p.text, surfaceVariant = p.chip, onSurfaceVariant = p.muted,
            surfaceContainerLow = p.card, surfaceContainer = p.card, surfaceContainerHigh = p.card,
            outline = p.border, outlineVariant = p.border, error = p.danger, errorContainer = p.dangerBg,
        )
    }
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

