package com.sautidesk.designsystem

import androidx.annotation.FontRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The dark look of images/SautiDesk_AI_Android_UI_Reference.pdf in the colours of the web dashboard
 * (frontend/src/index.css). Lime is kept for the voice: live calls and an agent that is online.
 */
object SautiColors {
    val Midnight = Color(0xFF051C21)
    val Card = Color(0xFF0C2B32)
    val CardRaised = Color(0xFF163C44)
    val Teal = Color(0xFF4FD8C4)
    val TealDeep = Color(0xFF0B4A49)
    val Lime = Color(0xFFC4F042)
    val Text = Color(0xFFF3F6F4)
    val Muted = Color(0xFF9FB6B8)
    val Danger = Color(0xFFFF8F92)
    val DangerDeep = Color(0xFF46252B)
    val Amber = Color(0xFFFFB45C)
    val Blue = Color(0xFF9CC2FF)
}

private val scheme = darkColorScheme(
    primary = SautiColors.Teal,
    onPrimary = SautiColors.Midnight,
    primaryContainer = SautiColors.TealDeep,
    onPrimaryContainer = SautiColors.Text,
    secondary = SautiColors.Lime,
    onSecondary = SautiColors.Midnight,
    surfaceContainerHighest = SautiColors.Card, // The clock.
    secondaryContainer = SautiColors.TealDeep, // Selected filters.
    onSecondaryContainer = SautiColors.Text,
    background = SautiColors.Midnight,
    onBackground = SautiColors.Text,
    surface = SautiColors.Midnight,
    onSurface = SautiColors.Text,
    surfaceVariant = SautiColors.Card,
    onSurfaceVariant = SautiColors.Muted,
    surfaceContainer = SautiColors.Card,
    surfaceContainerHigh = SautiColors.CardRaised,
    outline = Color(0xFF55757B),
    error = SautiColors.Danger,
    onError = SautiColors.Midnight,
)

@OptIn(ExperimentalTextApi::class)
private fun family(@FontRes file: Int, vararg weights: FontWeight) = FontFamily(
    weights.map { Font(file, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight))) },
)

private val sans = family(R.font.hanken_grotesk, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
private val serif = family(R.font.source_serif, FontWeight.Medium, FontWeight.SemiBold)

/** The serif is for headings and big numbers, as on the web. */
private val typography = Typography().run {
    copy(
        displaySmall = TextStyle(fontFamily = serif, fontSize = 38.sp, lineHeight = 43.sp, fontWeight = FontWeight.Medium),
        headlineLarge = TextStyle(fontFamily = serif, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold),
        headlineSmall = headlineSmall.copy(fontFamily = serif),
        titleLarge = TextStyle(fontFamily = serif, fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontFamily = sans, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.copy(fontFamily = sans),
        bodyLarge = bodyLarge.copy(fontFamily = sans, letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(fontFamily = sans, letterSpacing = 0.sp),
        bodySmall = bodySmall.copy(fontFamily = sans, letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(fontFamily = sans, fontWeight = FontWeight.SemiBold),
        labelMedium = TextStyle(fontFamily = sans, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
        labelSmall = labelSmall.copy(fontFamily = sans),
    )
}

private val shapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun SautiDeskTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes) {
        Surface(Modifier.fillMaxSize(), color = SautiColors.Midnight, content = content)
    }
}
