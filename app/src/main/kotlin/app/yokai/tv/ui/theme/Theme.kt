package app.yokai.tv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val DeepTeal = Color(0xFF0D1719)
val SurfaceTeal = Color(0xFF152326)
val CardTeal = Color(0xFF1B2C30)
val MintAccent = Color(0xFF4FD1C5)
val MintDark = Color(0xFF00796B)
val TextPrimary = Color(0xFFF2F7F7)
val TextSecondary = Color(0xFFA9BDBE)

private val YokaiDarkScheme = darkColorScheme(
    primary = MintAccent,
    onPrimary = Color(0xFF06201E),
    primaryContainer = MintDark,
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF80CBC4),
    onSecondary = Color(0xFF06201E),
    background = DeepTeal,
    onBackground = TextPrimary,
    surface = SurfaceTeal,
    onSurface = TextPrimary,
    surfaceVariant = CardTeal,
    onSurfaceVariant = TextSecondary,
    error = Color(0xFFFF8A80),
)

@Composable
fun YokaiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = YokaiDarkScheme,
        content = content,
    )
}
