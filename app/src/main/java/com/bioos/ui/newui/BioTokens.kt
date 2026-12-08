package com.bioos.ui.newui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.R

/** Paleta nowego interfejsu. Bursztyn oznacza wartość niepewną, koral błąd lub akcję destrukcyjną. */
object BioTokens {
    val Background = Color(0xFF0D1117)
    val Surface = Color(0xFF161B22)
    val SurfaceRaised = Color(0xFF1F2630)
    val Outline = Color(0xFF2B3440)
    val Text = Color(0xFFE6EAF0)
    val TextSecondary = Color(0xFFA3AEBB)
    val Accent = Color(0xFF3FD2A9)
    val OnAccent = Color(0xFF06241C)
    val AccentContainer = Color(0xFF10241F)
    val AccentOutline = Color(0xFF1F5A4A)
    val Warn = Color(0xFFF5B94B)
    val WarnContainer = Color(0xFF2A2210)
    val WarnOutline = Color(0xFF5A4417)
    val Danger = Color(0xFFFF8A80)
    val DangerContainer = Color(0xFF3B1210)
    val DangerOutline = Color(0xFF5A2A28)
    /** Wyłącznie białko, strefa 2 cardio oraz źródło Open Food Facts. */
    val DataBlue = Color(0xFF7AB2FF)

    /** Skala tekstów pomocniczych (jedna dla całego nowego interfejsu): Caption — ciasne podpisy w komponentach (pierścień, skala suwaka), Helper — teksty pomocnicze i notatki, Small — drugorzędna treść (daty, komunikaty, podpowiedzi). */
    val Caption = 11.sp
    val Helper = 12.sp
    val Small = 13.sp

    /** Minimalny cel dotykowy (dp). */
    val MinTouch = 48.dp
    val ActionHeight = 56.dp
    val PrimaryActionHeight = 64.dp
    val NavigationBarHeight = 84.dp

    val colorScheme: ColorScheme = darkColorScheme(
        primary = Accent, onPrimary = OnAccent, primaryContainer = AccentContainer, onPrimaryContainer = Text,
        secondary = Accent, onSecondary = OnAccent, tertiary = Warn, onTertiary = Color(0xFF2A1D00), tertiaryContainer = WarnContainer, onTertiaryContainer = Warn,
        background = Background, onBackground = Text, surface = Surface, onSurface = Text, surfaceVariant = Surface, onSurfaceVariant = TextSecondary,
        surfaceContainer = Surface, surfaceContainerHigh = SurfaceRaised,
        outline = Outline, outlineVariant = Outline, error = Danger, onError = Color(0xFF3B0A06), errorContainer = DangerContainer, onErrorContainer = Danger
    )

    val shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp))
}

/** Inter (SIL OFL 1.1), podzbiór z polskimi znakami, zmienna oś wagi 400–700 (`tools/build_inter_subset.py`). */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
object BioFonts {
    private fun f(weight: FontWeight) = Font(R.font.inter_var, weight, FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
    val Inter = FontFamily(f(FontWeight.Normal), f(FontWeight.Medium), f(FontWeight.SemiBold), f(FontWeight.Bold))
}

object BioTypography {
    private fun s(size: Int, weight: FontWeight, lh: Int) = TextStyle(
        fontFamily = BioFonts.Inter,
        fontFeatureSettings = "tnum",
        fontSize = size.sp,
        fontWeight = weight,
        lineHeight = lh.sp
    )
    private val screenTitle = s(30, FontWeight.Bold, 36).copy(letterSpacing = (-0.5).sp)
    val typography = Typography(
        displayLarge = s(40, FontWeight.Bold, 48), displayMedium = s(36, FontWeight.Bold, 44),
        displaySmall = screenTitle, headlineLarge = screenTitle, headlineMedium = s(26, FontWeight.Bold, 32), headlineSmall = s(24, FontWeight.Bold, 30),
        titleLarge = s(22, FontWeight.Bold, 28), titleMedium = s(17, FontWeight.Bold, 24), titleSmall = s(15, FontWeight.SemiBold, 22),
        bodyLarge = s(16, FontWeight.Normal, 24), bodyMedium = s(15, FontWeight.Normal, 22), bodySmall = s(13, FontWeight.Normal, 18),
        labelLarge = s(14, FontWeight.SemiBold, 20), labelMedium = s(13, FontWeight.SemiBold, 18), labelSmall = s(12, FontWeight.SemiBold, 16)
    )
}
