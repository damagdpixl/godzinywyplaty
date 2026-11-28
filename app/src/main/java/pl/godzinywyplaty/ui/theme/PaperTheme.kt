package pl.godzinywyplaty.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Exact paper/sticker tokens from docs/design.md. */
object Paper {
    /** Page background. */
    val Cream = Color(0xFFF6F1E7)

    /** Cards, buttons, inputs. */
    val Paper = Color(0xFFFFFAF0)

    /** Chips, pills, trays, disabled fill. */
    val Sand = Color(0xFFE8DFCC)

    /** Borders, text, hard shadows. */
    val Ink = Color(0xFF22252A)

    /** Secondary text. */
    val Muted = Color(0xFF565A50)

    /** Tertiary text, 14 sp and up only. */
    val Dim = Color(0xFF6B6F63)

    /** Secondary accent. */
    val Sage = Color(0xFF6B7F5E)

    /** Selected chip/tab fill. */
    val SageDark = Color(0xFF4F6044)

    /** Light terracotta accent. */
    val Terra = Color(0xFFC4643F)

    /** Primary fill and links. */
    val TerraInk = Color(0xFFA9502C)

    /** Destructive fill. */
    val Danger = Color(0xFFA33A24)

    /** Corner radius of stickers. */
    val radius = 3.dp

    /** Ink border width. */
    val border = 2.dp

    /** Hard card shadow offset. */
    val shadow = 10.dp
}

/** Reduce-motion flag; animations snap when true. */
val LocalReduceMotion = staticCompositionLocalOf { false }

private fun display(size: TextUnit, line: TextUnit) = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.Black,
    fontSize = size,
    lineHeight = line,
    letterSpacing = (-0.5).sp,
)

private fun sans(size: TextUnit, line: TextUnit, weight: FontWeight = FontWeight.Normal, tracking: TextUnit = TextUnit.Unspecified) =
    TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = weight,
        fontSize = size,
        lineHeight = line,
        letterSpacing = tracking,
    )

private val PaperTypography = Typography(
    displayLarge = display(36.sp, 40.sp),
    displayMedium = display(33.sp, 38.sp),
    displaySmall = display(28.sp, 34.sp),
    headlineLarge = display(22.sp, 28.sp),
    headlineMedium = display(20.sp, 24.sp),
    headlineSmall = display(17.sp, 22.sp),
    titleLarge = display(17.sp, 22.sp),
    titleMedium = sans(15.sp, 20.sp, FontWeight.SemiBold),
    titleSmall = sans(14.sp, 18.sp, FontWeight.Bold),
    bodyLarge = sans(17.sp, 26.sp),
    bodyMedium = sans(15.sp, 22.sp),
    bodySmall = sans(13.sp, 18.sp),
    labelLarge = sans(16.sp, 20.sp, FontWeight.Black),
    labelMedium = sans(13.sp, 18.sp, FontWeight.ExtraBold, 1.3.sp),
    labelSmall = sans(12.5f.sp, 16.sp, FontWeight.Medium, 0.2.sp),
)

private val PaperShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(Paper.radius),
    medium = RoundedCornerShape(Paper.radius),
    large = RoundedCornerShape(6.dp),
    extraLarge = RoundedCornerShape(6.dp),
)

private val PaperColors = lightColorScheme(
    primary = Paper.TerraInk,
    onPrimary = Paper.Paper,
    primaryContainer = Paper.Terra,
    onPrimaryContainer = Paper.Paper,
    inversePrimary = Paper.Terra,
    secondary = Paper.SageDark,
    onSecondary = Paper.Paper,
    secondaryContainer = Paper.Sand,
    onSecondaryContainer = Paper.Ink,
    tertiary = Paper.Sage,
    onTertiary = Paper.Paper,
    tertiaryContainer = Paper.Sand,
    onTertiaryContainer = Paper.Ink,
    background = Paper.Cream,
    onBackground = Paper.Ink,
    surface = Paper.Paper,
    onSurface = Paper.Ink,
    surfaceVariant = Paper.Sand,
    onSurfaceVariant = Paper.Muted,
    surfaceTint = Color.Transparent,
    inverseSurface = Paper.Ink,
    inverseOnSurface = Paper.Paper,
    error = Paper.Danger,
    onError = Paper.Paper,
    errorContainer = Paper.Sand,
    onErrorContainer = Paper.Danger,
    outline = Paper.Ink,
    outlineVariant = Paper.Dim,
    scrim = Paper.Ink.copy(alpha = 0.45f),
)

/** Light paper theme: cream/ink color scheme, black display type, 3 dp shapes. */
@Composable
fun PaperTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PaperColors,
        typography = PaperTypography,
        shapes = PaperShapes,
        content = content,
    )
}

/** Cream canvas with the 22 dp ink dot grid (7.5 % alpha, 1.2 dp dots). */
@Composable
fun PaperBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(Paper.Cream)
                val pitch = 22.dp.toPx()
                val radius = 1.2.dp.toPx()
                val dot = Paper.Ink.copy(alpha = 0.075f)
                var y = pitch / 2f
                while (y < size.height) {
                    var x = pitch / 2f
                    while (x < size.width) {
                        drawCircle(dot, radius, Offset(x, y))
                        x += pitch
                    }
                    y += pitch
                }
            },
        content = content,
    )
}
