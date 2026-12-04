package com.argos.netlite.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object ArgosColors {
    val BgCanvas = Color(0xFF060912)
    val BgSurface = Color(0xFF0B1120)
    val BgCard = Color(0xFF0F172A)
    val BgCardHover = Color(0xFF16213A)
    val BgElevated = Color(0xFF131C31)
    val BgInput = Color(0xFF070C18)
    val BorderSubtle = Color(0xFF1E293B)
    val BorderDefault = Color(0xFF334155)
    val BorderAccent = Color(0xFF38BDF8)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)

    val AccentCyan = Color(0xFF38BDF8)
    val AccentBlue = Color(0xFF3B82F6)
    val AccentIndigo = Color(0xFF6366F1)
    val AccentEmerald = Color(0xFF10B981)
    val AccentAmber = Color(0xFFF59E0B)
    val AccentRose = Color(0xFFF43F5E)
    val AccentPurple = Color(0xFFA855F7)

    val IgPurple = Color(0xFF833AB4)
    val IgPink = Color(0xFFE1306C)
    val IgOrange = Color(0xFFF77737)
}

object ArgosBrushes {
    val BrandAccent = Brush.horizontalGradient(
        colors = listOf(ArgosColors.AccentBlue, ArgosColors.AccentIndigo, ArgosColors.AccentCyan)
    )
    val InstagramAccent = Brush.horizontalGradient(
        colors = listOf(ArgosColors.IgPurple, ArgosColors.IgPink, ArgosColors.IgOrange)
    )
    val CardHeaderSubtle = Brush.verticalGradient(
        colors = listOf(Color(0xFF131C31), ArgosColors.BgCard)
    )
}

private val ArgosDarkScheme = darkColorScheme(
    primary = ArgosColors.AccentCyan,
    onPrimary = Color(0xFF04101B),
    primaryContainer = Color(0xFF0E2A47),
    onPrimaryContainer = ArgosColors.AccentCyan,
    secondary = ArgosColors.AccentIndigo,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF1E1B4B),
    onSecondaryContainer = Color(0xFFC7D2FE),
    tertiary = ArgosColors.AccentEmerald,
    onTertiary = Color(0xFF021A12),
    background = ArgosColors.BgCanvas,
    onBackground = ArgosColors.TextPrimary,
    surface = ArgosColors.BgSurface,
    onSurface = ArgosColors.TextPrimary,
    surfaceVariant = ArgosColors.BgCard,
    onSurfaceVariant = ArgosColors.TextSecondary,
    outline = ArgosColors.BorderSubtle,
    outlineVariant = ArgosColors.BorderDefault,
    error = ArgosColors.AccentRose,
    onError = Color.White
)

private val ArgosTypography = Typography(
    titleLarge = TextStyle(
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
        color = ArgosColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = ArgosColors.TextPrimary
    ),
    titleSmall = TextStyle(
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.2.sp,
        color = ArgosColors.TextSecondary
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        color = ArgosColors.TextPrimary
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        color = ArgosColors.TextSecondary
    ),
    labelMedium = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp
    )
)

val MonoFont = FontFamily.Monospace

@Composable
fun ArgosNetLiteTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ArgosDarkScheme,
        typography = ArgosTypography,
        content = content
    )
}
