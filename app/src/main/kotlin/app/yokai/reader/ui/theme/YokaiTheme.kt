package app.yokai.reader.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yokai.reader.R

// Semantic Palette — Obsidian Torii & Lantern Gold
val InkVoid = Color(0xFF121116)
val InkSurface = Color(0xFF1B1922)
val InkElevated = Color(0xFF24212D)
val InkHighest = Color(0xFF2E2A39)
val HairlineOutline = Color(0xFF3A3547)

val VermilionPrimary = Color(0xFFE04F3E)
val VermilionContainer = Color(0xFF471C19)
val LanternGold = Color(0xFFF2B84B)
val LanternContainer = Color(0xFF3D2E14)
val AstralCyan = Color(0xFF5CC8FF)
val AstralContainer = Color(0xFF123244)
val JadeSuccess = Color(0xFF4CD69B)
val PaperWhite = Color(0xFFF5F2ED)
val MutedAsh = Color(0xFFA9A2B8)

private val YokaiDarkColorScheme = darkColorScheme(
    primary = VermilionPrimary,
    onPrimary = Color.White,
    primaryContainer = VermilionContainer,
    onPrimaryContainer = Color(0xFFFFD8D3),
    secondary = LanternGold,
    onSecondary = Color(0xFF271B02),
    secondaryContainer = LanternContainer,
    onSecondaryContainer = Color(0xFFFFE5B0),
    tertiary = AstralCyan,
    onTertiary = Color(0xFF002535),
    tertiaryContainer = AstralContainer,
    onTertiaryContainer = Color(0xFFC7EDFF),
    background = InkVoid,
    onBackground = PaperWhite,
    surface = InkSurface,
    onSurface = PaperWhite,
    surfaceVariant = InkElevated,
    onSurfaceVariant = MutedAsh,
    surfaceContainerLowest = InkVoid,
    surfaceContainerLow = InkSurface,
    surfaceContainer = InkElevated,
    surfaceContainerHigh = InkHighest,
    surfaceContainerHighest = Color(0xFF383345),
    outline = HairlineOutline,
    outlineVariant = Color(0xFF2B2635),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF330000)
)

val DisplayFontFamily = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Normal),
    Font(R.font.space_grotesk, FontWeight.Medium),
    Font(R.font.space_grotesk, FontWeight.SemiBold),
    Font(R.font.space_grotesk, FontWeight.Bold)
)

val BodyFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold)
)

val EditorialFontFamily = FontFamily(
    Font(R.font.noto_serif, FontWeight.Normal),
    Font(R.font.noto_serif, FontWeight.Medium)
)

val YokaiTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = DisplayFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = DisplayFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = DisplayFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleLarge = TextStyle(
        fontFamily = DisplayFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    titleSmall = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.3.sp
    ),
    labelSmall = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 12.sp,
        letterSpacing = 0.4.sp
    )
)

val YokaiShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun YokaiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = YokaiDarkColorScheme,
        typography = YokaiTypography,
        shapes = YokaiShapes,
        content = content
    )
}
