@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.shoalapps.cuttlecinema.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import io.github.shoalapps.cuttlecinema.data.Settings

// Fallback palette: Cuttle Cinema's colour, generated with Material's colour utilities.
// Used on Android 11 and below, or with dynamic colour turned off.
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

/**
 * Black backgrounds for OLED screens. Cards, chips and menus are neutral greys so they still stand
 * out; buttons, toggles and other accents keep their Material You colours.
 */
internal fun ColorScheme.pitchBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color.Black,
    surfaceContainer = Color.Black,
    surfaceContainerHigh = Color(0xFF161616),
    surfaceContainerHighest = Color(0xFF242424),
    surfaceBright = Color(0xFF2E2E2E),
    surfaceVariant = Color(0xFF242424),
)

@Composable
fun CinemaTheme(settings: Settings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val base = when {
        settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    val scheme = if (dark && settings.pitchBlack) base.pitchBlack() else base

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
