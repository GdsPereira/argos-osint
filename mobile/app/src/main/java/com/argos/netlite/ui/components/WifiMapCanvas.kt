package com.argos.netlite.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argos.netlite.model.GeoWifiPoint
import com.argos.netlite.model.WifiAccessPoint
import com.argos.netlite.network.WifiAnalyzerEngine
import com.argos.netlite.ui.theme.ArgosColors
import com.argos.netlite.ui.theme.MonoFont
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

private fun apRiskColor(isOpen: Boolean, isEvilTwin: Boolean, securityType: String, isCurrent: Boolean = false): Color {
    return when {
        isCurrent -> ArgosColors.AccentCyan
        isEvilTwin -> ArgosColors.AccentRose
        isOpen || securityType.contains("WEP", ignoreCase = true) -> ArgosColors.AccentRose
        securityType == "WPA" -> ArgosColors.AccentAmber
        else -> ArgosColors.AccentEmerald
    }
}

@Composable
fun WifiPolarRadarCanvas(
    accessPoints: List<WifiAccessPoint>,
    evilTwinSsids: Set<String>,
    selectedBssid: String?,
    onSelectAp: (WifiAccessPoint) -> Unit,
    modifier: Modifier = Modifier
) {
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val apPositions = remember(accessPoints, canvasSize) {
        if (canvasSize.width <= 0 || canvasSize.height <= 0) {
            emptyList<Pair<WifiAccessPoint, Offset>>()
        } else {
            val cx = canvasSize.width / 2f
            val cy = canvasSize.height / 2f
            val maxR = (minOf(canvasSize.width, canvasSize.height) / 2f) * 0.86f
            accessPoints.take(36).map { ap ->
                val distM = WifiAnalyzerEngine.estimateDistanceMeters(ap.rssiDbm, ap.frequencyMhz)
                val normalizedR = ((distM / 65.0).coerceIn(0.12, 1.0)).toFloat() * maxR
                val hashAngle = (abs(ap.bssid.hashCode()) % 360) * (PI / 180.0)
                val x = cx + (normalizedR * cos(hashAngle)).toFloat()
                val y = cy + (normalizedR * sin(hashAngle)).toFloat()
                ap to Offset(x, y)
            }
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(250.dp)
                .background(ArgosColors.BgInput, RoundedCornerShape(14.dp))
                .border(1.dp, ArgosColors.BorderSubtle, RoundedCornerShape(14.dp))
                .onSizeChanged { canvasSize = it }
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
                    .pointerInput(apPositions) {
                        detectTapGestures { tap ->
                            val hit = apPositions
                                .minByOrNull { (_, pt) -> hypot(tap.x - pt.x, tap.y - pt.y) }
                            if (hit != null && hypot(tap.x - hit.second.x, tap.y - hit.second.y) < 48f) {
                                onSelectAp(hit.first)
                            }
                        }
                    }
            ) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val maxR = (minOf(size.width, size.height) / 2f) * 0.86f

                val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                listOf(0.25f, 0.50f, 0.75f, 1.0f).forEach { factor ->
                    drawCircle(
                        color = ArgosColors.BorderDefault.copy(alpha = 0.45f),
                        radius = maxR * factor,
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.dp.toPx(), pathEffect = dash)
                    )
                }

                // Retícula
                drawLine(
                    color = ArgosColors.BorderSubtle,
                    start = Offset(cx - maxR, cy),
                    end = Offset(cx + maxR, cy),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = ArgosColors.BorderSubtle,
                    start = Offset(cx, cy - maxR),
                    end = Offset(cx, cy + maxR),
                    strokeWidth = 1.dp.toPx()
                )

                // Centro (dispositivo)
                drawCircle(
                    color = ArgosColors.AccentCyan.copy(alpha = 0.25f),
                    radius = 12.dp.toPx(),
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = ArgosColors.AccentCyan,
                    radius = 5.dp.toPx(),
                    center = Offset(cx, cy)
                )

                // APs ao redor
                apPositions.forEach { (ap, pt) ->
                    val isEvil = evilTwinSsids.contains(ap.ssid)
                    val color = apRiskColor(ap.isOpen, isEvil, ap.securityType, ap.isCurrentAp)
                    val isSelected = selectedBssid != null && selectedBssid.equals(ap.bssid, ignoreCase = true)
                    val r = if (isSelected) 9.dp.toPx() else 6.dp.toPx()
                    drawCircle(
                        color = color.copy(alpha = if (isSelected) 0.35f else 0.18f),
                        radius = r + 5.dp.toPx(),
                        center = pt
                    )
                    drawCircle(color = color, radius = r, center = pt)
                    if (isSelected) {
                        drawCircle(
                            color = ArgosColors.TextPrimary,
                            radius = r + 2.dp.toPx(),
                            center = pt,
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                    }
                }
            }

            Text(
                text = "Anéis ~15m / 30m / 45m / 60m",
                color = ArgosColors.TextMuted,
                fontSize = 10.sp,
                fontFamily = MonoFont,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
            )
        }
    }
}

