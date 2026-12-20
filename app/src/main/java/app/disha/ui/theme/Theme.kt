package app.disha.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val Accent = Color(0xFF3D5AFE)
val AccentNight = Color(0xFF8296FF)

private val Light = lightColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3E8FF),
    onPrimaryContainer = Color(0xFF0B1B6B),
    background = Color(0xFFF2F0EB),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF16191F),
    surfaceVariant = Color(0xFFF1EFEA),
    onSurfaceVariant = Color(0xFF5C6169),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    outline = Color(0xFFD9D5CD),
    outlineVariant = Color(0xFFE8E4DD),
)

private val Dark = darkColorScheme(
    primary = AccentNight,
    onPrimary = Color(0xFF0A1238),
    primaryContainer = Color(0xFF26315F),
    onPrimaryContainer = Color(0xFFDDE2FF),
    background = Color(0xFF12151C),
    surface = Color(0xFF1B1F28),
    onSurface = Color(0xFFE9ECF2),
    surfaceVariant = Color(0xFF242936),
    onSurfaceVariant = Color(0xFF9AA1AE),
    surfaceContainerHigh = Color(0xFF222733),
    outline = Color(0xFF353B49),
    outlineVariant = Color(0xFF2A2F3B),
)

@Composable
fun DishaTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(26.dp),
        ),
        content = content,
    )
}
