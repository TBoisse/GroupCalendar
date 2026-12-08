package fr.creafriendly.groupcalendar.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Same palette as the web app (backend/app/static/input.css). */
object Palette {
    val Primary = Color(0xFFEBCB94)
    val PrimaryDark = Color(0xFFE0B871)
    val Accent = Color(0xFF94B4EB)
    val Contrast = Color(0xFF4A0000)
    val Stone50 = Color(0xFFFAFAF9)
    val Stone100 = Color(0xFFF5F5F4)
    val Stone200 = Color(0xFFE7E5E4)
    val Stone300 = Color(0xFFD6D3D1)
    val Stone400 = Color(0xFFA8A29E)
    val Stone500 = Color(0xFF78716C)
    val Red = Color(0xFFB91C1C)
    val RedLight = Color(0xFFFEF2F2)
}

private val colors = lightColorScheme(
    primary = Palette.Primary,
    onPrimary = Palette.Contrast,
    primaryContainer = Palette.Primary,
    onPrimaryContainer = Palette.Contrast,
    secondary = Palette.Accent,
    onSecondary = Palette.Contrast,
    secondaryContainer = Palette.Primary,
    onSecondaryContainer = Palette.Contrast,
    tertiary = Palette.Accent,
    onTertiary = Palette.Contrast,
    background = Palette.Stone50,
    onBackground = Palette.Contrast,
    surface = Color.White,
    onSurface = Palette.Contrast,
    surfaceVariant = Palette.Stone100,
    onSurfaceVariant = Palette.Stone500,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Palette.Stone100,
    outline = Palette.Stone300,
    outlineVariant = Palette.Stone200,
    error = Palette.Red,
)

@Composable
fun GroupCalendarTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = colors,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(4.dp),
            small = RoundedCornerShape(6.dp),
            medium = RoundedCornerShape(8.dp),
            large = RoundedCornerShape(12.dp),
            extraLarge = RoundedCornerShape(12.dp),
        ),
        content = content,
    )
}

fun parseColor(hex: String): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Palette.Accent)

/** Dark red or white text, whichever reads better on the given background (same rule as the web app). */
fun textColorOn(hex: String): Color {
    val n = runCatching { hex.removePrefix("#").toInt(16) }.getOrDefault(0x94B4EB)
    val luminance = 0.299 * (n shr 16) + 0.587 * ((n shr 8) and 255) + 0.114 * (n and 255)
    return if (luminance > 150) Palette.Contrast else Color.White
}