@Composable
fun WifiGeoMapCanvas(
    points: List<GeoWifiPoint>,
    userLat: Double?,
    userLon: Double?,
    selectedBssid: String?,
    onSelectPoint: (GeoWifiPoint) -> Unit,
    modifier: Modifier = Modifier
) {
    val geoPoints = remember(points) {
        points.filter { it.latitude != null && it.longitude != null }
    }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val centerLatLon = remember(geoPoints, userLat, userLon) {
        when {
            userLat != null && userLon != null -> userLat to userLon
            geoPoints.isNotEmpty() -> {
                val avgLat = geoPoints.mapNotNull { it.latitude }.average()
                val avgLon = geoPoints.mapNotNull { it.longitude }.average()
                avgLat to avgLon
            }
            else -> null
        }
    }

    // Projeção Mercator local em metros relativos ao centro
    val projectedPoints = remember(geoPoints, centerLatLon, canvasSize) {
        if (centerLatLon == null || canvasSize.width <= 0 || canvasSize.height <= 0) {
            Triple(emptyList<Pair<GeoWifiPoint, Offset>>(), 100.0, Offset.Zero)
        } else {
            val (cLat, cLon) = centerLatLon
            val metersPerDegLat = 111_132.0
            val metersPerDegLon = (111_320.0 * cos(Math.toRadians(cLat))).coerceAtLeast(10_000.0)

            val offsetsMeters = geoPoints.map { pt ->
                val dx = ((pt.longitude ?: cLon) - cLon) * metersPerDegLon
                val dy = ((pt.latitude ?: cLat) - cLat) * metersPerDegLat
                pt to (dx to dy)
            }
            val maxSpanM = max(
                45.0,
                offsetsMeters.maxOfOrNull { (_, d) -> max(abs(d.first), abs(d.second)) } ?: 45.0
            ) * 1.25
            val halfW = canvasSize.width / 2f
            val halfH = canvasSize.height / 2f
            val scale = (minOf(halfW, halfH) * 0.88f) / maxSpanM.toFloat()

            val mapped = offsetsMeters.map { (pt, d) ->
                val px = halfW + (d.first.toFloat() * scale)
                val py = halfH - (d.second.toFloat() * scale)
                pt to Offset(px, py)
            }
            val userOffset = if (userLat != null && userLon != null) {
                val ux = ((userLon - cLon) * metersPerDegLon).toFloat() * scale
                val uy = ((userLat - cLat) * metersPerDegLat).toFloat() * scale
                Offset(halfW + ux, halfH - uy)
            } else {
                Offset(halfW, halfH)
            }
            Triple(mapped, maxSpanM, userOffset)
        }
    }

    val mappedList = projectedPoints.first
    val spanMeters = projectedPoints.second
    val userOffset = projectedPoints.third

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(270.dp)
                .background(ArgosColors.BgInput, RoundedCornerShape(14.dp))
                .border(1.dp, ArgosColors.BorderSubtle, RoundedCornerShape(14.dp))
                .onSizeChanged { canvasSize = it }
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(270.dp)
                    .pointerInput(mappedList) {
                        detectTapGestures { tap ->
                            val hit = mappedList
                                .minByOrNull { (_, pt) -> hypot(tap.x - pt.x, tap.y - pt.y) }
                            if (hit != null && hypot(tap.x - hit.second.x, tap.y - hit.second.y) < 52f) {
                                onSelectPoint(hit.first)
                            }
                        }
                    }
            ) {
                val step = 34.dp.toPx()
                var x = step
                while (x < size.width) {
                    drawLine(
                        color = ArgosColors.BorderSubtle.copy(alpha = 0.45f),
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 1.dp.toPx()
                    )
                    x += step
                }
                var y = step
                while (y < size.height) {
                    drawLine(
                        color = ArgosColors.BorderSubtle.copy(alpha = 0.45f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.dp.toPx()
                    )
                    y += step
                }

                // Posição do operador
                if (centerLatLon != null) {
                    drawCircle(
                        color = ArgosColors.AccentCyan.copy(alpha = 0.22f),
                        radius = 16.dp.toPx(),
                        center = userOffset
                    )
                    drawCircle(
                        color = ArgosColors.AccentCyan,
                        radius = 5.5.dp.toPx(),
                        center = userOffset
                    )
                    drawCircle(
                        color = ArgosColors.TextPrimary,
                        radius = 5.5.dp.toPx(),
                        center = userOffset,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }

                // Pontos Wi-Fi geolocalizados
                mappedList.forEach { (pt, pos) ->
                    val color = apRiskColor(pt.isOpen, pt.isEvilTwinSuspect, pt.securityType)
                    val isSelected = selectedBssid != null && selectedBssid.equals(pt.bssid, ignoreCase = true)
                    val radius = if (isSelected) 9.dp.toPx() else 6.5.dp.toPx()

                    drawCircle(
                        color = color.copy(alpha = if (isSelected) 0.35f else 0.18f),
                        radius = radius + 6.dp.toPx(),
                        center = pos
                    )
                    drawCircle(color = color, radius = radius, center = pos)
                    if (isSelected) {
                        drawCircle(
                            color = ArgosColors.TextPrimary,
                            radius = radius + 2.dp.toPx(),
                            center = pos,
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                    }
                }
            }

            if (geoPoints.isEmpty()) {
                Text(
                    text = "Sem coordenadas GPS registradas ainda.\nAtive o GPS do aparelho e escaneie redes ao se movimentar.",
                    color = ArgosColors.TextMuted,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp)
                )
            } else {
                Text(
                    text = String.format(Locale.US, "Raio ~%dm • %d APs georreferenciados", spanMeters.toInt(), geoPoints.size),
                    color = ArgosColors.TextSecondary,
                    fontSize = 10.sp,
                    fontFamily = MonoFont,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .background(ArgosColors.BgCard.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            // Legenda compacta no rodapé do mapa
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .background(ArgosColors.BgCard.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MapDotLegend("Você", ArgosColors.AccentCyan)
                MapDotLegend("Segura", ArgosColors.AccentEmerald)
                MapDotLegend("Aberta/Risco", ArgosColors.AccentRose)
            }
        }
    }
}

@Composable
private fun MapDotLegend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(7.dp).background(color, CircleShape))
        Text(text = label, color = ArgosColors.TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}
