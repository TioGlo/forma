package app.forma.coach.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// Evergreen and warm paper, with apricot for energy. Chosen to feel like a calm training
// journal rather than a neon fitness tracker.
private val LightColors = lightColorScheme(
    primary = Color(0xFF1E6B52),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC5EBD9),
    onPrimaryContainer = Color(0xFF05261B),
    secondary = Color(0xFFA9541A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDCC6),
    onSecondaryContainer = Color(0xFF381700),
    tertiary = Color(0xFF53599F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE0E0FF),
    onTertiaryContainer = Color(0xFF171A5C),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFFAF7F0),
    onBackground = Color(0xFF1C1B18),
    surface = Color(0xFFFAF7F0),
    onSurface = Color(0xFF1C1B18),
    surfaceVariant = Color(0xFFE8E3D7),
    onSurfaceVariant = Color(0xFF4B483F),
    outline = Color(0xFF7C786D),
    outlineVariant = Color(0xFFD2CDC0),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F1E8),
    surfaceContainer = Color(0xFFEFEBE1),
    surfaceContainerHigh = Color(0xFFE9E5DB),
    surfaceContainerHighest = Color(0xFFE3DFD5),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8FD6B7),
    onPrimary = Color(0xFF003828),
    primaryContainer = Color(0xFF0D513E),
    onPrimaryContainer = Color(0xFFC5EBD9),
    secondary = Color(0xFFFFB787),
    onSecondary = Color(0xFF552100),
    secondaryContainer = Color(0xFF783200),
    onSecondaryContainer = Color(0xFFFFDCC6),
    tertiary = Color(0xFFBFC2FF),
    onTertiary = Color(0xFF242A6E),
    tertiaryContainer = Color(0xFF3B4186),
    onTertiaryContainer = Color(0xFFE0E0FF),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    background = Color(0xFF141311),
    onBackground = Color(0xFFE7E2D8),
    surface = Color(0xFF141311),
    onSurface = Color(0xFFE7E2D8),
    surfaceVariant = Color(0xFF4B483F),
    onSurfaceVariant = Color(0xFFCDC8BB),
    outline = Color(0xFF969286),
    outlineVariant = Color(0xFF4B483F),
    surfaceContainerLowest = Color(0xFF0F0E0C),
    surfaceContainerLow = Color(0xFF1C1B18),
    surfaceContainer = Color(0xFF21201C),
    surfaceContainerHigh = Color(0xFF2B2A26),
    surfaceContainerHighest = Color(0xFF363531),
)

/** Colours that carry meaning in charts, kept consistent across every screen. */
@Immutable
data class DataColors(
    val calories: Color,
    val protein: Color,
    val carbs: Color,
    val fat: Color,
    val good: Color,
    val caution: Color,
)

private val LightData = DataColors(
    calories = Color(0xFF1E6B52),
    protein = Color(0xFFC2452D),
    carbs = Color(0xFFB7830F),
    fat = Color(0xFF3F6FB5),
    good = Color(0xFF2E7D4F),
    caution = Color(0xFFB3541E),
)

private val DarkData = DataColors(
    calories = Color(0xFF8FD6B7),
    protein = Color(0xFFFF9E8A),
    carbs = Color(0xFFEBC25B),
    fat = Color(0xFF9CBDF2),
    good = Color(0xFF8FD6B7),
    caution = Color(0xFFFFB787),
)

val LocalDataColors = staticCompositionLocalOf { LightData }

private val Display = FontFamily.Serif
private val Body = FontFamily.SansSerif

private val FormaTypography = Typography().run {
    copy(
        displaySmall = displaySmall.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em),
        headlineLarge = headlineLarge.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em),
        headlineMedium = headlineMedium.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold),
        headlineSmall = headlineSmall.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontFamily = Body, fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.copy(fontFamily = Body, fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(fontFamily = Body, lineHeight = 24.sp),
        bodyMedium = bodyMedium.copy(fontFamily = Body, lineHeight = 21.sp),
        labelLarge = labelLarge.copy(fontFamily = Body, fontWeight = FontWeight.SemiBold),
        labelMedium = labelMedium.copy(fontFamily = Body, fontWeight = FontWeight.Medium),
        labelSmall = labelSmall.copy(fontFamily = Body, fontWeight = FontWeight.Medium, letterSpacing = 0.06.em),
    )
}

/** Big tabular numerals for timers and totals. */
val NumberStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum",
    letterSpacing = (-0.02).em,
)

private val FormaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun FormaTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDataColors provides if (darkTheme) DarkData else LightData) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = FormaTypography,
            shapes = FormaShapes,
            content = content,
        )
    }
}
