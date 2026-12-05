package com.argos.netlite.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import com.argos.netlite.ui.theme.ArgosColors

/** Monograma 'A' Tático da marca Argos (paleta Sentinel Emerald). */
@Composable
fun ArgosEyeLogo(modifier: Modifier = Modifier.size(32.dp)) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color(0xFF10151C))
            .border(1.dp, Color.White.copy(alpha = 0.09f), shape)
            .padding(4.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            val metalBrush = Brush.linearGradient(
                colors = listOf(Color.White, Color(0xFFCBD5E1), Color(0xFF94A3B8)),
                start = Offset(w * 0.5f, 0f),
                end = Offset(w * 0.5f, h)
            )

            // Perna esquerda do A
            val leftLeg = Path().apply {
                moveTo(w * 0.46f, h * 0.10f)
                lineTo(w * 0.55f, h * 0.10f)
                lineTo(w * 0.25f, h * 0.90f)
                lineTo(w * 0.10f, h * 0.90f)
                close()
            }
            drawPath(leftLeg, brush = metalBrush)

            // Perna direita com corte diagonal tático
            val rightLeg = Path().apply {
                moveTo(w * 0.57f, h * 0.10f)
                lineTo(w * 0.90f, h * 0.90f)
                lineTo(w * 0.75f, h * 0.90f)
                lineTo(w * 0.52f, h * 0.30f)
                close()
            }
            drawPath(rightLeg, brush = metalBrush)

            // Halo + Beacon Sentinel Emerald no centro
            val beaconCenter = Offset(w * 0.50f, h * 0.64f)
            drawCircle(
                color = ArgosColors.AccentEmerald.copy(alpha = 0.32f),
                radius = w * 0.18f,
                center = beaconCenter
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White, Color(0xFF34D399), ArgosColors.AccentEmerald),
                    center = beaconCenter,
                    radius = w * 0.105f
                ),
                radius = w * 0.10f,
                center = beaconCenter
            )
        }
    }
}
