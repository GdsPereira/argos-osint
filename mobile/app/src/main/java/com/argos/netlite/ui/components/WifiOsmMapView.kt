package com.argos.netlite.ui.components

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.view.MotionEvent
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.argos.netlite.model.GeoRoutePoint
import com.argos.netlite.model.GeoWifiPoint
import com.argos.netlite.ui.theme.ArgosColors
import com.argos.netlite.ui.theme.MonoFont
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline
import java.io.File
import kotlin.math.hypot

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

/**
 * Overlay leve que desenha todos os APs Wi-Fi e a posição do usuário diretamente no Canvas do MapView
 * sem depender de MarkerInfoWindow/MapViewRepository (evita NPEs de ciclo de vida no Compose e garante 60fps).
 */
private class WifiPointsOverlay(
    private var points: List<GeoWifiPoint>,
    private var userLat: Double?,
    private var userLon: Double?,
    private var selectedBssid: String?,
    private val onSelect: (GeoWifiPoint) -> Unit
) : Overlay() {

    private val reusePoint = Point()
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
    }

    fun updateData(
        points: List<GeoWifiPoint>,
        userLat: Double?,
        userLon: Double?,
        selectedBssid: String?
    ) {
        this.points = points
        this.userLat = userLat
        this.userLon = userLon
        this.selectedBssid = selectedBssid
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val proj = mapView.projection ?: return

        points.forEach { pt ->
            val lat = pt.latitude ?: return@forEach
            val lon = pt.longitude ?: return@forEach
            proj.toPixels(GeoPoint(lat, lon), reusePoint)
            val cx = reusePoint.x.toFloat()
            val cy = reusePoint.y.toFloat()

            val isSelected = selectedBssid != null && selectedBssid.equals(pt.bssid, ignoreCase = true)
            val colorArgb = when {
                pt.isEvilTwinSuspect || (pt.auditRiskScore ?: 0) >= 60 -> ArgosColors.AccentRose.toArgb()
                pt.isOpen || pt.securityType.contains("WEP", ignoreCase = true) -> ArgosColors.AccentRose.toArgb()
                pt.securityType == "WPA" -> ArgosColors.AccentAmber.toArgb()
                else -> ArgosColors.AccentEmerald.toArgb()
            }

            haloPaint.color = colorArgb
            haloPaint.alpha = if (isSelected) 95 else 55
            canvas.drawCircle(cx, cy, if (isSelected) 22f else 15f, haloPaint)

            corePaint.color = colorArgb
            corePaint.alpha = 255
            canvas.drawCircle(cx, cy, if (isSelected) 11f else 8f, corePaint)

            if (isSelected) {
                canvas.drawCircle(cx, cy, 12.5f, strokePaint)
            }
        }

        val uLat = userLat
        val uLon = userLon
        if (uLat != null && uLon != null) {
            proj.toPixels(GeoPoint(uLat, uLon), reusePoint)
            val ux = reusePoint.x.toFloat()
            val uy = reusePoint.y.toFloat()
            val cyanArgb = ArgosColors.AccentCyan.toArgb()

            haloPaint.color = cyanArgb
            haloPaint.alpha = 80
            canvas.drawCircle(ux, uy, 24f, haloPaint)

            corePaint.color = cyanArgb
            corePaint.alpha = 255
            canvas.drawCircle(ux, uy, 10f, corePaint)
            canvas.drawCircle(ux, uy, 11.5f, strokePaint)
        }
    }

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        val proj = mapView.projection ?: return false
        val tapX = e.x
        val tapY = e.y
        var closest: GeoWifiPoint? = null
        var minDist = 48f

        points.forEach { pt ->
            val lat = pt.latitude ?: return@forEach
            val lon = pt.longitude ?: return@forEach
            proj.toPixels(GeoPoint(lat, lon), reusePoint)
            val d = hypot(tapX - reusePoint.x.toFloat(), tapY - reusePoint.y.toFloat())
            if (d < minDist) {
                minDist = d
                closest = pt
            }
        }
        return if (closest != null) {
            onSelect(closest!!)
            true
        } else {
            false
        }
    }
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

    // Inicializa osmdroid com cache interno do app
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

    val mapView = remember {
        MapView(context).apply {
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
        }
    }

    val routePolyline = remember {
        Polyline().apply {
            outlinePaint.color = ArgosColors.AccentCyan.copy(alpha = 0.85f).toArgb()
            outlinePaint.strokeWidth = 7f
        }
    }

    val pointsOverlay = remember {
        WifiPointsOverlay(
            points = geoPoints,
            userLat = userLat,
            userLon = userLon,
            selectedBssid = selectedBssid,
            onSelect = { pt ->
                followUser = false
                onSelectPoint(pt)
            }
        )
    }

    remember(mapView) {
        mapView.overlays.clear()
        mapView.overlays.add(routePolyline)
        mapView.overlays.add(pointsOverlay)
        true
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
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
            factory = { mapView },
            update = { map ->
                if (routeTrack.size >= 2) {
                    routePolyline.setPoints(routeTrack.map { GeoPoint(it.latitude, it.longitude) })
                } else {
                    routePolyline.setPoints(emptyList())
                }

                pointsOverlay.updateData(
                    points = geoPoints,
                    userLat = userLat,
                    userLon = userLon,
                    selectedBssid = selectedBssid
                )

                if (userLat != null && userLon != null) {
                    val userGeo = GeoPoint(userLat, userLon)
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

        SmallFloatingActionButton(
            onClick = {
                followUser = true
                val target = when {
                    userLat != null && userLon != null -> GeoPoint(userLat, userLon)
                    geoPoints.isNotEmpty() -> GeoPoint(geoPoints.first().latitude!!, geoPoints.first().longitude!!)
                    else -> null
                }
                if (target != null) {
                    mapView.controller.animateTo(target)
                    mapView.controller.setZoom(17.5)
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
