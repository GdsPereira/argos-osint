package com.argos.netlite.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.argos.netlite.model.GeoRoutePoint
import com.argos.netlite.model.GeoWifiPoint
import com.argos.netlite.ui.theme.ArgosColors
import com.argos.netlite.ui.theme.MonoFont
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File

private val CARTO_DARK_MATTER = XYTileSource(
    "CartoDarkMatter",
    3,
    19,
    256,
    ".png",
    arrayOf(
        "https://a.basemaps.cartocdn.com/dark_all/",
        "https://b.basemaps.cartocdn.com/dark_all/",
        "https://c.basemaps.cartocdn.com/dark_all/"
    ),
    "© OpenStreetMap • © CARTO"
)

private fun buildPinDrawable(
    context: Context,
    fillArgb: Int,
    selected: Boolean,
    isUser: Boolean = false
): BitmapDrawable {
    val sizePx = if (selected || isUser) 44 else 32
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = sizePx / 2f
    val cy = sizePx / 2f

    // Halo externo translúcido
    val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fillArgb
        alpha = if (selected || isUser) 85 else 55
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, sizePx * 0.48f, haloPaint)

    // Núcleo do marcador
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fillArgb
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, sizePx * (if (isUser) 0.25f else 0.28f), fillPaint)

    // Borda branca para destaque (usuário ou selecionado)
    if (selected || isUser) {
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 3.2f
        }
        canvas.drawCircle(cx, cy, sizePx * 0.30f, strokePaint)
    }

    return BitmapDrawable(context.resources, bmp)
}

