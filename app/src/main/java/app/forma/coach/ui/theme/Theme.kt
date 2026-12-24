@file:OptIn(ExperimentalTextApi::class)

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
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.forma.coach.R
import app.forma.coach.data.MealType

// Forma is about plates: the ones you eat from and the ones you lift. The palette is food (egg
// yolk, beetroot, tomato), and every piece of text is beet rather than black. Yolk means "now": the
// day at the top of Today, the tab you are on, the rest that is running.
private val Yolk = Color(0xFFFFC629)
private val Beet = Color(0xFF3F0D26)
private val Tomato = Color(0xFFD5361F)
private val Magenta = Color(0xFF9C1B5E)
private val Pink = Color(0xFFFF8FB0)

private val LightColors = lightColorScheme(
    primary = Beet,
    onPrimary = Color.White,
    primaryContainer = Yolk,
    onPrimaryContainer = Beet,
    secondary = Magenta,
    onSecondary = Color.White,
    secondaryContainer = Yolk,
    onSecondaryContainer = Beet,
    tertiary = Tomato,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE0E8),
    onTertiaryContainer = Beet,
    error = Color(0xFFB3231A),
    onError = Color.White,
    errorContainer = Color(0xFFB3231A),
    onErrorContainer = Color.White,
    background = Color.White,
    onBackground = Beet,
    surface = Color.White,
    onSurface = Beet,
    surfaceVariant = Color(0xFFF5F0F3),
    onSurfaceVariant = Color(0xFF76485E),
    outline = Color(0xFFAB8799),
    outlineVariant = Color(0xFFE6DAE0),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFF5F0F3),
    surfaceContainerHigh = Color(0xFFF5F0F3),
    surfaceContainerHighest = Color(0xFFE9DFE5),
)

private val DarkColors = darkColorScheme(
    primary = Yolk,
    onPrimary = Beet,
    primaryContainer = Yolk,
    onPrimaryContainer = Beet,
    secondary = Pink,
    onSecondary = Beet,
    secondaryContainer = Yolk,
    onSecondaryContainer = Beet,
    tertiary = Color(0xFFFF7A63),
    onTertiary = Beet,
    tertiaryContainer = Color(0xFF5B2140),
    onTertiaryContainer = Color(0xFFFFE6EE),
    error = Color(0xFFFF9C8C),
    onError = Color(0xFF4A0A04),
    errorContainer = Color(0xFFB3231A),
    onErrorContainer = Color.White,
    background = Color(0xFF210A16),
    onBackground = Color(0xFFFBEAF1),
    surface = Color(0xFF210A16),
    onSurface = Color(0xFFFBEAF1),
    surfaceVariant = Color(0xFF351A28),
    onSurfaceVariant = Color(0xFFD8B0C2),
    outline = Color(0xFF93697C),
    outlineVariant = Color(0xFF4A2B3A),
    surfaceContainerLowest = Color(0xFF180610),
    surfaceContainerLow = Color(0xFF210A16),
    surfaceContainer = Color(0xFF351A28),
    surfaceContainerHigh = Color(0xFF351A28),
    surfaceContainerHighest = Color(0xFF503041),
)

/** A plate's colour with the ink that can be read on it. */
@Immutable
data class PlateColor(val fill: Color, val ink: Color)

/** The colours Material has no role for. */
@Immutable
data class FormaColors(
    /** The yolk field behind the day, a rest and the first run. */
    val field: Color,
    val onField: Color,
    val onFieldMuted: Color,
    /** The unfilled part of a bar drawn on the field. */
    val fieldTrack: Color,
    val breakfast: Color,
    val lunch: Color,
    val dinner: Color,
    val snack: Color,
    /** A plate for work done without a weight. Never yolk on a yolk field: it has to show on both. */
    val bodyweight: PlateColor,
    /** From the lightest weight class to the heaviest. */
    val weights: List<PlateColor>,
) {
    fun meal(type: MealType): Color = when (type) {
        MealType.BREAKFAST -> breakfast
        MealType.LUNCH -> lunch
        MealType.DINNER -> dinner
        MealType.SNACK -> snack
    }

    /**
     * Every weight has a colour, light ones pale and heavy ones dark, the way gym plates are
     * coded. It is the same wherever that weight appears, so moving up changes the colour too.
     */
    fun weight(kg: Double): PlateColor = weights[weightClass(kg)]
}

