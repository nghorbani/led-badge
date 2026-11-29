package io.github.nghorbani.ledbadge.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.nghorbani.ledbadge.R

/** The three looks rendered for the pick (DESIGN.md); the app ships [PICKED]. */
enum class Look { WALLPAPER, WARM, PLAYFUL }

val PICKED = Look.WARM

/** Light or dark follows the system; the LED panel stays dark in both (LedPreview). */
@Composable
fun BadgeStudioTheme(look: Look = PICKED, dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = colors(look, dark),
        typography = typography(look),
        shapes = shapes(look),
        content = content,
    )
}

@Composable
private fun colors(look: Look, dark: Boolean): ColorScheme = when (look) {
    Look.WALLPAPER -> when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(LocalContext.current) else dynamicLightColorScheme(LocalContext.current)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    Look.WARM -> if (dark) WarmDark else WarmLight
    Look.PLAYFUL -> if (dark) PlayfulDark else PlayfulLight
}

private fun variable(id: Int, weight: Int) =
    Font(id, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

private val Nunito = FontFamily(
    variable(R.font.nunito, 400),
    variable(R.font.nunito, 600),
    variable(R.font.nunito, 700),
    variable(R.font.nunito, 800),
)

private val Fredoka = FontFamily(
    variable(R.font.fredoka, 400),
    variable(R.font.fredoka, 500),
    variable(R.font.fredoka, 600),
    variable(R.font.fredoka, 700),
)

private fun typography(look: Look): Typography = when (look) {
    Look.WALLPAPER -> Typography()
    Look.WARM -> Typography().with(display = Nunito, body = Nunito, displayWeight = FontWeight(800))
    Look.PLAYFUL -> Typography().with(display = Fredoka, body = Nunito, displayWeight = FontWeight(600))
}

/** Display, headline and title in [display] at [displayWeight]; body and label in [body]. */
private fun Typography.with(display: FontFamily, body: FontFamily, displayWeight: FontWeight) = Typography(
    displayLarge = displayLarge.copy(fontFamily = display, fontWeight = displayWeight),
    displayMedium = displayMedium.copy(fontFamily = display, fontWeight = displayWeight),
    displaySmall = displaySmall.copy(fontFamily = display, fontWeight = displayWeight),
    headlineLarge = headlineLarge.copy(fontFamily = display, fontWeight = displayWeight),
    headlineMedium = headlineMedium.copy(fontFamily = display, fontWeight = displayWeight),
    headlineSmall = headlineSmall.copy(fontFamily = display, fontWeight = displayWeight),
    titleLarge = titleLarge.copy(fontFamily = display, fontWeight = displayWeight),
    titleMedium = titleMedium.copy(fontFamily = display, fontWeight = FontWeight(700)),
    titleSmall = titleSmall.copy(fontFamily = display, fontWeight = FontWeight(700)),
    bodyLarge = bodyLarge.copy(fontFamily = body),
    bodyMedium = bodyMedium.copy(fontFamily = body),
    bodySmall = bodySmall.copy(fontFamily = body),
    labelLarge = labelLarge.copy(fontFamily = body, fontWeight = FontWeight(700)),
    labelMedium = labelMedium.copy(fontFamily = body, fontWeight = FontWeight(600)),
    labelSmall = labelSmall.copy(fontFamily = body, fontWeight = FontWeight(600)),
)

private fun shapes(look: Look): Shapes = when (look) {
    Look.WALLPAPER -> Shapes()
    Look.WARM -> Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(28.dp),
        extraLarge = RoundedCornerShape(32.dp),
    )
    Look.PLAYFUL -> Shapes(
        extraSmall = RoundedCornerShape(12.dp),
        small = RoundedCornerShape(16.dp),
        medium = RoundedCornerShape(24.dp),
        large = RoundedCornerShape(32.dp),
        extraLarge = RoundedCornerShape(40.dp),
    )
}

// Warm: tangerine on cream by day, on warm charcoal at night; amber and teal as accents.
private val WarmLight = lightColorScheme(
    primary = Color(0xFFD9542B), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBCC), onPrimaryContainer = Color(0xFF3A0B00),
    secondary = Color(0xFF9A6514), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE2B8), onSecondaryContainer = Color(0xFF2C1A00),
    tertiary = Color(0xFF2E7D6B), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFC6EDE2), onTertiaryContainer = Color(0xFF00201A),
    background = Color(0xFFFFF7F0), onBackground = Color(0xFF2A1F19),
    surface = Color(0xFFFFF7F0), onSurface = Color(0xFF2A1F19),
    surfaceVariant = Color(0xFFF5E3D6), onSurfaceVariant = Color(0xFF6A5548),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFFF0E5),
    surfaceContainer = Color(0xFFFCEADC), surfaceContainerHigh = Color(0xFFF7E3D3),
    surfaceContainerHighest = Color(0xFFF1DCCB),
    outline = Color(0xFFA18B7D), outlineVariant = Color(0xFFDCC8BA),
    error = Color(0xFFBA1A1A), onError = Color.White,
)