@Composable
fun WifiOsmMapView(
    points: List<GeoWifiPoint>,
    routeTrack: List<GeoRoutePoint>,
    userLat: Double?,
    userLon: Double?,
    selectedBssid: String?,
    onSelectPoint: (GeoWifiPoint) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val geoPoints = remember(points) { points.filter { it.latitude != null && it.longitude != null } }

    var hasCenteredOnce by remember { mutableStateOf(false) }
    var followUser by remember { mutableStateOf(true) }
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }

    // Inicializa osmdroid com cache interno do app (sem precisar de permissão de armazenamento externo)
    remember(context) {
        val cfg = Configuration.getInstance()
        cfg.userAgentValue = "Argos-Android/2.1.0"
        val baseDir = File(context.cacheDir, "osmdroid")
        val tileDir = File(baseDir, "tiles")
        baseDir.mkdirs()
        tileDir.mkdirs()
        cfg.osmdroidBasePath = baseDir
        cfg.osmdroidTileCache = tileDir
        true
    }

    DisposableEffect(lifecycleOwner, mapViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapViewRef?.onResume()
                Lifecycle.Event.ON_PAUSE -> mapViewRef?.onPause()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapViewRef?.onPause()
            mapViewRef?.onDetach()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(320.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(ArgosColors.BgInput)
            .border(1.dp, ArgosColors.BorderSubtle, RoundedCornerShape(14.dp))
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                MapView(ctx).apply {
                    setTileSource(CARTO_DARK_MATTER)
                    setMultiTouchControls(true)
                    isTilesScaledToDpi = true
                    controller.setZoom(17.0)
                    val startPoint = when {
                        userLat != null && userLon != null -> GeoPoint(userLat, userLon)
                        geoPoints.isNotEmpty() -> GeoPoint(geoPoints.first().latitude!!, geoPoints.first().longitude!!)
                        else -> GeoPoint(-23.5505, -46.6333)
                    }
                    controller.setCenter(startPoint)
                    mapViewRef = this
                }
            },
            update = { map ->
                mapViewRef = map
                map.overlays.clear()

                // 1. Trajeto GPS percorrido
                if (routeTrack.size >= 2) {
                    val polyline = Polyline(map).apply {
                        setPoints(routeTrack.map { GeoPoint(it.latitude, it.longitude) })
                        outlinePaint.color = ArgosColors.AccentCyan.copy(alpha = 0.85f).toArgb()
                        outlinePaint.strokeWidth = 7f
                    }
                    map.overlays.add(polyline)
                }

                // 2. Pins de cada AP geolocalizado
                geoPoints.forEach { pt ->
                    val isSelected = selectedBssid != null && selectedBssid.equals(pt.bssid, ignoreCase = true)
                    val pinColor = when {
                        pt.isEvilTwinSuspect || (pt.auditRiskScore ?: 0) >= 60 -> ArgosColors.AccentRose
                        pt.isOpen || pt.securityType.contains("WEP", ignoreCase = true) -> ArgosColors.AccentRose
                        pt.securityType == "WPA" -> ArgosColors.AccentAmber
                        else -> ArgosColors.AccentEmerald
                    }
                    val marker = Marker(map).apply {
                        position = GeoPoint(pt.latitude!!, pt.longitude!!)
                        title = pt.ssid
                        snippet = buildString {
                            append("${pt.rssiDbm} dBm • ${pt.securityType}")
                            pt.auditBadge?.let { append(" • $it") }
                        }
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = buildPinDrawable(context, pinColor.toArgb(), selected = isSelected)
                        setOnMarkerClickListener { _, _ ->
                            followUser = false
                            onSelectPoint(pt)
                            true
                        }
                    }
                    map.overlays.add(marker)
                }

                // 3. Posição atual do usuário
                if (userLat != null && userLon != null) {
                    val userGeo = GeoPoint(userLat, userLon)
                    val userMarker = Marker(map).apply {
                        position = userGeo
                        title = "Sua posição"
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = buildPinDrawable(context, ArgosColors.AccentCyan.toArgb(), selected = false, isUser = true)
                    }
                    map.overlays.add(userMarker)

                    if (!hasCenteredOnce || followUser) {
                        map.controller.animateTo(userGeo)
                        hasCenteredOnce = true
                    }
                } else if (!hasCenteredOnce && geoPoints.isNotEmpty()) {
                    map.controller.setCenter(GeoPoint(geoPoints.first().latitude!!, geoPoints.first().longitude!!))
                    hasCenteredOnce = true
                }

                map.invalidate()
            }
        )

        // Badge superior esquerdo com contagem
        Text(
            text = "${geoPoints.size} APs no mapa • ${routeTrack.size} pts rota",
            color = ArgosColors.TextPrimary,
            fontSize = 10.sp,
            fontFamily = MonoFont,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
                .background(ArgosColors.BgCard.copy(alpha = 0.88f), RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )

        // Botão flutuante Centralizar no GPS
        SmallFloatingActionButton(
            onClick = {
                followUser = true
                val target = when {
                    userLat != null && userLon != null -> GeoPoint(userLat, userLon)
                    geoPoints.isNotEmpty() -> GeoPoint(geoPoints.first().latitude!!, geoPoints.first().longitude!!)
                    else -> null
                }
                if (target != null) {
                    mapViewRef?.controller?.animateTo(target)
                    mapViewRef?.controller?.setZoom(17.5)
                }
            },
            containerColor = if (followUser) ArgosColors.AccentCyan else ArgosColors.BgElevated,
            contentColor = if (followUser) Color(0xFF04101B) else ArgosColors.AccentCyan,
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .size(38.dp)
        ) {
            Icon(Icons.Rounded.MyLocation, contentDescription = "Centralizar GPS", modifier = Modifier.size(18.dp))
        }

        // Legenda no rodapé
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp)
                .background(ArgosColors.BgCard.copy(alpha = 0.88f), RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OsmLegendDot("Você", ArgosColors.AccentCyan)
            OsmLegendDot("Segura", ArgosColors.AccentEmerald)
            OsmLegendDot("Aberta/Risco", ArgosColors.AccentRose)
        }
    }
}

@Composable
private fun OsmLegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(7.dp).background(color, CircleShape))
        Text(text = label, color = ArgosColors.TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}
