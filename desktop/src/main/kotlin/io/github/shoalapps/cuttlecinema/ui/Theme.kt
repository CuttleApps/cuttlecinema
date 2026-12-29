package io.github.shoalapps.cuttlecinema.ui

import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.shoalapps.cuttlecinema.data.Settings

// CuttleCinema's violet, the same as on the phone.
private val Light = lightColorScheme(
    primary = Color(0xFF65558F), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE9DDFF), onPrimaryContainer = Color(0xFF4D3D75),
    secondary = Color(0xFF625B71), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE8DEF8), onSecondaryContainer = Color(0xFF4A4458),
    tertiary = Color(0xFF7E5260), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFD9E3), onTertiaryContainer = Color(0xFF633B48),
    background = Color(0xFFFDF7FF), onBackground = Color(0xFF1D1B20),
    surface = Color(0xFFFDF7FF), onSurface = Color(0xFF1D1B20),
    onSurfaceVariant = Color(0xFF49454E), surfaceContainerLow = Color(0xFFF8F2FA),
    surfaceContainer = Color(0xFFF2ECF4), surfaceContainerHigh = Color(0xFFECE6EE),
    surfaceContainerHighest = Color(0xFFE6E0E9), outline = Color(0xFF7A757F),
    outlineVariant = Color(0xFFCAC4CF), inversePrimary = Color(0xFFCFBDFE),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFCFBDFE), onPrimary = Color(0xFF36275D),
    primaryContainer = Color(0xFF4D3D75), onPrimaryContainer = Color(0xFFE9DDFF),
    secondary = Color(0xFFCCC2DB), onSecondary = Color(0xFF332D41),
    secondaryContainer = Color(0xFF4A4458), onSecondaryContainer = Color(0xFFE8DEF8),
    tertiary = Color(0xFFEFB8C8), onTertiary = Color(0xFF4A2532),
    tertiaryContainer = Color(0xFF633B48), onTertiaryContainer = Color(0xFFFFD9E3),
    background = Color(0xFF141218), onBackground = Color(0xFFE6E0E9),
    surface = Color(0xFF141218), onSurface = Color(0xFFE6E0E9),
    onSurfaceVariant = Color(0xFFCAC4CF), surfaceContainerLow = Color(0xFF1D1B20),
    surfaceContainer = Color(0xFF211F24), surfaceContainerHigh = Color(0xFF2B292F),
    surfaceContainerHighest = Color(0xFF36343A), outline = Color(0xFF948F99),
    outlineVariant = Color(0xFF49454E), inversePrimary = Color(0xFF65558F),
)

private fun ColorScheme.pitchBlack() = copy(
    background = Color.Black, surface = Color.Black, surfaceDim = Color.Black, surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color.Black, surfaceContainer = Color.Black, surfaceContainerHigh = Color(0xFF161616),
    surfaceContainerHighest = Color(0xFF242424), surfaceBright = Color(0xFF2E2E2E), surfaceVariant = Color(0xFF242424),
)

@Composable
fun CinemaTheme(settings: Settings, systemDark: Boolean, content: @Composable () -> Unit) {
    val dark = when (settings.theme) { 1 -> false; 2 -> true; else -> systemDark }
    val scheme = if (!dark) Light else if (settings.pitchBlack) Dark.pitchBlack() else Dark
    MaterialTheme(scheme) {
        val bar = ScrollbarStyle(48.dp, 8.dp, RoundedCornerShape(4.dp), 200, scheme.onSurface.copy(alpha = 0.16f), scheme.onSurface.copy(alpha = 0.45f))
        CompositionLocalProvider(LocalScrollbarStyle provides bar) { Surface(color = scheme.surface, contentColor = scheme.onSurface, content = content) }
    }
}
