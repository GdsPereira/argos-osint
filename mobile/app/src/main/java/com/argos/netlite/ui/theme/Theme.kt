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

/** Paleta Sentinel Emerald — Grafite OLED + Esmeralda Sóbria + Prata */
object ArgosColors {
    val BgCanvas = Color(0xFF090B0E)
    val BgSurface = Color(0xFF0D1116)
    val BgCard = Color(0xFF12161B)
    val BgCardHover = Color(0xFF171D25)
    val BgElevated = Color(0xFF1A2028)
    val BgInput = Color(0xFF0A0D11)
    val BorderSubtle = Color(0x14FFFFFF)   // white @ 8%
    val BorderDefault = Color(0x22FFFFFF)  // white @ 13%
    val BorderAccent = Color(0xFF10B981)

    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)

    // Acento primário Sentinel Emerald unificado em todo o app
    val AccentCyan = Color(0xFF10B981)     // Primário Sentinel (Esmeralda)
    val AccentBlue = Color(0xFF059669)     // Esmeralda profundo
    val AccentIndigo = Color(0xFF34D399)   // Menta clara
    val AccentEmerald = Color(0xFF10B981)  // Status OK / Seguro
    val AccentAmber = Color(0xFFF59E0B)    // Alerta moderado
    val AccentRose = Color(0xFFEF4444)     // Risco crítico / Erro
    val AccentPurple = Color(0xFF94A3B8)   // Prata tática para IA/Secundário

    val IgPurple = Color(0xFF833AB4)
    val IgPink = Color(0xFFE1306C)
    val IgOrange = Color(0xFFF77737)
}

object ArgosBrushes {
    val BrandAccent = Brush.horizontalGradient(
        colors = listOf(Color(0xFF10B981), Color(0xFF059669))
    )
    val InstagramAccent = Brush.horizontalGradient(
        colors = listOf(ArgosColors.IgPurple, ArgosColors.IgPink, ArgosColors.IgOrange)
    )
    val CardHeaderSubtle = Brush.verticalGradient(
        colors = listOf(Color(0xFF161C24), ArgosColors.BgCard)
    )
}

private val ArgosDarkScheme = darkColorScheme(
    primary = ArgosColors.AccentEmerald,
    onPrimary = Color(0xFF031810),
    primaryContainer = Color(0xFF0C2A21),
    onPrimaryContainer = Color(0xFF6EE7B7),
    secondary = Color(0xFF34D399),
    onSecondary = Color(0xFF031810),
    secondaryContainer = Color(0xFF142320),
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = ArgosColors.AccentAmber,
    onTertiary = Color(0xFF1F1400),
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
        letterSpacing = (-0.4).sp,
        color = ArgosColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
        color = ArgosColors.TextPrimary
    ),
    titleSmall = TextStyle(
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.1.sp,
        color = ArgosColors.TextSecondary
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = ArgosColors.TextPrimary
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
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
