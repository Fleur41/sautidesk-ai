package com.sautidesk.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The colours of images/SautiDesk_AI_Android_UI_Reference.pdf. The web dashboard shares them. */
object SautiColors {
    val Midnight = Color(0xFF07111F)
    val Card = Color(0xFF111F30)
    val CardRaised = Color(0xFF19273D)
    val Teal = Color(0xFF35D6C3)
    val TealDeep = Color(0xFF123B42)
    val Lime = Color(0xFFB4F060)
    val Text = Color(0xFFF5F8FC)
    val Muted = Color(0xFF9AA9BD)
    val Danger = Color(0xFFFF8095)
    val DangerDeep = Color(0xFF3A2433)
    val Amber = Color(0xFFFFB45C)
    val Blue = Color(0xFF8AA6FF)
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
    outline = Color(0xFF5B6B82),
    error = SautiColors.Danger,
    onError = SautiColors.Midnight,
)

private val typography = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold),
)

private val shapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
)

@Composable
fun SautiDeskTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes) {
        Surface(Modifier.fillMaxSize(), color = SautiColors.Midnight, content = content)
    }
}
