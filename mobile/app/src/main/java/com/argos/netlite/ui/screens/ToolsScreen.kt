package com.argos.netlite.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argos.netlite.model.GeoWifiPoint
import com.argos.netlite.model.PingSample
import com.argos.netlite.model.PortScanPreset
import com.argos.netlite.model.WifiChannelStat
import com.argos.netlite.network.WifiAnalyzerEngine
import com.argos.netlite.ui.components.ArgosBentoMetric
import com.argos.netlite.ui.components.ArgosGlassCard
import com.argos.netlite.ui.components.ArgosGradientButton
import com.argos.netlite.ui.components.ArgosSegmentedControl
import com.argos.netlite.ui.components.WifiGeoMapCanvas
import com.argos.netlite.ui.components.WifiPolarRadarCanvas
import com.argos.netlite.ui.theme.ArgosColors
import com.argos.netlite.ui.theme.MonoFont
import com.argos.netlite.viewmodel.ArgosViewModel
import com.argos.netlite.viewmodel.ToolTab
import java.util.Locale

@Composable
fun ToolsScreen(viewModel: ArgosViewModel) {
    val activeTool by viewModel.activeToolTab.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ArgosColors.BgCanvas)
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(ToolTab.entries) { tool ->
                val selected = activeTool == tool
                FilterChip(
                    selected = selected,
                    onClick = { viewModel.selectToolTab(tool) },
                    label = { Text(tool.label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ArgosColors.AccentCyan.copy(alpha = 0.16f),
                        selectedLabelColor = ArgosColors.AccentCyan,
                        containerColor = ArgosColors.BgCard,
                        labelColor = ArgosColors.TextSecondary
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = ArgosColors.BorderSubtle,
                        selectedBorderColor = ArgosColors.AccentCyan.copy(alpha = 0.55f)
                    )
                )
            }
        }

        HorizontalDivider(color = ArgosColors.BorderSubtle)

        when (activeTool) {
            ToolTab.OMNI_HUNTER -> OmniHunterPanel(viewModel)
            ToolTab.FORENSICS -> ForensicsArtifactPanel(viewModel)
            ToolTab.PORTS -> PortScannerPanel(viewModel)
            ToolTab.PING -> PingPanel(viewModel)
            ToolTab.TRACEROUTE -> TraceroutePanel(viewModel)
            ToolTab.WIFI -> WifiAnalyzerPanel(viewModel)
            ToolTab.SPEED -> SpeedTestPanel(viewModel)
            ToolTab.IP_RECON -> IpIntelPanel(viewModel)
            ToolTab.DNS -> DnsPanel(viewModel)
            ToolTab.HTTP_TLS -> HttpTlsPanel(viewModel)
            ToolTab.WOL -> WakeOnLanPanel(viewModel)
            ToolTab.CIDR_MAC -> CidrMacPanel(viewModel)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PortScannerPanel(viewModel: ArgosViewModel) {
    val target by viewModel.portTarget.collectAsState()
    val preset by viewModel.portPreset.collectAsState()
    val customPorts by viewModel.customPorts.collectAsState()
    val scan by viewModel.portScanProgress.collectAsState()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ArgosInputField(
                value = target,
                onValueChange = viewModel::onPortTargetChange,
                label = "IP ou Hostname Alvo",
                placeholder = "ex: 192.168.1.1 ou meuservidor.local"
            )
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PortScanPreset.entries.forEach { item ->
                    val selected = preset == item
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.onPortPresetChange(item) },
                        label = { Text(item.label, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ArgosColors.AccentIndigo.copy(alpha = 0.22f),
                            selectedLabelColor = ArgosColors.AccentCyan,
                            containerColor = ArgosColors.BgCard,
                            labelColor = ArgosColors.TextSecondary
                        )
                    )
                }
            }
            Text(text = preset.description, color = ArgosColors.TextMuted, fontSize = 11.sp)
        }

        if (preset == PortScanPreset.CUSTOM) {
            item {
                ArgosInputField(
                    value = customPorts,
                    onValueChange = viewModel::onCustomPortsChange,
                    label = "Portas / Intervalos (máx 1024)",
                    placeholder = "22,80,443,8000-8090"
                )
            }
        }

        item {
            Button(
                onClick = viewModel::togglePortScan,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (scan.isScanning) ArgosColors.AccentRose else ArgosColors.AccentCyan,
                    contentColor = if (scan.isScanning) Color.White else Color(0xFF04101B)
                )
            ) {
                Icon(
                    imageVector = if (scan.isScanning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (scan.isScanning) "Interromper Scan" else "Iniciar Port Scan",
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (scan.isScanning || scan.totalCount > 0 || scan.error != null) {
            item {
                if (scan.totalCount > 0) {
                    LinearProgressIndicator(
                        progress = { (scan.scannedCount.toFloat() / scan.totalCount).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = ArgosColors.AccentCyan,
                        trackColor = ArgosColors.BgElevated
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Text(
                    text = scan.error ?: "Alvo ${scan.resolvedIp ?: scan.target}: ${scan.scannedCount}/${scan.totalCount} portas • ${scan.openPorts.size} abertas (${scan.elapsedMs}ms)",
                    color = if (scan.error != null) ArgosColors.AccentRose else ArgosColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
        }

        items(scan.openPorts, key = { it.port }) { result ->
            Card(
                colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                border = BorderStroke(1.dp, ArgosColors.AccentEmerald.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            SmallBadge("${result.port}/TCP", ArgosColors.AccentEmerald)
                            Text(text = result.serviceName, fontWeight = FontWeight.SemiBold, color = ArgosColors.TextPrimary)
                        }
                        Text(text = "${result.latencyMs}ms", color = ArgosColors.TextMuted, fontSize = 11.sp, fontFamily = MonoFont)
                    }
                    result.banner?.let { banner ->
                        Text(
                            text = banner,
                            color = ArgosColors.AccentCyan,
                            fontSize = 11.sp,
                            fontFamily = MonoFont
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PingPanel(viewModel: ArgosViewModel) {
    val target by viewModel.pingTarget.collectAsState()
    val summary by viewModel.pingSummary.collectAsState()
    val isPinging by viewModel.isPinging.collectAsState()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ArgosInputField(
                value = target,
                onValueChange = viewModel::onPingTargetChange,
                label = "Host ou IP para Ping",
                placeholder = "ex: 1.1.1.1 ou 192.168.1.1"
            )
        }

        item {
            Button(
                onClick = viewModel::togglePing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isPinging) ArgosColors.AccentRose else ArgosColors.AccentCyan,
                    contentColor = if (isPinging) Color.White else Color(0xFF04101B)
                )
            ) {
                Icon(
                    imageVector = if (isPinging) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(if (isPinging) "Parar Ping" else "Iniciar Ping (15x)", fontWeight = FontWeight.Bold)
            }
        }

        summary.error?.let { err ->
            item { Text(text = err, color = ArgosColors.AccentRose, fontSize = 13.sp) }
        }

        if (summary.sent > 0) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            KpiMini("Mín", summary.minMs?.let { "${"%.1f".format(it)}ms" } ?: "—")
                            KpiMini("Média", summary.avgMs?.let { "${"%.1f".format(it)}ms" } ?: "—")
                            KpiMini("Máx", summary.maxMs?.let { "${"%.1f".format(it)}ms" } ?: "—")
                            KpiMini("Jitter", summary.jitterMs?.let { "${"%.1f".format(it)}ms" } ?: "—")
                            KpiMini("Perda", "${"%.0f".format(summary.lossPercent)}%")
                        }

                        PingSparkline(samples = summary.samples)
                    }
                }
            }

            items(summary.samples.reversed(), key = { it.sequence }) { s ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(ArgosColors.BgCard)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s.message,
                        color = if (s.success) ArgosColors.TextPrimary else ArgosColors.AccentRose,
                        fontSize = 12.sp,
                        fontFamily = MonoFont
                    )
                    SmallBadge(
                        text = if (s.success) s.method else "LOSS",
                        color = if (s.success) ArgosColors.AccentEmerald else ArgosColors.AccentRose
                    )
                }
            }
        }
    }
}

@Composable
private fun TraceroutePanel(viewModel: ArgosViewModel) {
    val target by viewModel.tracerouteTarget.collectAsState()
    val trace by viewModel.tracerouteProgress.collectAsState()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            ArgosInputField(
                value = target,
                onValueChange = viewModel::onTracerouteTargetChange,
                label = "Destino para Traceroute",
                placeholder = "ex: 1.1.1.1 ou google.com"
            )
        }
        item {
            Button(
                onClick = viewModel::toggleTraceroute,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (trace.isRunning) ArgosColors.AccentRose else ArgosColors.AccentCyan,
                    contentColor = if (trace.isRunning) Color.White else Color(0xFF04101B)
                )
            ) {
                Icon(
                    imageVector = if (trace.isRunning) Icons.Rounded.Stop else Icons.Rounded.Timeline,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(if (trace.isRunning) "Parar Traceroute" else "Rastrear Rota (Hops)", fontWeight = FontWeight.Bold)
            }
        }

        trace.error?.let { err ->
            item { Text(text = err, color = ArgosColors.AccentRose, fontSize = 13.sp) }
        }

        if (trace.resolvedIp != null) {
            item {
                Text(
                    text = "Rota para ${trace.target} (${trace.resolvedIp}) • ${trace.hops.size} saltos",
                    color = ArgosColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
        }

        items(trace.hops, key = { it.ttl }) { hop ->
            Card(
                colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                border = BorderStroke(
                    1.dp,
                    if (hop.reachedTarget) ArgosColors.AccentEmerald.copy(alpha = 0.55f)
                    else ArgosColors.BorderSubtle
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    hop.reachedTarget -> ArgosColors.AccentEmerald.copy(alpha = 0.18f)
                                    hop.timedOut -> ArgosColors.BgElevated
                                    else -> ArgosColors.AccentCyan.copy(alpha = 0.14f)
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${hop.ttl}",
                            color = when {
                                hop.reachedTarget -> ArgosColors.AccentEmerald
                                hop.timedOut -> ArgosColors.TextMuted
                                else -> ArgosColors.AccentCyan
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = MonoFont
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (hop.timedOut) "* * *  (Sem resposta ICMP)" else (hop.ip ?: "—"),
                            color = if (hop.timedOut) ArgosColors.TextMuted else ArgosColors.TextPrimary,
                            fontSize = 13.sp,
                            fontFamily = MonoFont,
                            fontWeight = FontWeight.SemiBold
                        )
                        hop.hostname?.let {
                            Text(text = it, color = ArgosColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    if (hop.latencyMs != null) {
                        Text(
                            text = "${"%.1f".format(hop.latencyMs)} ms",
                            color = if (hop.reachedTarget) ArgosColors.AccentEmerald else ArgosColors.AccentCyan,
                            fontSize = 12.sp,
                            fontFamily = MonoFont
                        )
                    }
                }
            }
        }
    }
}

private enum class WifiViewMode(val label: String) {
    GEO_MAP("Mapa Geo"),
    RADAR("Radar"),
    CHANNELS("Canais")
}

private enum class WifiGeoFilter(val label: String) {
    ALL("Todos"),
    OPEN("Abertas"),
    BAND_5G("5 GHz"),
    ALERTS("Alertas")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WifiAnalyzerPanel(viewModel: ArgosViewModel) {
    val context = LocalContext.current
    val state by viewModel.wifiAnalyzerState.collectAsState()
    val syncStatus by viewModel.syncCaseStatus.collectAsState()

    var viewMode by remember { mutableStateOf(WifiViewMode.GEO_MAP) }
    var geoFilter by remember { mutableStateOf(WifiGeoFilter.ALL) }
    var selectedBssid by remember { mutableStateOf<String?>(null) }

    val filteredPoints = remember(state.mappedPoints, geoFilter) {
        state.mappedPoints.filter { pt ->
            when (geoFilter) {
                WifiGeoFilter.ALL -> true
                WifiGeoFilter.OPEN -> pt.isOpen
                WifiGeoFilter.BAND_5G -> pt.band.contains("5", ignoreCase = true) || pt.band.contains("6", ignoreCase = true)
                WifiGeoFilter.ALERTS -> pt.isOpen || pt.isEvilTwinSuspect
            }
        }
    }

    val selectedGeoPoint: GeoWifiPoint? = remember(selectedBssid, state.mappedPoints) {
        selectedBssid?.let { sel -> state.mappedPoints.firstOrNull { it.bssid.equals(sel, ignoreCase = true) } }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Telemetria GPS & Métricas Bento
        item {
            ArgosGlassCard(borderColor = ArgosColors.AccentCyan.copy(alpha = 0.55f)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = ArgosColors.AccentCyan, modifier = Modifier.size(18.dp))
                            Text(
                                text = if (state.currentLatitude != null && state.currentLongitude != null) {
                                    String.format(
                                        Locale.US,
                                        "GPS %.5f, %.5f (±%.0fm)",
                                        state.currentLatitude,
                                        state.currentLongitude,
                                        state.locationAccuracyMeters ?: 0f
                                    )
                                } else {
                                    "GPS sem fix recente"
                                },
                                color = if (state.currentLatitude != null) ArgosColors.AccentEmerald else ArgosColors.AccentAmber,
                                fontSize = 11.sp,
                                fontFamily = MonoFont
                            )
                        }
                        if (state.isContinuousMapping) {
                            SmallBadge("AO VIVO 12s", ArgosColors.AccentEmerald)
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ArgosBentoMetric(
                            label = "Ao Vivo",
                            value = state.accessPoints.size.toString(),
                            accent = ArgosColors.AccentCyan,
                            modifier = Modifier.weight(1f)
                        )
                        ArgosBentoMetric(
                            label = "Mapeados",
                            value = state.mappedPoints.size.toString(),
                            accent = ArgosColors.AccentIndigo,
                            modifier = Modifier.weight(1f)
                        )
                        ArgosBentoMetric(
                            label = "Abertas",
                            value = state.mappedPoints.count { it.isOpen }.toString(),
                            accent = if (state.mappedPoints.any { it.isOpen }) ArgosColors.AccentRose else ArgosColors.AccentEmerald,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Box(modifier = Modifier.weight(1f)) {
                            ArgosGradientButton(
                                text = if (state.isLoading) "Escaneando..." else "Escanear Agora",
                                icon = Icons.Rounded.Wifi,
                                enabled = !state.isLoading,
                                onClick = viewModel::scanWifiAnalyzer
                            )
                        }
                        OutlinedButton(
                            onClick = viewModel::toggleContinuousWifiMapping,
                            border = BorderStroke(
                                1.dp,
                                if (state.isContinuousMapping) ArgosColors.AccentRose else ArgosColors.AccentEmerald
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(
                                imageVector = if (state.isContinuousMapping) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = if (state.isContinuousMapping) ArgosColors.AccentRose else ArgosColors.AccentEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (state.isContinuousMapping) "Parar" else "Mapear",
                                color = if (state.isContinuousMapping) ArgosColors.AccentRose else ArgosColors.AccentEmerald,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        if (state.evilTwinSsids.isNotEmpty()) {
            item {
                ArgosGlassCard(borderColor = ArgosColors.AccentRose.copy(alpha = 0.65f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Alerta Heurístico: Possível Evil Twin Detectado",
                            color = ArgosColors.AccentRose,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Text(
                            text = "SSIDs com perfis mistos (Aberta/WEP + WPA2/WPA3): ${state.evilTwinSsids.joinToString(", ")}",
                            color = ArgosColors.TextPrimary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        state.note?.let { note ->
            item {
                Text(text = note, color = ArgosColors.AccentAmber, fontSize = 12.sp)
            }
        }

        // Seletor de Modo: Mapa Geo / Radar / Canais
        item {
            ArgosSegmentedControl(
                items = WifiViewMode.entries,
                selected = viewMode,
                labelOf = { it.label },
                onSelect = { viewMode = it }
            )
        }

        if (viewMode == WifiViewMode.GEO_MAP) {
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WifiGeoFilter.entries.forEach { f ->
                        val sel = f == geoFilter
                        FilterChip(
                            selected = sel,
                            onClick = { geoFilter = f },
                            label = { Text(f.label, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ArgosColors.AccentCyan.copy(alpha = 0.2f),
                                selectedLabelColor = ArgosColors.AccentCyan,
                                containerColor = ArgosColors.BgCard,
                                labelColor = ArgosColors.TextSecondary
                            )
                        )
                    }
                }
            }

            item {
                WifiGeoMapCanvas(
                    points = filteredPoints,
                    userLat = state.currentLatitude,
                    userLon = state.currentLongitude,
                    selectedBssid = selectedBssid,
                    onSelectPoint = { pt -> selectedBssid = pt.bssid }
                )
            }
        } else if (viewMode == WifiViewMode.RADAR) {
            item {
                WifiPolarRadarCanvas(
                    accessPoints = state.accessPoints,
                    evilTwinSsids = state.evilTwinSsids,
                    selectedBssid = selectedBssid,
                    onSelectAp = { ap -> selectedBssid = ap.bssid }
                )
            }
        } else if (state.accessPoints.isNotEmpty()) {
            item {
                ArgosGlassCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = "Espectro de Canais", fontWeight = FontWeight.Bold)
                            Text(
                                text = "${state.accessPoints.size} APs • ${state.openNetworksCount} aberta(s)",
                                color = if (state.openNetworksCount > 0) ArgosColors.AccentRose else ArgosColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.recommendedChannel24?.let {
                                SmallBadge("Melhor 2.4 GHz: Canal $it", ArgosColors.AccentEmerald)
                            }
                            state.recommendedChannel5?.let {
                                SmallBadge("Melhor 5 GHz: Canal $it", ArgosColors.AccentCyan)
                            }
                        }

                        if (state.channelStats24.isNotEmpty()) {
                            Text(text = "Congestionamento 2.4 GHz (Canais 1–13)", color = ArgosColors.TextMuted, fontSize = 11.sp)
                            ChannelBarChart(stats = state.channelStats24, barColor = ArgosColors.AccentCyan)
                        }

                        if (state.channelStats5.any { it.apCount > 0 }) {
                            Text(text = "Congestionamento 5 GHz", color = ArgosColors.TextMuted, fontSize = 11.sp)
                            ChannelBarChart(stats = state.channelStats5, barColor = ArgosColors.AccentIndigo)
                        }
                    }
                }
            }
        }

        // Card do ponto selecionado no Mapa / Radar
        selectedGeoPoint?.let { pt ->
            item {
                val distText = if (state.currentLatitude != null && state.currentLongitude != null && pt.latitude != null && pt.longitude != null) {
                    val m = WifiAnalyzerEngine.haversineMeters(state.currentLatitude!!, state.currentLongitude!!, pt.latitude, pt.longitude)
                    String.format(Locale.US, "%.1fm do ponto atual", m)
                } else {
                    String.format(Locale.US, "~%.1fm via RSSI", WifiAnalyzerEngine.estimateDistanceMeters(pt.rssiDbm, 2437))
                }
                ArgosGlassCard(borderColor = if (pt.isOpen || pt.isEvilTwinSuspect) ArgosColors.AccentRose.copy(alpha = 0.65f) else ArgosColors.AccentCyan.copy(alpha = 0.55f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(pt.ssid, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            SmallBadge("${pt.rssiDbm} dBm", ArgosColors.AccentCyan)
                        }
                        Text(
                            text = "BSSID ${pt.bssid} • ${pt.vendor ?: "Fabricante N/D"} • Visto ${pt.seenCount}x",
                            color = ArgosColors.TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = MonoFont
                        )
                        Text(
                            text = "${pt.band} CH ${pt.channel} • ${pt.securityType} • $distText",
                            color = ArgosColors.TextPrimary,
                            fontSize = 11.sp
                        )
                        if (pt.latitude != null && pt.longitude != null) {
                            Text(
                                text = String.format(Locale.US, "Coords: %.6f, %.6f", pt.latitude, pt.longitude),
                                color = ArgosColors.AccentEmerald,
                                fontSize = 11.sp,
                                fontFamily = MonoFont
                            )
                        }
                    }
                }
            }
        }

        // Ações GeoJSON & Sync para o Servidor Argos
        if (state.mappedPoints.isNotEmpty()) {
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val geoJson = viewModel.exportWifiGeoJson()
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"
                                putExtra(Intent.EXTRA_SUBJECT, "Argos Wi-Fi GeoJSON (${state.mappedPoints.size} APs)")
                                putExtra(Intent.EXTRA_TEXT, geoJson)
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "Exportar Mapa Wi-Fi GeoJSON"))
                        },
                        border = BorderStroke(1.dp, ArgosColors.BorderDefault),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = ArgosColors.AccentCyan)
                        Spacer(Modifier.width(4.dp))
                        Text("GeoJSON", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = viewModel::syncWifiMapToArgos,
                        border = BorderStroke(1.dp, ArgosColors.AccentEmerald.copy(alpha = 0.6f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(16.dp), tint = ArgosColors.AccentEmerald)
                        Spacer(Modifier.width(4.dp))
                        Text("Salvar Argos", fontSize = 12.sp, color = ArgosColors.AccentEmerald)
                    }
                    OutlinedButton(
                        onClick = {
                            selectedBssid = null
                            viewModel.clearWifiGeoMap()
                        },
                        border = BorderStroke(1.dp, ArgosColors.AccentRose.copy(alpha = 0.5f))
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Limpar mapa", modifier = Modifier.size(16.dp), tint = ArgosColors.AccentRose)
                    }
                }
            }
        }

        syncStatus?.let { status ->
            item {
                Text(text = status, color = ArgosColors.AccentCyan, fontSize = 12.sp, fontFamily = MonoFont)
            }
        }

        if (state.accessPoints.isNotEmpty()) {
            items(state.accessPoints, key = { "${it.bssid}_${it.frequencyMhz}" }) { ap ->
                val isEvilTwin = state.evilTwinSsids.contains(ap.ssid)
                val estMeters = WifiAnalyzerEngine.estimateDistanceMeters(ap.rssiDbm, ap.frequencyMhz)
                Card(
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(
                        1.dp,
                        when {
                            isEvilTwin || ap.isOpen -> ArgosColors.AccentRose.copy(alpha = 0.65f)
                            ap.isCurrentAp -> ArgosColors.AccentCyan.copy(alpha = 0.6f)
                            else -> ArgosColors.BorderSubtle
                        }
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedBssid = ap.bssid }
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = ap.ssid,
                                    fontWeight = FontWeight.Bold,
                                    color = ArgosColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (ap.isCurrentAp) SmallBadge("CONECTADA", ArgosColors.AccentCyan)
                                if (ap.isOpen) SmallBadge("ABERTA", ArgosColors.AccentRose)
                                if (isEvilTwin) SmallBadge("EVIL TWIN?", ArgosColors.AccentRose)
                            }
                            Text(
                                text = String.format(Locale.US, "%d dBm (~%.0fm)", ap.rssiDbm, estMeters),
                                color = if (ap.signalPercent >= 60) ArgosColors.AccentEmerald else ArgosColors.AccentAmber,
                                fontSize = 11.sp,
                                fontFamily = MonoFont
                            )
                        }
                        Text(
                            text = "${ap.band} • Canal ${ap.channel} (${ap.channelWidthMhz}MHz) • ${ap.securityType}",
                            color = ArgosColors.TextSecondary,
                            fontSize = 11.sp
                        )
                        Text(
                            text = listOfNotNull(ap.bssid, ap.vendor).joinToString(" • "),
                            color = ArgosColors.TextMuted,
                            fontSize = 11.sp,
                            fontFamily = MonoFont
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelBarChart(stats: List<WifiChannelStat>, barColor: Color) {
    val maxCount = (stats.maxOfOrNull { it.apCount } ?: 1).coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(ArgosColors.BgInput)
                .padding(horizontal = 6.dp, vertical = 6.dp)
        ) {
            val slotW = size.width / stats.size.coerceAtLeast(1)
            val barW = (slotW * 0.62f).coerceAtLeast(4f)
            stats.forEachIndexed { idx, stat ->
                val frac = stat.apCount.toFloat() / maxCount
                val h = (size.height * frac).coerceAtLeast(if (stat.apCount > 0) 6f else 2f)
                val x = idx * slotW + (slotW - barW) / 2f
                drawRoundRect(
                    color = if (stat.apCount > 0) barColor else ArgosColors.BorderSubtle,
                    topLeft = Offset(x, size.height - h),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(4f, 4f)
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            stats.forEach { st ->
                Text(
                    text = "${st.channel}",
                    color = if (st.apCount > 0) ArgosColors.TextSecondary else ArgosColors.TextMuted,
                    fontSize = 9.sp,
                    fontFamily = MonoFont
                )
            }
        }
    }
}

@Composable
private fun SpeedTestPanel(viewModel: ArgosViewModel) {
    val state by viewModel.speedTestState.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Button(
            onClick = viewModel::toggleSpeedTest,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.isRunning) ArgosColors.AccentRose else ArgosColors.AccentCyan,
                contentColor = if (state.isRunning) Color.White else Color(0xFF04101B)
            )
        ) {
            Icon(
                imageVector = if (state.isRunning) Icons.Rounded.Stop else Icons.Rounded.Speed,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(if (state.isRunning) "Cancelar Teste" else "Iniciar Speed Test (Cloudflare)", fontWeight = FontWeight.Bold)
        }

        if (state.isRunning || state.progress > 0f) {
            LinearProgressIndicator(
                progress = { state.progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = ArgosColors.AccentCyan,
                trackColor = ArgosColors.BgElevated
            )
        }

        Text(
            text = state.error ?: state.phase,
            color = if (state.error != null) ArgosColors.AccentRose else ArgosColors.TextSecondary,
            fontSize = 13.sp
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SpeedKpiCard(
                label = "DOWNLOAD",
                value = state.downloadMbps?.let { "${"%.1f".format(it)}" } ?: "—",
                unit = "Mbps",
                color = ArgosColors.AccentCyan,
                modifier = Modifier.weight(1f)
            )
            SpeedKpiCard(
                label = "UPLOAD",
                value = state.uploadMbps?.let { "${"%.1f".format(it)}" } ?: "—",
                unit = "Mbps",
                color = ArgosColors.AccentIndigo,
                modifier = Modifier.weight(1f)
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SpeedKpiCard(
                label = "PING",
                value = state.pingMs?.let { "${"%.1f".format(it)}" } ?: "—",
                unit = "ms",
                color = ArgosColors.AccentEmerald,
                modifier = Modifier.weight(1f)
            )
            SpeedKpiCard(
                label = "JITTER",
                value = state.jitterMs?.let { "${"%.1f".format(it)}" } ?: "—",
                unit = "ms",
                color = ArgosColors.AccentAmber,
                modifier = Modifier.weight(1f)
            )
        }

        state.qualityLabel?.let { verdict ->
            Surface(
                color = ArgosColors.AccentEmerald.copy(alpha = 0.14f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, ArgosColors.AccentEmerald.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Qualidade da conexão: $verdict",
                    color = ArgosColors.AccentEmerald,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}

@Composable
private fun SpeedKpiCard(
    label: String,
    value: String,
    unit: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
        border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(text = label, color = ArgosColors.TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = value, color = color, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, fontFamily = MonoFont)
                Text(text = unit, color = ArgosColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IpIntelPanel(viewModel: ArgosViewModel) {
    val target by viewModel.ipIntelTarget.collectAsState()
    val result by viewModel.ipIntelResult.collectAsState()
    val loading by viewModel.isIpIntelLoading.collectAsState()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ArgosInputField(
                value = target,
                onValueChange = viewModel::onIpIntelTargetChange,
                label = "IP Público ou Domínio",
                placeholder = "ex: 1.1.1.1 ou github.com"
            )
        }
        item {
            Button(
                onClick = viewModel::runIpIntel,
                enabled = !loading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ArgosColors.AccentCyan, contentColor = Color(0xFF04101B))
            ) {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFF04101B))
                } else {
                    Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(if (loading) "Consultando Shodan & RDAP..." else "Investigar IP (OSINT)", fontWeight = FontWeight.Bold)
            }
        }

        result?.let { res ->
            res.error?.let { err ->
                item { Text(text = err, color = ArgosColors.AccentRose, fontSize = 13.sp) }
            }

            if (res.resolvedIp != null && res.error == null) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                        border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(text = "GeoIP & ASN", fontWeight = FontWeight.Bold)
                                Text(text = "${res.elapsedMs}ms", color = ArgosColors.TextMuted, fontSize = 11.sp, fontFamily = MonoFont)
                            }
                            KeyVal("IP Resolvido", res.resolvedIp)
                            res.asn?.let { KeyVal("ASN", it) }
                            res.isp?.let { KeyVal("ISP / Operadora", it) }
                            res.org?.let { KeyVal("Organização", it) }
                            val loc = listOfNotNull(res.city, res.country).joinToString(", ")
                            if (loc.isNotBlank()) KeyVal("Localização", loc)
                            res.rdapName?.let { KeyVal("Bloco RDAP", "$it (${res.rdapRange ?: ""})") }
                        }
                    }
                }

                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                        border = BorderStroke(
                            1.dp,
                            if (res.shodanCves.isNotEmpty()) ArgosColors.AccentRose.copy(alpha = 0.55f)
                            else ArgosColors.AccentCyan.copy(alpha = 0.35f)
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(text = "Shodan InternetDB (Passivo)", fontWeight = FontWeight.Bold)

                            if (res.shodanPorts.isNotEmpty()) {
                                Text(text = "Portas Indexadas", color = ArgosColors.TextSecondary, fontSize = 12.sp)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    res.shodanPorts.forEach { SmallBadge("$it/TCP", ArgosColors.AccentCyan) }
                                }
                            } else {
                                Text(text = "Nenhuma porta pública indexada no Shodan InternetDB.", color = ArgosColors.TextMuted, fontSize = 12.sp)
                            }

                            if (res.shodanCves.isNotEmpty()) {
                                Text(text = "Vulnerabilidades Conhecidas (CVEs)", color = ArgosColors.AccentRose, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    res.shodanCves.forEach { SmallBadge(it, ArgosColors.AccentRose) }
                                }
                            }

                            if (res.shodanHostnames.isNotEmpty()) {
                                KeyVal("Hostnames", res.shodanHostnames.take(5).joinToString(", "))
                            }
                            if (res.shodanTags.isNotEmpty()) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    res.shodanTags.forEach { SmallBadge(it, ArgosColors.AccentIndigo) }
                                }
                            }
                            if (res.shodanCpes.isNotEmpty()) {
                                Text(text = "CPEs: ${res.shodanCpes.take(4).joinToString(", ")}", color = ArgosColors.TextMuted, fontSize = 11.sp, fontFamily = MonoFont)
                            }

                            Spacer(Modifier.height(6.dp))
                            Button(
                                onClick = { viewModel.openOmniHunterFor(res.resolvedIp) },
                                colors = ButtonDefaults.buttonColors(containerColor = ArgosColors.AccentIndigo, contentColor = Color.White),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Investigar no Omni-Hunter (Servidor Argos)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PingSparkline(samples: List<PingSample>) {
    val valid = samples.mapNotNull { it.latencyMs }
    if (valid.size < 2) return
    val maxVal = (valid.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
    val minVal = (valid.minOrNull() ?: 0.0)
    val range = (maxVal - minVal).coerceAtLeast(1.0)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(74.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(ArgosColors.BgInput)
            .padding(8.dp)
    ) {
        val stepX = if (samples.size > 1) size.width / (samples.size - 1) else size.width
        val path = Path()
        var started = false

        samples.forEachIndexed { idx, s ->
            val lat = s.latencyMs
            val x = idx * stepX
            if (lat != null) {
                val normY = ((lat - minVal) / range).toFloat().coerceIn(0f, 1f)
                val y = size.height - (normY * size.height)
                if (!started) {
                    path.moveTo(x, y)
                    started = true
                } else {
                    path.lineTo(x, y)
                }
                drawCircle(color = ArgosColors.AccentCyan, radius = 4f, center = Offset(x, y))
            } else {
                drawCircle(color = ArgosColors.AccentRose, radius = 4f, center = Offset(x, size.height))
            }
        }
        if (started) {
            drawPath(
                path = path,
                color = ArgosColors.AccentCyan,
                style = Stroke(width = 3f, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
private fun KpiMini(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, color = ArgosColors.TextMuted, fontSize = 10.sp)
        Text(text = value, color = ArgosColors.AccentCyan, fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = MonoFont)
    }
}

@Composable
private fun DnsPanel(viewModel: ArgosViewModel) {
    val target by viewModel.dnsTarget.collectAsState()
    val result by viewModel.dnsResult.collectAsState()
    val loading by viewModel.isDnsLoading.collectAsState()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ArgosInputField(
                value = target,
                onValueChange = viewModel::onDnsTargetChange,
                label = "Domínio ou IPv4 (PTR)",
                placeholder = "ex: github.com ou 8.8.8.8"
            )
        }
        item {
            Button(
                onClick = viewModel::runDnsLookup,
                enabled = !loading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ArgosColors.AccentCyan, contentColor = Color(0xFF04101B))
            ) {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFF04101B))
                } else {
                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(if (loading) "Consultando..." else "Consultar DNS (DoH)", fontWeight = FontWeight.Bold)
            }
        }

        result?.let { res ->
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = res.error ?: "Consulta: ${res.query} via ${res.resolverUsed}",
                        color = if (res.error != null) ArgosColors.AccentRose else ArgosColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    Text(text = "${res.elapsedMs}ms", color = ArgosColors.TextMuted, fontSize = 12.sp, fontFamily = MonoFont)
                }
            }

            if (!res.isReverseLookup && res.error == null) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallBadge(
                            text = if (res.spfRecord != null) "SPF OK" else "SEM SPF",
                            color = if (res.spfRecord != null) ArgosColors.AccentEmerald else ArgosColors.AccentAmber
                        )
                        SmallBadge(
                            text = if (res.dmarcRecord != null) "DMARC OK" else "SEM DMARC",
                            color = if (res.dmarcRecord != null) ArgosColors.AccentEmerald else ArgosColors.AccentAmber
                        )
                    }
                }
            }

            items(res.recordsByType.entries.toList(), key = { it.key }) { (type, entries) ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SmallBadge(type, ArgosColors.AccentCyan)
                        entries.forEach { rec ->
                            Text(
                                text = rec.value + (rec.ttl?.let { "  (TTL ${it}s)" } ?: ""),
                                color = ArgosColors.TextPrimary,
                                fontSize = 12.sp,
                                fontFamily = MonoFont
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HttpTlsPanel(viewModel: ArgosViewModel) {
    val target by viewModel.httpTarget.collectAsState()
    val result by viewModel.httpResult.collectAsState()
    val loading by viewModel.isHttpLoading.collectAsState()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ArgosInputField(
                value = target,
                onValueChange = viewModel::onHttpTargetChange,
                label = "URL, Domínio ou IP",
                placeholder = "https://exemplo.com ou http://192.168.1.1"
            )
        }
        item {
            Button(
                onClick = viewModel::runHttpAudit,
                enabled = !loading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ArgosColors.AccentCyan, contentColor = Color(0xFF04101B))
            ) {
                Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (loading) "Auditando..." else "Auditar HTTP & Certificado TLS", fontWeight = FontWeight.Bold)
            }
        }

        result?.let { res ->
            if (res.error != null && res.statusCode == null && !res.tlsAvailable) {
                item { Text(text = res.error, color = ArgosColors.AccentRose, fontSize = 13.sp) }
            } else {
                item {
                    val gradeColor = when (res.securityGrade) {
                        "A", "B" -> ArgosColors.AccentEmerald
                        "C" -> ArgosColors.AccentAmber
                        else -> ArgosColors.AccentRose
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                        border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = res.finalUrl ?: res.requestedTarget, color = ArgosColors.AccentCyan, fontSize = 12.sp, fontFamily = MonoFont)
                                    res.pageTitle?.let { Text(text = it, color = ArgosColors.TextPrimary, fontWeight = FontWeight.SemiBold) }
                                    Text(
                                        text = "HTTP ${res.statusCode ?: "—"} • ${res.responseTimeMs ?: 0}ms",
                                        color = ArgosColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                Surface(
                                    color = gradeColor.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, gradeColor)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(text = res.securityGrade, color = gradeColor, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                                        Text(text = "${res.securityScore}%", color = gradeColor, fontSize = 10.sp)
                                    }
                                }
                            }

                            if (res.technologies.isNotEmpty()) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    res.technologies.forEach { SmallBadge(it, ArgosColors.AccentIndigo) }
                                }
                            }

                            HorizontalDivider(color = ArgosColors.BorderSubtle)
                            Text(text = "Cabeçalhos de Segurança OWASP", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            res.securityHeaders.forEach { (hdr, value) ->
                                val ok = !value.isNullOrBlank()
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Error,
                                        contentDescription = null,
                                        tint = if (ok) ArgosColors.AccentEmerald else ArgosColors.AccentRose,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(text = hdr, fontSize = 12.sp, fontFamily = MonoFont, color = ArgosColors.TextPrimary)
                                }
                            }
                        }
                    }
                }

                if (res.tlsAvailable) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                            border = BorderStroke(1.dp, ArgosColors.AccentCyan.copy(alpha = 0.35f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Rounded.LockOpen, contentDescription = null, tint = ArgosColors.AccentCyan, modifier = Modifier.size(16.dp))
                                    Text(text = "Certificado TLS / X.509", fontWeight = FontWeight.Bold)
                                }
                                Text(text = "Protocolo: ${res.tlsProtocol ?: "—"}", color = ArgosColors.TextSecondary, fontSize = 12.sp, fontFamily = MonoFont)
                                Text(text = "Cipher: ${res.tlsCipherSuite ?: "—"}", color = ArgosColors.TextSecondary, fontSize = 11.sp, fontFamily = MonoFont)
                                Text(text = "Emissor: ${res.certIssuer ?: "—"}", color = ArgosColors.TextPrimary, fontSize = 11.sp)
                                Text(
                                    text = "Validade: ${res.certValidFrom} → ${res.certValidUntil} (${res.certDaysRemaining ?: 0} dias restantes)",
                                    color = if ((res.certDaysRemaining ?: 0L) > 15L) ArgosColors.AccentEmerald else ArgosColors.AccentRose,
                                    fontSize = 12.sp
                                )
                                if (res.certSans.isNotEmpty()) {
                                    Text(text = "SANs: ${res.certSans.joinToString(", ")}", color = ArgosColors.TextMuted, fontSize = 11.sp, fontFamily = MonoFont)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WakeOnLanPanel(viewModel: ArgosViewModel) {
    val mac by viewModel.wolMac.collectAsState()
    val broadcast by viewModel.wolBroadcast.collectAsState()
    val status by viewModel.wolStatus.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ArgosInputField(
            value = mac,
            onValueChange = viewModel::onWolMacChange,
            label = "Endereço MAC do Alvo",
            placeholder = "ex: AA:BB:CC:DD:EE:FF"
        )
        ArgosInputField(
            value = broadcast,
            onValueChange = viewModel::onWolBroadcastChange,
            label = "Broadcast IP (opcional)",
            placeholder = "ex: 192.168.1.255"
        )
        Button(
            onClick = viewModel::sendWolPacket,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ArgosColors.AccentCyan, contentColor = Color(0xFF04101B))
        ) {
            Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Enviar Magic Packet (WoL)", fontWeight = FontWeight.Bold)
        }

        status?.let { (ok, msg) ->
            Surface(
                color = (if (ok) ArgosColors.AccentEmerald else ArgosColors.AccentRose).copy(alpha = 0.14f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, if (ok) ArgosColors.AccentEmerald else ArgosColors.AccentRose)
            ) {
                Text(
                    text = msg,
                    color = if (ok) ArgosColors.AccentEmerald else ArgosColors.AccentRose,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}

@Composable
private fun CidrMacPanel(viewModel: ArgosViewModel) {
    val cidr by viewModel.cidrInput.collectAsState()
    val subnet by viewModel.subnetResult.collectAsState()
    val macInput by viewModel.macInput.collectAsState()
    val macRes by viewModel.macResult.collectAsState()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(text = "Calculadora de Sub-rede CIDR (Offline)", fontWeight = FontWeight.Bold)
                    ArgosInputField(
                        value = cidr,
                        onValueChange = viewModel::onCidrInputChange,
                        label = "Bloco IP/CIDR",
                        placeholder = "192.168.1.0/24"
                    )
                    if (subnet == null) {
                        Text(text = "Formato CIDR inválido.", color = ArgosColors.AccentRose, fontSize = 12.sp)
                    } else {
                        val s = subnet!!
                        KeyVal("Rede", s.networkAddress)
                        KeyVal("Broadcast", s.broadcastAddress)
                        KeyVal("Máscara", "${s.subnetMask} (Wildcard ${s.wildcardMask})")
                        KeyVal("Faixa útil", "${s.firstUsableHost} — ${s.lastUsableHost}")
                        KeyVal("Total / Úteis", "${s.totalAddresses} endereços (${s.usableHosts} hosts)")
                        KeyVal("Escopo", "${s.ipClass} • ${if (s.isPrivate) "Privada RFC1918" else "Pública"}")
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(text = "Analisador MAC / Fabricante OUI (Offline)", fontWeight = FontWeight.Bold)
                    ArgosInputField(
                        value = macInput,
                        onValueChange = viewModel::onMacInputChange,
                        label = "Endereço MAC",
                        placeholder = "B8:27:EB:AA:BB:CC"
                    )
                    if (!macRes.isValid) {
                        Text(text = macRes.error ?: "MAC inválido", color = ArgosColors.AccentRose, fontSize = 12.sp)
                    } else {
                        KeyVal("MAC Normalizado", macRes.normalizedMac)
                        KeyVal("Prefixo OUI", macRes.ouiPrefix)
                        KeyVal("Fabricante", macRes.vendor)
                        KeyVal("Administração", macRes.administrationLabel)
                        KeyVal("Transmissão", macRes.castLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyVal(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text = label, color = ArgosColors.TextMuted, fontSize = 12.sp)
        Text(text = value, color = ArgosColors.TextPrimary, fontSize = 12.sp, fontFamily = MonoFont)
    }
}

@Composable
fun ArgosInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 12.sp) },
        placeholder = { Text(placeholder, color = ArgosColors.TextMuted, fontSize = 13.sp) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = ArgosColors.AccentCyan,
            unfocusedBorderColor = ArgosColors.BorderDefault,
            focusedContainerColor = ArgosColors.BgInput,
            unfocusedContainerColor = ArgosColors.BgInput,
            focusedTextColor = ArgosColors.TextPrimary,
            unfocusedTextColor = ArgosColors.TextPrimary,
            focusedLabelColor = ArgosColors.AccentCyan,
            unfocusedLabelColor = ArgosColors.TextSecondary
        )
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OmniHunterPanel(viewModel: ArgosViewModel) {
    val query by viewModel.omniQuery.collectAsState()
    val state by viewModel.omniState.collectAsState()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                border = BorderStroke(1.dp, ArgosColors.AccentCyan.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(text = "Omni-Hunter 360° (Servidor Argos OCI)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(
                        text = "Investigue E-mail, Telefone, CNPJ, CPF, Domínio, IP, @username, CVE, Hash ou Carteira Cripto com persistência automática no PostgreSQL.",
                        color = ArgosColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    ArgosInputField(
                        value = query,
                        onValueChange = viewModel::onOmniQueryChange,
                        label = "Entidade ou Alvo OSINT",
                        placeholder = "ex: usuario@dominio.com, @perfil, 1.1.1.1, CVE-2024-..."
                    )
                    Button(
                        onClick = { viewModel.runOmniHunter() },
                        enabled = !state.isRunning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ArgosColors.AccentCyan, contentColor = Color(0xFF04101B))
                    ) {
                        if (state.isRunning) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFF04101B))
                        } else {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (state.isRunning) state.statusLabel else "Disparar Omni-Hunter",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        state.error?.let { err ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.AccentRose.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = err,
                        color = ArgosColors.AccentRose,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        if (state.summaryLines.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.AccentEmerald.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = "Dossiê Consolidado: ${state.query}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            SmallBadge(state.entityType.uppercase(), ArgosColors.AccentCyan)
                        }

                        state.caseId?.let { cid ->
                            Text(
                                text = "Caso Salvo no PostgreSQL: ${cid.take(12)}... • Grafo: ${state.graphNodesCount} nós / ${state.graphEdgesCount} arestas",
                                color = ArgosColors.AccentEmerald,
                                fontSize = 11.sp,
                                fontFamily = MonoFont
                            )
                        }

                        HorizontalDivider(color = ArgosColors.BorderSubtle)

                        state.summaryLines.forEach { line ->
                            Text(text = line, color = ArgosColors.TextPrimary, fontSize = 12.sp, fontFamily = MonoFont)
                        }

                        if (state.rawDossierJson != null) {
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = { viewModel.requestOmniAiDossier() },
                                enabled = !state.isGeneratingAi,
                                colors = ButtonDefaults.buttonColors(containerColor = ArgosColors.AccentIndigo, contentColor = Color.White),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (state.isGeneratingAi) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                } else {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (state.isGeneratingAi) "Gerando Avaliação de IA..." else "Gerar Dossiê de Inteligência IA",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        state.aiBriefing?.let { briefing ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.AccentIndigo.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = "Briefing Analítico de IA (OPSEC & Threat Intel)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            state.aiRiskLevel?.let { SmallBadge(it, ArgosColors.AccentAmber) }
                        }
                        HorizontalDivider(color = ArgosColors.BorderSubtle)
                        Text(text = briefing, color = ArgosColors.TextPrimary, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ForensicsArtifactPanel(viewModel: ArgosViewModel) {
    val state by viewModel.forensicsState.collectAsState()
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            viewModel.handleSharedFileUri(uri)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                border = BorderStroke(1.dp, ArgosColors.AccentIndigo.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(text = "Forense de Arquivos & Share-to-Argos", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(
                        text = "Analise fotos (EXIF/GPS/dHash), PDFs, DOCX/XLSX, cabeçalhos de e-mail (.eml), APKs ou logs. Você também pode tocar em 'Compartilhar → Argos' direto do WhatsApp, Galeria ou Chrome.",
                        color = ArgosColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = { filePicker.launch("*/*") },
                        enabled = !state.isRunning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ArgosColors.AccentCyan, contentColor = Color(0xFF04101B))
                    ) {
                        if (state.isRunning) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFF04101B))
                        } else {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (state.isRunning) "Analisando ${state.filename}..." else "Selecionar Arquivo para Perícia Forense",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        state.error?.let { err ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.AccentRose.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = err,
                        color = ArgosColors.AccentRose,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        if (state.sha256.isNotBlank()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.AccentEmerald.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = state.filename, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            SmallBadge("RISCO ${state.riskScore}/100", if (state.riskScore >= 50) ArgosColors.AccentRose else ArgosColors.AccentEmerald)
                        }
                        KeyVal("Categoria", state.fileCategory)
                        Text(text = "SHA-256: ${state.sha256}", color = ArgosColors.AccentCyan, fontSize = 11.sp, fontFamily = MonoFont)
                        state.caseId?.let { cid ->
                            Text(text = "Caso Forense Salvo: $cid", color = ArgosColors.AccentEmerald, fontSize = 11.sp, fontFamily = MonoFont)
                        }

                        state.exifGpsSummary?.let { exif ->
                            HorizontalDivider(color = ArgosColors.BorderSubtle)
                            Text(text = "Metadados EXIF / Geointeligência", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = ArgosColors.AccentAmber)
                            Text(text = exif, color = ArgosColors.TextPrimary, fontSize = 12.sp, fontFamily = MonoFont)
                        }

                        if (state.findings.isNotEmpty()) {
                            HorizontalDivider(color = ArgosColors.BorderSubtle)
                            Text(text = "Achados Forenses & Threat Intel", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            state.findings.forEach { f ->
                                Text(text = "• $f", color = ArgosColors.TextPrimary, fontSize = 12.sp)
                            }
                        }

                        if (state.iocsSummary.isNotEmpty()) {
                            HorizontalDivider(color = ArgosColors.BorderSubtle)
                            Text(text = "IOCs Extraídos", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            state.iocsSummary.forEach { ioc ->
                                Text(text = "• $ioc", color = ArgosColors.TextSecondary, fontSize = 11.sp, fontFamily = MonoFont)
                            }
                        }
                    }
                }
            }
        }
    }
}

