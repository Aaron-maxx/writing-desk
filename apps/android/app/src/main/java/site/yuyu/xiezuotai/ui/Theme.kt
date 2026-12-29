package site.yuyu.xiezuotai.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DayColors = lightColorScheme(
    primary = Color(0xFF4A5D73),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E0EC),
    onPrimaryContainer = Color(0xFF1E2B3A),
    secondary = Color(0xFF5E6B7A),
    background = Color(0xFFF6F7F9),
    onBackground = Color(0xFF1F2933),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1F2933),
    surfaceVariant = Color(0xFFE9EDF2),
    onSurfaceVariant = Color(0xFF4B5866),
    outline = Color(0xFFC3CCD6),
)

private val NightColors = darkColorScheme(
    primary = Color(0xFFA9C0D9),
    onPrimary = Color(0xFF1B2A3A),
    primaryContainer = Color(0xFF31465C),
    onPrimaryContainer = Color(0xFFD6E3F1),
    background = Color(0xFF121417),
    onBackground = Color(0xFFE3E7EC),
    surface = Color(0xFF1B1E23),
    onSurface = Color(0xFFE3E7EC),
    surfaceVariant = Color(0xFF2A2F36),
    onSurfaceVariant = Color(0xFFB9C2CD),
    outline = Color(0xFF46515E),
)

private val EyeColors = lightColorScheme(
    primary = Color(0xFF4E6650),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD7E6D5),
    onPrimaryContainer = Color(0xFF203223),
    background = Color(0xFFE8F0E3),
    onBackground = Color(0xFF243024),
    surface = Color(0xFFF3F8EF),
    onSurface = Color(0xFF243024),
    surfaceVariant = Color(0xFFDCE8D8),
    onSurfaceVariant = Color(0xFF4C5D4B),
    outline = Color(0xFFB7C9B3),
)

@Composable
fun WritingTheme(theme: String, content: @Composable () -> Unit) {
    val colors = when (theme) {
        "night" -> NightColors
        "eye" -> EyeColors
        else -> DayColors
    }
    MaterialTheme(colorScheme = colors, content = content)
}
