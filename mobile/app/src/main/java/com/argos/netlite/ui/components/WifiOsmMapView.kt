package com.argos.netlite.ui.components

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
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
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline
import java.io.File
import kotlin.math.hypot

/** Filtro GPU leve para transformar tiles 100% open-source do OpenStreetMap em Dark Mode Argos. */
private fun buildArgosDarkTileFilter(): ColorMatrixColorFilter {
    val invertAndTint = ColorMatrix(
        floatArrayOf(
            -0.88f, 0f, 0f, 0f, 232f,
            0f, -0.88f, 0f, 0f, 236f,
            0f, 0f, -0.82f, 0f, 245f,
            0f, 0f, 0f, 1f, 0f
        )
    )
    return ColorMatrixColorFilter(invertAndTint)
}

private data class CachedWifiPin(
    val point: GeoWifiPoint,
    val geoPoint: GeoPoint,
    val colorArgb: Int
)

/**
 * Overlay ultra-leve com zero alocações no draw() e viewport culling:
 * desenha apenas os APs visíveis na tela e a posição do usuário direto no Canvas do MapView.
 */
private class WifiPointsOverlay(
    private val onSelect: (GeoWifiPoint) -> Unit
) : Overlay() {

    private var cachedPins: List<CachedWifiPin> = emptyList()
    private var userGeo: GeoPoint? = null
    private var selectedBssid: String? = null

    private val reusePoint = Point()
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
    }

    fun updateData(
        points: List<GeoWifiPoint>,
        userLat: Double?,
        userLon: Double?,
        selectedBssid: String?
    ) {
        val rose = ArgosColors.AccentRose.toArgb()
        val amber = ArgosColors.AccentAmber.toArgb()
        val emerald = ArgosColors.AccentEmerald.toArgb()

        // Limita a 250 pontos mais recentes no mapa para manter 60fps constantes mesmo em wardriving longo
        cachedPins = points.asSequence()
            .filter { it.latitude != null && it.longitude != null }
            .take(250)
            .map { pt ->
                val color = when {
                    pt.isEvilTwinSuspect || (pt.auditRiskScore ?: 0) >= 60 -> rose
                    pt.isOpen || pt.securityType.contains("WEP", ignoreCase = true) -> rose
                    pt.securityType == "WPA" -> amber
                    else -> emerald
                }
                CachedWifiPin(pt, GeoPoint(pt.latitude!!, pt.longitude!!), color)
            }
            .toList()

        userGeo = if (userLat != null && userLon != null) GeoPoint(userLat, userLon) else null
        this.selectedBssid = selectedBssid
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val proj = mapView.projection ?: return
        val maxW = canvas.width + 36f
        val maxH = canvas.height + 36f
        val sel = selectedBssid

        for (i in cachedPins.indices) {
            val pin = cachedPins[i]
            proj.toPixels(pin.geoPoint, reusePoint)
            val cx = reusePoint.x.toFloat()
            val cy = reusePoint.y.toFloat()

            // Viewport culling: ignora pins fora da área visível
            if (cx < -36f || cx > maxW || cy < -36f || cy > maxH) continue

            val isSelected = sel != null && sel.equals(pin.point.bssid, ignoreCase = true)
            haloPaint.color = pin.colorArgb
            haloPaint.alpha = if (isSelected) 90 else 50
            canvas.drawCircle(cx, cy, if (isSelected) 20f else 14f, haloPaint)

            corePaint.color = pin.colorArgb
            corePaint.alpha = 255
            canvas.drawCircle(cx, cy, if (isSelected) 10f else 7.5f, corePaint)

            if (isSelected) {
                canvas.drawCircle(cx, cy, 11.5f, strokePaint)
            }
        }

        val uGeo = userGeo ?: return
        proj.toPixels(uGeo, reusePoint)
        val ux = reusePoint.x.toFloat()
        val uy = reusePoint.y.toFloat()
        if (ux in -36f..maxW && uy in -36f..maxH) {
            val cyanArgb = ArgosColors.AccentCyan.toArgb()
            haloPaint.color = cyanArgb
            haloPaint.alpha = 75
            canvas.drawCircle(ux, uy, 22f, haloPaint)

            corePaint.color = cyanArgb
            corePaint.alpha = 255
            canvas.drawCircle(ux, uy, 9.5f, corePaint)
            canvas.drawCircle(ux, uy, 11f, strokePaint)
        }
    }

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        val proj = mapView.projection ?: return false
        val tapX = e.x
        val tapY = e.y
        var closest: GeoWifiPoint? = null
        var minDist = 48f

        for (i in cachedPins.indices) {
            val pin = cachedPins[i]
            proj.toPixels(pin.geoPoint, reusePoint)
            val d = hypot(tapX - reusePoint.x.toFloat(), tapY - reusePoint.y.toFloat())
            if (d < minDist) {
                minDist = d
                closest = pin.point
            }
        }
        return if (closest != null) {
            onSelect(closest)
            true
        } else {
            false
        }
    }
}

