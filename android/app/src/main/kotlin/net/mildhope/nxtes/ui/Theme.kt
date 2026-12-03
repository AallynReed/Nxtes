package net.mildhope.nxtes.ui

import android.app.Activity
import android.content.SharedPreferences
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import net.mildhope.nxtes.R
import net.mildhope.nxtes.nxtes

/** Colors outside the Material scheme, per docs/ui.md. */
@Immutable
data class NxtesColors(
    val pageBackground: Color,
    val divider: Color,
    val accent: Color,
)

enum class ThemeMode(val label: Int) { SYSTEM(R.string.theme_system), LIGHT(R.string.theme_light), DARK(R.string.theme_dark) }

/** The app's accent color, in light and in dark mode. */
enum class Accent(val light: Color, val dark: Color, val label: Int) {
    CLASSIC(Color(0xFF4793EF), Color(0xFFF2B84B), R.string.accent_classic),
    BLUE(Color(0xFF4793EF), Color(0xFF7DB4F5), R.string.accent_blue),
    LILAC(Color(0xFF8E6BD8), Color(0xFFB79CF2), R.string.accent_lilac),
    PINK(Color(0xFFD9578F), Color(0xFFF48FB8), R.string.accent_pink),
    RED(Color(0xFFD9534F), Color(0xFFEF7A75), R.string.accent_red),
    ORANGE(Color(0xFFE07B2E), Color(0xFFF2A65A), R.string.accent_orange),
    GREEN(Color(0xFF3E9D6E), Color(0xFF6FCF97), R.string.accent_green),
    TEAL(Color(0xFF2A9FA8), Color(0xFF5BC8CF), R.string.accent_teal),
}

/** Light, dark or the system's, and the accent color, remembered across restarts. */
@Stable
class ThemePrefs(private val prefs: SharedPreferences) {
    var mode by mutableStateOf(runCatching { ThemeMode.valueOf(prefs.getString(KEY_MODE, null)!!) }.getOrDefault(ThemeMode.SYSTEM))
        private set
    var accent by mutableStateOf(runCatching { Accent.valueOf(prefs.getString(KEY_ACCENT, null)!!) }.getOrDefault(Accent.CLASSIC))
        private set

    fun updateMode(value: ThemeMode) {
        mode = value
        prefs.edit { putString(KEY_MODE, value.name) }
    }

    fun updateAccent(value: Accent) {
        accent = value
        prefs.edit { putString(KEY_ACCENT, value.name) }
    }

    private companion object {
        const val KEY_MODE = "mode"
        const val KEY_ACCENT = "accent"
    }
}

val LocalNxtesColors = staticCompositionLocalOf { lightNxtes(Accent.CLASSIC.light) }

private fun lightNxtes(accent: Color) = NxtesColors(pageBackground = Color(0xFFF3F3F3), divider = Color(0xFFDDDDDD), accent = accent)
private fun darkNxtes(accent: Color) = NxtesColors(pageBackground = Color(0xFF000000), divider = Color(0xFF333333), accent = accent)

private fun lightScheme(accent: Color) = lightColorScheme(
    primary = accent,
    onPrimary = Color.White,
    primaryContainer = lerp(Color.White, accent, 0.14f),
    onPrimaryContainer = lerp(accent, Color.Black, 0.55f),
    secondaryContainer = lerp(Color.White, accent, 0.14f),
    onSecondaryContainer = lerp(accent, Color.Black, 0.55f),
    background = Color.White,
    surface = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerLow = Color(0xFFFAFAFA),
    surfaceContainerHigh = Color(0xFFF3F3F3),
    onSurface = Color(0xFF222222),
    onSurfaceVariant = Color(0xFF666666),
    outline = Color(0xFFBBBBBB),
    outlineVariant = Color(0xFFDDDDDD),
)

private fun darkScheme(accent: Color) = darkColorScheme(
    primary = accent,
    onPrimary = Color.Black,
    primaryContainer = lerp(Color.Black, accent, 0.22f),
    onPrimaryContainer = lerp(accent, Color.White, 0.6f),
    secondaryContainer = Color(0xFF2A2A2A),
    onSecondaryContainer = accent,
    background = Color(0xFF111111),
    surface = Color(0xFF111111),
    surfaceContainer = Color(0xFF181818),
    surfaceContainerLow = Color(0xFF141414),
    surfaceContainerHigh = Color(0xFF000000),
    onSurface = Color(0xFFEEEEEE),
    onSurfaceVariant = Color(0xFFAAAAAA),
    outline = Color(0xFF555555),
    outlineVariant = Color(0xFF333333),
)

@Composable
fun NxtesTheme(content: @Composable () -> Unit) {
    val theme = LocalContext.current.nxtes.theme
    val dark = when (theme.mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val accent = if (dark) theme.accent.dark else theme.accent.light
    val scheme = if (dark) darkScheme(accent) else lightScheme(accent)
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            (view.context as? Activity)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
    }
    CompositionLocalProvider(LocalNxtesColors provides if (dark) darkNxtes(accent) else lightNxtes(accent)) {
        MaterialTheme(colorScheme = scheme) {
            CompositionLocalProvider(LocalContentColor provides scheme.onSurface, content = content)
        }
    }
}
