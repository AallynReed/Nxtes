package net.mildhope.nxtes.ui

import android.app.Activity
import android.content.SharedPreferences
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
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

/** The surfaces and accent of one theme in light or dark mode. */
@Immutable
class Tones(
    val accent: Long,
    val surface: Long,
    val low: Long,
    val high: Long,
    val page: Long,
    val divider: Long,
    val text: Long,
    val textVariant: Long,
    val outline: Long,
)

/**
 * A look for the whole app. [colors] are offered as an extra palette in every color chooser and
 * [covers] as extra notebook covers; neither replaces the built-in ones.
 */
enum class AppTheme(val label: Int, val light: Tones, val dark: Tones, val colors: List<Long>, val covers: List<Pair<Long, Long>>) {
    CLASSIC(
        R.string.theme_classic,
        Tones(0xFF4793EF, 0xFFFFFFFF, 0xFFFAFAFA, 0xFFF3F3F3, 0xFFF3F3F3, 0xFFDDDDDD, 0xFF222222, 0xFF666666, 0xFFBBBBBB),
        Tones(0xFFF2B84B, 0xFF111111, 0xFF141414, 0xFF000000, 0xFF000000, 0xFF333333, 0xFFEEEEEE, 0xFFAAAAAA, 0xFF555555),
        emptyList(),
        emptyList(),
    ),
    LATTE(
        R.string.theme_latte,
        Tones(0xFF9C7456, 0xFFFBF7F2, 0xFFF6EFE6, 0xFFEFE5D8, 0xFFEFE6DA, 0xFFE3D6C5, 0xFF3B2E25, 0xFF7A6A5C, 0xFFC9B8A4),
        Tones(0xFFD4B08C, 0xFF1C1713, 0xFF201A15, 0xFF15110E, 0xFF120E0B, 0xFF3A3029, 0xFFF1E8DE, 0xFFB9AA9B, 0xFF5E5046),
        listOf(
            0xFFF3E9DC, 0xFFE6D3B8, 0xFFD9C2A3, 0xFFC19A6B, 0xFFA9744F, 0xFF8B6B4E,
            0xFF9E5B3C, 0xFF6F4E37, 0xFF4B3326, 0xFFC2714F, 0xFF8A8456, 0xFFC9A29A,
        ),
        listOf(
            0xFFF3E9DC to 0xFFF3E9DC, 0xFFE6D3B8 to 0xFFE6D3B8, 0xFFC19A6B to 0xFFC19A6B, 0xFF8B6B4E to 0xFF8B6B4E,
            0xFF6F4E37 to 0xFF6F4E37, 0xFF4B3326 to 0xFF4B3326, 0xFFF3E9DC to 0xFFD9C2A3, 0xFFC19A6B to 0xFF8B6B4E,
            0xFFE8D5C4 to 0xFFC9A29A, 0xFFA9744F to 0xFF4B3326,
        ),
    ),
    BLUSH(
        R.string.theme_blush,
        Tones(0xFFC27C88, 0xFFFDF6F5, 0xFFF9EEEC, 0xFFF4E3E1, 0xFFF3E6E4, 0xFFEAD6D3, 0xFF3D2A2C, 0xFF7E6466, 0xFFD2B8B6),
        Tones(0xFFE8A9B2, 0xFF1D1617, 0xFF21191A, 0xFF161112, 0xFF130E0F, 0xFF3B2D2F, 0xFFF3E6E7, 0xFFBBA5A7, 0xFF614D50),
        listOf(
            0xFFF8E1E0, 0xFFF2C4C4, 0xFFE8A9B2, 0xFFD98E99, 0xFFC27C88, 0xFFA65F6E,
            0xFF8C4A5A, 0xFFF5D5C8, 0xFFE3B5A4, 0xFFC9A29A, 0xFF7D5A63, 0xFFB8A1C9,
        ),
        listOf(
            0xFFF8E1E0 to 0xFFF8E1E0, 0xFFF2C4C4 to 0xFFF2C4C4, 0xFFD98E99 to 0xFFD98E99, 0xFFA65F6E to 0xFFA65F6E,
            0xFF7D5A63 to 0xFF7D5A63, 0xFFF5D5C8 to 0xFFF5D5C8, 0xFFF8E1E0 to 0xFFE8A9B2, 0xFFF5D5C8 to 0xFFC9A29A,
            0xFFE8A9B2 to 0xFFB8A1C9, 0xFFC27C88 to 0xFF8C4A5A,
        ),
    ),
    SAGE(
        R.string.theme_sage,
        Tones(0xFF6F8A63, 0xFFF7F8F3, 0xFFEFF2E9, 0xFFE6EBDE, 0xFFE8ECE1, 0xFFD8DFCD, 0xFF2C3328, 0xFF66705E, 0xFFB7C0AA),
        Tones(0xFFA7C097, 0xFF151A13, 0xFF191E17, 0xFF10140F, 0xFF0D100C, 0xFF2F372B, 0xFFE8EDE3, 0xFFA9B2A1, 0xFF4E5847),
        listOf(
            0xFFE8EDDF, 0xFFCFDCC0, 0xFFB5C7A3, 0xFF9CB28A, 0xFF7F9A6E, 0xFF6F8A63,
            0xFF55704C, 0xFF3E5238, 0xFFD6CDB0, 0xFFB8A98A, 0xFF8A8456, 0xFFA3B8B5,
        ),
        listOf(
            0xFFE8EDDF to 0xFFE8EDDF, 0xFFCFDCC0 to 0xFFCFDCC0, 0xFF9CB28A to 0xFF9CB28A, 0xFF6F8A63 to 0xFF6F8A63,
            0xFF3E5238 to 0xFF3E5238, 0xFFD6CDB0 to 0xFFD6CDB0, 0xFFE8EDDF to 0xFFB5C7A3, 0xFFD6CDB0 to 0xFF9CB28A,
            0xFFA3B8B5 to 0xFF6F8A63, 0xFF7F9A6E to 0xFF3E5238,
        ),
    ),
    LILAC(
        R.string.theme_lilac,
        Tones(0xFF8E78C2, 0xFFF8F6FB, 0xFFF1EDF7, 0xFFE9E3F2, 0xFFEAE5F1, 0xFFDCD4E8, 0xFF2F2A3A, 0xFF6E6680, 0xFFC0B6D2),
        Tones(0xFFBCA9E8, 0xFF17151D, 0xFF1B1822, 0xFF121017, 0xFF0F0D13, 0xFF322D3D, 0xFFEDE9F4, 0xFFAFA7BE, 0xFF544D63),
        listOf(
            0xFFEDE7F6, 0xFFD9CCEE, 0xFFC4B3E3, 0xFFB39DDB, 0xFF9E86CC, 0xFF8E78C2,
            0xFF70589F, 0xFF55437A, 0xFFF3D9E6, 0xFFE0BBD0, 0xFFB8C4E8, 0xFF9AA8D4,
        ),
        listOf(
            0xFFEDE7F6 to 0xFFEDE7F6, 0xFFD9CCEE to 0xFFD9CCEE, 0xFFB39DDB to 0xFFB39DDB, 0xFF8E78C2 to 0xFF8E78C2,
            0xFF55437A to 0xFF55437A, 0xFFF3D9E6 to 0xFFF3D9E6, 0xFFEDE7F6 to 0xFFC4B3E3, 0xFFF3D9E6 to 0xFFB39DDB,
            0xFFB8C4E8 to 0xFF9E86CC, 0xFF8E78C2 to 0xFF55437A,
        ),
    ),
}