private val WarmDark = darkColorScheme(
    primary = Color(0xFFFF9A70), onPrimary = Color(0xFF4A1500),
    primaryContainer = Color(0xFF7A2E10), onPrimaryContainer = Color(0xFFFFDBCC),
    secondary = Color(0xFFF0BC6A), onSecondary = Color(0xFF3F2800),
    secondaryContainer = Color(0xFF5C3F0E), onSecondaryContainer = Color(0xFFFFE2B8),
    tertiary = Color(0xFF8ED6C2), onTertiary = Color(0xFF00382E),
    tertiaryContainer = Color(0xFF0F4F42), onTertiaryContainer = Color(0xFFC6EDE2),
    background = Color(0xFF1B1512), onBackground = Color(0xFFF2E6DD),
    surface = Color(0xFF1B1512), onSurface = Color(0xFFF2E6DD),
    surfaceVariant = Color(0xFF4F4037), onSurfaceVariant = Color(0xFFD8C3B5),
    surfaceContainerLowest = Color(0xFF140F0C), surfaceContainerLow = Color(0xFF231C18),
    surfaceContainer = Color(0xFF28201B), surfaceContainerHigh = Color(0xFF332A24),
    surfaceContainerHighest = Color(0xFF3E342D),
    outline = Color(0xFFA08D80), outlineVariant = Color(0xFF4F4037),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
)

// Playful: violet with pink and sunflower accents, rounder corners, Fredoka headings.
private val PlayfulLight = lightColorScheme(
    primary = Color(0xFF6A3DE8), onPrimary = Color.White,
    primaryContainer = Color(0xFFE6DEFF), onPrimaryContainer = Color(0xFF20005F),
    secondary = Color(0xFFC2185B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFD9E4), onSecondaryContainer = Color(0xFF3E001D),
    tertiary = Color(0xFF7A5900), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE27A), onTertiaryContainer = Color(0xFF261900),
    background = Color(0xFFFBF8FF), onBackground = Color(0xFF1C1A24),
    surface = Color(0xFFFBF8FF), onSurface = Color(0xFF1C1A24),
    surfaceVariant = Color(0xFFE7E0F5), onSurfaceVariant = Color(0xFF5B5470),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF5F0FF),
    surfaceContainer = Color(0xFFEFE8FD), surfaceContainerHigh = Color(0xFFE9E1FA),
    surfaceContainerHighest = Color(0xFFE3DAF6),
    outline = Color(0xFF8C84A3), outlineVariant = Color(0xFFCBC3DD),
    error = Color(0xFFBA1A1A), onError = Color.White,
)

private val PlayfulDark = darkColorScheme(
    primary = Color(0xFFCBBEFF), onPrimary = Color(0xFF33138E),
    primaryContainer = Color(0xFF4C27C2), onPrimaryContainer = Color(0xFFE6DEFF),
    secondary = Color(0xFFFFB0CB), onSecondary = Color(0xFF5E1133),
    secondaryContainer = Color(0xFF8C1D4D), onSecondaryContainer = Color(0xFFFFD9E4),
    tertiary = Color(0xFFF4C430), onTertiary = Color(0xFF3F2E00),
    tertiaryContainer = Color(0xFF5A4500), onTertiaryContainer = Color(0xFFFFE27A),
    background = Color(0xFF14121B), onBackground = Color(0xFFE8E3F2),
    surface = Color(0xFF14121B), onSurface = Color(0xFFE8E3F2),
    surfaceVariant = Color(0xFF48435A), onSurfaceVariant = Color(0xFFCAC3DC),
    surfaceContainerLowest = Color(0xFF0F0D15), surfaceContainerLow = Color(0xFF1C1925),
    surfaceContainer = Color(0xFF211E2B), surfaceContainerHigh = Color(0xFF2B2836),
    surfaceContainerHighest = Color(0xFF363241),
    outline = Color(0xFF948DA8), outlineVariant = Color(0xFF48435A),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
)