private class MapSyncState {
    var pointsRef: List<GeoWifiPoint>? = null
    var routeCount: Int = -1
    var selectedBssid: String? = null
    var lastUserLat: Double? = null
    var lastUserLon: Double? = null
}

@SuppressLint("ClickableViewAccessibility")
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
    val syncState = remember { MapSyncState() }

    // Cache leve: máximo 25 MB em disco, 12 tiles em RAM, 2 threads de download
    remember(context) {
        val cfg = Configuration.getInstance()
        cfg.userAgentValue = "ArgosNetLite/2.1.0 (https://argos-api.gabesp.com.br)"
        cfg.tileFileSystemCacheMaxBytes = 25L * 1024L * 1024L
        cfg.tileFileSystemCacheTrimBytes = 15L * 1024L * 1024L
        cfg.cacheMapTileCount = 12
        cfg.tileDownloadThreads = 2
        val baseDir = File(context.cacheDir, "osmdroid")
        val tileDir = File(baseDir, "tiles")
        baseDir.mkdirs()
        tileDir.mkdirs()
        // Limpa cache antigo do Carto se existir
        runCatching { File(tileDir, "CartoDarkMatter").deleteRecursively() }
        cfg.osmdroidBasePath = baseDir
        cfg.osmdroidTileCache = tileDir
        true
    }

    val routePolyline = remember {
        Polyline().apply {
            outlinePaint.color = ArgosColors.AccentCyan.copy(alpha = 0.85f).toArgb()
            outlinePaint.strokeWidth = 6.5f
        }
    }

    val pointsOverlay = remember {
        WifiPointsOverlay(
            onSelect = { pt ->
                followUser = false
                onSelectPoint(pt)
            }
        )
    }

    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            overlayManager.tilesOverlay.setColorFilter(buildArgosDarkTileFilter())
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = false // Reduz uso de RAM/GPU mantendo tiles nítidos e leves
            minZoomLevel = 4.0
            maxZoomLevel = 18.0
            controller.setZoom(16.5)

            // Evita conflito de gesto de arrastar mapa com o scroll da LazyColumn
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                false
            }

            val startPoint = when {
                userLat != null && userLon != null -> GeoPoint(userLat, userLon)
                geoPoints.isNotEmpty() -> GeoPoint(geoPoints.first().latitude!!, geoPoints.first().longitude!!)
                else -> GeoPoint(-23.5505, -46.6333)
            }
            controller.setCenter(startPoint)
            overlays.add(routePolyline)
            overlays.add(pointsOverlay)
        }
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
            .height(310.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(ArgosColors.BgInput)
            .border(1.dp, ArgosColors.BorderSubtle, RoundedCornerShape(14.dp))
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { mapView },
            update = { map ->
                var dirty = false

                if (syncState.routeCount != routeTrack.size) {
                    syncState.routeCount = routeTrack.size
                    if (routeTrack.size >= 2) {
                        routePolyline.setPoints(routeTrack.takeLast(300).map { GeoPoint(it.latitude, it.longitude) })
                    } else {
                        routePolyline.setPoints(emptyList())
                    }
                    dirty = true
                }

                if (syncState.pointsRef !== geoPoints ||
                    syncState.selectedBssid != selectedBssid ||
                    syncState.lastUserLat != userLat ||
                    syncState.lastUserLon != userLon
                ) {
                    syncState.pointsRef = geoPoints
                    syncState.selectedBssid = selectedBssid
                    syncState.lastUserLat = userLat
                    syncState.lastUserLon = userLon

                    pointsOverlay.updateData(
                        points = geoPoints,
                        userLat = userLat,
                        userLon = userLon,
                        selectedBssid = selectedBssid
                    )
                    dirty = true
                }

                if (userLat != null && userLon != null) {
                    if (!hasCenteredOnce || followUser) {
                        map.controller.setCenter(GeoPoint(userLat, userLon))
                        hasCenteredOnce = true
                    }
                } else if (!hasCenteredOnce && geoPoints.isNotEmpty()) {
                    map.controller.setCenter(GeoPoint(geoPoints.first().latitude!!, geoPoints.first().longitude!!))
                    hasCenteredOnce = true
                }

                if (dirty) map.invalidate()
            },
            onRelease = { map ->
                map.onPause()
                map.onDetach()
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
                    mapView.controller.setZoom(17.0)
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