/** Lower edges, in kilograms, of the second weight class and up. Finer where home dumbbells are. */
private val classEdges = doubleArrayOf(3.0, 5.0, 7.0, 9.0, 11.0, 14.0, 18.0, 24.0)

internal fun weightClass(kg: Double): Int = classEdges.count { kg >= it - 0.05 }

private val LightForma = FormaColors(
    field = Yolk,
    onField = Beet,
    onFieldMuted = Color(0xFF6B3424),
    fieldTrack = Beet.copy(alpha = 0.16f),
    breakfast = Color.White,
    lunch = Tomato,
    dinner = Magenta,
    snack = Pink,
    bodyweight = PlateColor(Beet, Yolk),
    weights = listOf(
        PlateColor(Color(0xFFFFC9D8), Beet),
        PlateColor(Pink, Beet),
        PlateColor(Color(0xFF6CC0F5), Beet),
        PlateColor(Color(0xFFFF8F2E), Beet),
        PlateColor(Tomato, Color.White),
        PlateColor(Color(0xFF2456D6), Color.White),
        PlateColor(Magenta, Color.White),
        PlateColor(Color(0xFF651039), Color.White),
        PlateColor(Color(0xFF3A3A44), Color.White),
    ),
)

private val DarkForma = LightForma.copy(
    field = Color(0xFF54142F),
    onField = Color.White,
    onFieldMuted = Color(0xFFF3C9D8),
    fieldTrack = Color.White.copy(alpha = 0.18f),
    lunch = Color(0xFFFF6B52),
    dinner = Yolk,
    bodyweight = PlateColor(Yolk, Beet),
    // The darkest plates are lifted so they stay visible on a dark background.
    weights = LightForma.weights.toMutableList().apply {
        this[5] = PlateColor(Color(0xFF3D69EE), Color.White)
        this[6] = PlateColor(Color(0xFFC6387F), Color.White)
        this[7] = PlateColor(Color(0xFF96305F), Color.White)
        this[8] = PlateColor(Color(0xFFB9B3BC), Beet)
    },
)

val LocalFormaColors = staticCompositionLocalOf { LightForma }

private fun anybody(weight: Int, width: Float) = Font(
    R.font.anybody,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width)),
)

private fun golos(weight: Int) = Font(
    R.font.golos_text,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Headlines: squared and heavy, like lettering cast into a plate. */
private val Display = FontFamily(anybody(800, 100f))

/** The same face set wider, for numbers that have to be read from across the room. */
private val Cast = FontFamily(anybody(800, 122f))

private val Reading = FontFamily(golos(400), golos(500), golos(600), golos(700))

private fun display(size: Int, line: Int) =
    TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = size.sp, lineHeight = line.sp, letterSpacing = (-0.01).em)

private fun reading(size: TextUnit, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Reading, fontWeight = weight, fontSize = size, lineHeight = line.sp, letterSpacing = 0.em)

private val FormaTypography = Typography(
    displayLarge = display(52, 54),
    displayMedium = display(44, 46),
    displaySmall = display(38, 41),
    headlineLarge = display(34, 37),
    headlineMedium = display(28, 32),
    headlineSmall = display(23, 27),
    titleLarge = display(20, 25),
    titleMedium = reading(17.sp, 23, FontWeight.SemiBold),
    titleSmall = reading(15.sp, 20, FontWeight.SemiBold),
    bodyLarge = reading(16.sp, 24),
    bodyMedium = reading(15.sp, 22),
    bodySmall = reading(13.sp, 19),
    labelLarge = reading(15.sp, 20, FontWeight.SemiBold),
    labelMedium = reading(13.sp, 18, FontWeight.Medium),
    labelSmall = reading(12.sp, 16, FontWeight.Medium),
)

/** Big tabular numerals for timers, reps and weights. */
val NumberStyle = TextStyle(
    fontFamily = Cast,
    fontWeight = FontWeight.ExtraBold,
    fontFeatureSettings = "tnum",
    letterSpacing = (-0.02).em,
)

// Small, firm corners, like the edge of a rubber plate. Only things you can press or fill in have
// a shape at all; content sits straight on the page.
private val FormaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp),
)

@Composable
fun FormaTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalFormaColors provides if (darkTheme) DarkForma else LightForma) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = FormaTypography,
            shapes = FormaShapes,
            content = content,
        )
    }
}
