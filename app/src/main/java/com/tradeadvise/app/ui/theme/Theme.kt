package com.tradeadvise.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Brand & surfaces (dark-first fintech palette)
val Ink = Color(0xFF0B0F14)
val Surface1 = Color(0xFF121821)
val Surface2 = Color(0xFF1A2230)
val Outline = Color(0xFF2A3445)
val TextPrimary = Color(0xFFE7ECF3)
val TextSecondary = Color(0xFF9AA4B2)
val Brand = Color(0xFF2BD9A8)

// Semantic label colours
val ShariahGreen = Color(0xFF2ECC8F)
val NonShariahRed = Color(0xFFFF6B6B)
val UnverifiedGrey = Color(0xFF9AA4B2)
val DividendGold = Color(0xFFF2C14E)
val AgmBlue = Color(0xFF7AA2FF)
val WarningAmber = Color(0xFFFFB547)
val ProfitGreen = Color(0xFF3DDC97)
val LossRed = Color(0xFFFF5C7A)

private val DarkColors = darkColorScheme(
    primary = Brand,
    onPrimary = Ink,
    primaryContainer = Color(0xFF0F3D33),
    onPrimaryContainer = Brand,
    secondary = AgmBlue,
    onSecondary = Ink,
    tertiary = DividendGold,
    background = Ink,
    onBackground = TextPrimary,
    surface = Surface1,
    onSurface = TextPrimary,
    surfaceVariant = Surface2,
    onSurfaceVariant = TextSecondary,
    surfaceContainer = Surface1,
    surfaceContainerHigh = Surface2,
    outline = Outline,
    outlineVariant = Outline,
    error = LossRed,
    onError = Ink,
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF00876A),
    secondary = Color(0xFF3F63D6),
    tertiary = Color(0xFFB58700),
    error = Color(0xFFC62842),
)

private val AppTypography = Typography().let { base ->
    base.copy(
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = base.labelSmall.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
    )
}

/** Tabular numbers for prices and sizes so columns don't jitter as values change. */
val NumericStyle = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium)

/** Dark mode first: the app defaults to dark regardless of system setting. */
@Composable
fun TradeAdviseTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        content = content,
    )
}
