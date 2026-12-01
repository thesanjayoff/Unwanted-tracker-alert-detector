package org.nizhal.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val NizhalBlue = Color(0xFF4D7CFE)
private val NizhalDark = Color(0xFF1A2238)

private val LightColors = lightColorScheme(primary = NizhalBlue, secondary = NizhalDark)
private val DarkColors = darkColorScheme(primary = NizhalBlue, secondary = Color(0xFFB7C3FF))

/**
 * Accessibility note (product rule: large text / high-contrast support):
 * this theme intentionally does not override user font-scale settings
 * (Compose's default `sp` units already follow system font scale), and
 * a high-contrast variant is applied by the settings screen swapping in
 * a higher-contrast color scheme -- see SettingsScreen.
 */
@Composable
fun NizhalTheme(darkTheme: Boolean = isSystemInDarkTheme(), highContrast: Boolean = false, content: @Composable () -> Unit) {
    val colors = when {
        highContrast && darkTheme -> darkColorScheme(primary = Color(0xFF8FB2FF), onBackground = Color.White, background = Color.Black)
        highContrast -> lightColorScheme(primary = Color(0xFF0033CC), onBackground = Color.Black, background = Color.White)
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, content = content)
}
