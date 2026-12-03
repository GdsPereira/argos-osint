package com.argos.netlite.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.argos.netlite.ui.theme.ArgosColors

@Composable
fun ArgosEyeLogo(modifier: Modifier = Modifier.size(34.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f

        val brandGradient = Brush.linearGradient(
            colors = listOf(ArgosColors.AccentCyan, ArgosColors.AccentIndigo, ArgosColors.AccentPurple),
            start = Offset(0f, 0f),
            end = Offset(w, h)
        )

        // Anel radar externo sutil
        drawCircle(
            color = ArgosColors.AccentCyan.copy(alpha = 0.25f),
            radius = w * 0.44f,
            center = Offset(cx, cy),
            style = Stroke(width = w * 0.03f)
        )

        // Ticks cardeais
        val tickLen = w * 0.11f
        val tickStroke = w * 0.055f
        drawLine(ArgosColors.AccentCyan, Offset(cx, w * 0.04f), Offset(cx, w * 0.04f + tickLen), tickStroke, StrokeCap.Round)
        drawLine(ArgosColors.AccentCyan, Offset(cx, h - w * 0.04f - tickLen), Offset(cx, h - w * 0.04f), tickStroke, StrokeCap.Round)
        drawLine(ArgosColors.AccentCyan, Offset(w * 0.04f, cy), Offset(w * 0.04f + tickLen, cy), tickStroke, StrokeCap.Round)
        drawLine(ArgosColors.AccentCyan, Offset(w - w * 0.04f - tickLen, cy), Offset(w - w * 0.04f, cy), tickStroke, StrokeCap.Round)

        // Contorno do Olho de Argos Panoptes
        val eyePath = Path().apply {
            moveTo(w * 0.12f, cy)
            cubicTo(w * 0.28f, h * 0.22f, w * 0.72f, h * 0.22f, w * 0.88f, cy)
            cubicTo(w * 0.72f, h * 0.78f, w * 0.28f, h * 0.78f, w * 0.12f, cy)
            close()
        }
        drawPath(eyePath, color = ArgosColors.BgSurface.copy(alpha = 0.88f))
        drawPath(
            path = eyePath,
            brush = brandGradient,
            style = Stroke(width = w * 0.075f, join = StrokeJoin.Round)
        )

        // Íris
        drawCircle(
            color = Color(0xFF070D1D),
            radius = w * 0.175f,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = ArgosColors.AccentCyan,
            radius = w * 0.175f,
            center = Offset(cx, cy),
            style = Stroke(width = w * 0.055f)
        )

        // Pupila luminosa
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White, ArgosColors.AccentCyan, ArgosColors.AccentIndigo),
                center = Offset(cx, cy),
                radius = w * 0.105f
            ),
            radius = w * 0.10f,
            center = Offset(cx, cy)
        )

        // Brilho especular
        drawCircle(
            color = Color.White,
            radius = w * 0.035f,
            center = Offset(cx + w * 0.045f, cy - h * 0.045f)
        )
    }
}