/** Light, dark or the system's, and the theme, remembered across restarts. */
@Stable
class ThemePrefs(private val prefs: SharedPreferences) {
    var mode by mutableStateOf(runCatching { ThemeMode.valueOf(prefs.getString(KEY_MODE, null)!!) }.getOrDefault(ThemeMode.SYSTEM))
        private set
    var theme by mutableStateOf(runCatching { AppTheme.valueOf(prefs.getString(KEY_THEME, null)!!) }.getOrDefault(AppTheme.CLASSIC))
        private set

    fun updateMode(value: ThemeMode) {
        mode = value
        prefs.edit { putString(KEY_MODE, value.name) }
    }

    fun updateTheme(value: AppTheme) {
        theme = value
        prefs.edit { putString(KEY_THEME, value.name) }
    }

    private companion object {
        const val KEY_MODE = "mode"
        const val KEY_THEME = "app_theme"
    }
}

val LocalNxtesColors = staticCompositionLocalOf { nxtesColors(AppTheme.CLASSIC.light) }

private fun nxtesColors(t: Tones) = NxtesColors(pageBackground = Color(t.page), divider = Color(t.divider), accent = Color(t.accent))

private fun lightScheme(t: Tones): ColorScheme {
    val accent = Color(t.accent)
    return lightColorScheme(
        primary = accent,
        onPrimary = Color.White,
        primaryContainer = lerp(Color(t.surface), accent, 0.14f),
        onPrimaryContainer = lerp(accent, Color.Black, 0.55f),
        secondaryContainer = lerp(Color(t.surface), accent, 0.14f),
        onSecondaryContainer = lerp(accent, Color.Black, 0.55f),
        background = Color(t.surface),
        surface = Color(t.surface),
        surfaceContainer = Color(t.surface),
        surfaceContainerLow = Color(t.low),
        surfaceContainerHigh = Color(t.high),
        onSurface = Color(t.text),
        onSurfaceVariant = Color(t.textVariant),
        outline = Color(t.outline),
        outlineVariant = Color(t.divider),
    )
}

private fun darkScheme(t: Tones): ColorScheme {
    val accent = Color(t.accent)
    return darkColorScheme(
        primary = accent,
        onPrimary = Color.Black,
        primaryContainer = lerp(Color.Black, accent, 0.22f),
        onPrimaryContainer = lerp(accent, Color.White, 0.6f),
        secondaryContainer = lerp(Color(t.surface), Color.White, 0.08f),
        onSecondaryContainer = accent,
        background = Color(t.surface),
        surface = Color(t.surface),
        surfaceContainer = lerp(Color(t.surface), Color.White, 0.03f),
        surfaceContainerLow = Color(t.low),
        surfaceContainerHigh = Color(t.high),
        onSurface = Color(t.text),
        onSurfaceVariant = Color(t.textVariant),
        outline = Color(t.outline),
        outlineVariant = Color(t.divider),
    )
}

@Composable
fun NxtesTheme(content: @Composable () -> Unit) {
    val theme = LocalContext.current.nxtes.theme
    val dark = when (theme.mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val tones = if (dark) theme.theme.dark else theme.theme.light
    val scheme = if (dark) darkScheme(tones) else lightScheme(tones)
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
    CompositionLocalProvider(LocalNxtesColors provides nxtesColors(tones)) {
        MaterialTheme(colorScheme = scheme) {
            CompositionLocalProvider(LocalContentColor provides scheme.onSurface, content = content)
        }
    }
}
