package com.argos.netlite.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DevicesOther
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argos.netlite.model.DeviceType
import com.argos.netlite.model.DiscoveredHost
import com.argos.netlite.model.RiskLevel
import com.argos.netlite.model.WifiNetworkInfo
import com.argos.netlite.network.PortScannerEngine
import com.argos.netlite.ui.components.ArgosEyeLogo
import com.argos.netlite.ui.theme.ArgosColors
import com.argos.netlite.ui.theme.MonoFont
import com.argos.netlite.viewmodel.ArgosViewModel
import com.argos.netlite.viewmodel.HostFilter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkScreen(
    viewModel: ArgosViewModel,
    onRequestWifiPermissions: () -> Unit
) {
    val wifi by viewModel.wifiInfo.collectAsState()
    val scan by viewModel.lanScanProgress.collectAsState()
    val filter by viewModel.hostFilter.collectAsState()
    val searchQuery by viewModel.hostSearchQuery.collectAsState()
    val selectedHost by viewModel.selectedHost.collectAsState()
    val syncStatus by viewModel.syncCaseStatus.collectAsState()
    val context = LocalContext.current

    val queryLower = searchQuery.trim().lowercase(Locale.ROOT)
    val filteredHosts = scan.hosts.filter { host ->
        val matchesTab = when (filter) {
            HostFilter.ALL -> true
            HostFilter.ALERTS -> host.riskLevel != RiskLevel.SAFE
            HostFilter.NEW -> host.isNewInScan
            HostFilter.TRUSTED -> host.isTrusted
            HostFilter.OPEN_PORTS -> host.openPorts.isNotEmpty()
            HostFilter.NET_IOT -> host.deviceType in setOf(
                DeviceType.ROUTER,
                DeviceType.CAMERA_IOT,
                DeviceType.SMART_HOME,
                DeviceType.TV_MEDIA,
                DeviceType.PRINTER
            )
        }
        val matchesSearch = if (queryLower.isBlank()) {
            true
        } else {
            listOfNotNull(
                host.ip,
                host.displayName,
                host.customName,
                host.vendor,
                host.mac,
                host.hostname,
                host.mdnsName,
                host.httpTitle,
                host.openPorts.joinToString(",")
            ).any { it.lowercase(Locale.ROOT).contains(queryLower) }
        }
        matchesTab && matchesSearch
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ArgosColors.BgCanvas),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            WifiSummaryCard(
                wifi = wifi,
                onRefresh = { viewModel.refreshNetworkInfo() },
                onRequestPermission = onRequestWifiPermissions,
                onAuditPublicIp = { ip -> viewModel.openIpReconFor(ip) }
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { viewModel.toggleLanScan() },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (scan.isScanning) ArgosColors.AccentRose else ArgosColors.AccentCyan,
                        contentColor = if (scan.isScanning) Color.White else Color(0xFF04101B)
                    )
                ) {
                    Icon(
                        imageVector = if (scan.isScanning) Icons.Rounded.Stop else Icons.Rounded.Radar,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (scan.isScanning) "Parar Varredura" else "Escanear Rede",
                        fontWeight = FontWeight.Bold
                    )
                }

                if (scan.hosts.isNotEmpty()) {
                    Surface(
                        color = ArgosColors.BgCard,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ArgosColors.BorderSubtle)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "${scan.hosts.size}",
                                color = ArgosColors.AccentCyan,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Text(
                                text = "hosts",
                                color = ArgosColors.TextMuted,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }
        }

        if (scan.isScanning || scan.error != null || scan.wasSubnetCapped || scan.hosts.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (scan.isScanning && scan.totalCount > 0) {
                        LinearProgressIndicator(
                            progress = { (scan.scannedCount.toFloat() / scan.totalCount).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = ArgosColors.AccentCyan,
                            trackColor = ArgosColors.BgElevated
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = scan.error ?: scan.phaseLabel,
                            color = if (scan.error != null) ArgosColors.AccentRose else ArgosColors.TextSecondary,
                            fontSize = 12.sp
                        )
                        if (scan.elapsedMs > 0) {
                            Text(
                                text = "${"%.1f".format(scan.elapsedMs / 1000.0)}s",
                                color = ArgosColors.TextMuted,
                                fontSize = 12.sp,
                                fontFamily = MonoFont
                            )
                        }
                    }
                    if (scan.wasSubnetCapped) {
                        Text(
                            text = "Sub-rede maior que /24: varredura limitada aos 254 IPs locais por performance.",
                            color = ArgosColors.AccentAmber,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        if (scan.hosts.isNotEmpty()) {
            item {
                SecurityScoreBanner(
                    score = scan.networkSecurityScore,
                    highRiskCount = scan.highRiskCount,
                    mediumRiskCount = scan.mediumRiskCount,
                    onShare = {
                        shareTextReport(context, viewModel.buildShareReportText())
                    },
                    onSyncBackend = {
                        viewModel.syncCurrentLanScanToBackend()
                    },
                    syncStatus = syncStatus
                )
            }

            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = viewModel::onHostSearchChange,
                    placeholder = { Text("Filtrar por IP, nome, fabricante, MAC ou porta...", color = ArgosColors.TextMuted, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = ArgosColors.TextMuted, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onHostSearchChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Limpar busca", tint = ArgosColors.TextMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ArgosColors.AccentCyan,
                        unfocusedBorderColor = ArgosColors.BorderSubtle,
                        focusedContainerColor = ArgosColors.BgInput,
                        unfocusedContainerColor = ArgosColors.BgInput,
                        focusedTextColor = ArgosColors.TextPrimary,
                        unfocusedTextColor = ArgosColors.TextPrimary
                    )
                )
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(HostFilter.entries) { item ->
                        val count = when (item) {
                            HostFilter.ALL -> scan.hosts.size
                            HostFilter.ALERTS -> scan.hosts.count { it.riskLevel != RiskLevel.SAFE }
                            HostFilter.NEW -> scan.hosts.count { it.isNewInScan }
                            HostFilter.TRUSTED -> scan.hosts.count { it.isTrusted }
                            HostFilter.OPEN_PORTS -> scan.hosts.count { it.openPorts.isNotEmpty() }
                            HostFilter.NET_IOT -> scan.hosts.count {
                                it.deviceType in setOf(
                                    DeviceType.ROUTER,
                                    DeviceType.CAMERA_IOT,
                                    DeviceType.SMART_HOME,
                                    DeviceType.TV_MEDIA,
                                    DeviceType.PRINTER
                                )
                            }
                        }
                        FilterChip(
                            selected = filter == item,
                            onClick = { viewModel.setHostFilter(item) },
                            label = { Text("${item.label} ($count)", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ArgosColors.AccentCyan.copy(alpha = 0.16f),
                                selectedLabelColor = ArgosColors.AccentCyan,
                                containerColor = ArgosColors.BgCard,
                                labelColor = ArgosColors.TextSecondary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = filter == item,
                                borderColor = ArgosColors.BorderSubtle,
                                selectedBorderColor = ArgosColors.AccentCyan.copy(alpha = 0.5f)
                            )
                        )
                    }
                }
            }

            items(filteredHosts, key = { it.ip }) { host ->
                HostCard(host = host, onClick = { viewModel.selectHost(host) })
            }
        } else if (!scan.isScanning) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ArgosEyeLogo(modifier = Modifier.size(44.dp))
                        Text(
                            text = "Argos pronto para mapear a rede",
                            color = ArgosColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Toque em \"Escanear Rede\" para descobrir dispositivos via ICMP, TCP, mDNS, SSDP/UPnP, NetBIOS, HTTP e TLS — com auditoria automática de segurança.",
                            color = ArgosColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }

    selectedHost?.let { host ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.selectHost(null) },
            sheetState = sheetState,
            containerColor = ArgosColors.BgSurface,
            contentColor = ArgosColors.TextPrimary
        ) {
            HostDetailSheet(
                host = host,
                onSaveOverride = { alias, trusted ->
                    viewModel.saveDeviceOverride(host, alias, trusted)
                    Toast.makeText(context, "Dispositivo salvo", Toast.LENGTH_SHORT).show()
                },
                onPortScan = { viewModel.openPortScanFor(host.ip) },
                onPing = { viewModel.openPingFor(host.ip) },
                onTraceroute = { viewModel.openTracerouteFor(host.ip) },
                onHttpAudit = { viewModel.openHttpAuditFor(host.ip) },
                onWol = { host.mac?.let { viewModel.openWolFor(it) } },
                onLookupMac = { host.mac?.let { viewModel.openMacLookupFor(it) } },
                onOmniHunter = { viewModel.openOmniHunterFor(host.hostname ?: host.ip) },
                onSaveCaseBackend = {
                    viewModel.syncSingleHostToBackend(host)
                    Toast.makeText(context, "Enviando host para o PostgreSQL do Argos...", Toast.LENGTH_SHORT).show()
                },
                onCopy = { text ->
                    copyText(context, text)
                    Toast.makeText(context, "Copiado: $text", Toast.LENGTH_SHORT).show()
                }
            )
        }
    }
}

@Composable
private fun SecurityScoreBanner(
    score: Int,
    highRiskCount: Int,
    mediumRiskCount: Int,
    onShare: () -> Unit,
    onSyncBackend: () -> Unit = {},
    syncStatus: String? = null
) {
    val scoreColor = when {
        score >= 85 -> ArgosColors.AccentEmerald
        score >= 60 -> ArgosColors.AccentAmber
        else -> ArgosColors.AccentRose
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
        border = BorderStroke(1.dp, scoreColor.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = scoreColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, scoreColor.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(text = "$score", color = scoreColor, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                            Text(text = "SCORE", color = scoreColor, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Column {
                        Text(
                            text = "Auditoria de Rede LAN",
                            color = ArgosColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                        Text(
                            text = when {
                                highRiskCount > 0 -> "$highRiskCount alerta(s) crítico(s) • $mediumRiskCount atenção"
                                mediumRiskCount > 0 -> "$mediumRiskCount ponto(s) de atenção encontrados"
                                else -> "Nenhuma porta crítica exposta"
                            },
                            color = if (highRiskCount > 0) ArgosColors.AccentRose else ArgosColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = ArgosColors.AccentIndigo.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, ArgosColors.AccentIndigo.copy(alpha = 0.5f)),
                        modifier = Modifier.clickable { onSyncBackend() }
                    ) {
                        Text(
                            text = "Salvar Caso",
                            color = ArgosColors.AccentCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                    IconButton(onClick = onShare) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Compartilhar relatório",
                            tint = ArgosColors.AccentCyan
                        )
                    }
                }
            }
            if (!syncStatus.isNullOrBlank()) {
                Text(
                    text = syncStatus,
                    color = ArgosColors.AccentCyan,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun WifiSummaryCard(
    wifi: WifiNetworkInfo,
    onRefresh: () -> Unit,
    onRequestPermission: () -> Unit,
    onAuditPublicIp: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
        border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (wifi.isWifi) ArgosColors.AccentCyan.copy(alpha = 0.14f)
                                else ArgosColors.AccentAmber.copy(alpha = 0.14f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (wifi.isConnected) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                            contentDescription = null,
                            tint = if (wifi.isWifi) ArgosColors.AccentCyan else ArgosColors.AccentAmber
                        )
                    }
                    Column {
                        Text(
                            text = wifi.ssid,
                            color = ArgosColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = listOfNotNull(
                            wifi.signalPercent?.let { "$it% (${wifi.rssiDbm} dBm)" },
                            wifi.linkSpeedMbps?.let { "$it Mbps" },
                            wifi.frequencyMhz?.let { if (it > 4900) "5 GHz" else "2.4 GHz" }
                        ).joinToString(" • ")
                        if (meta.isNotBlank()) {
                            Text(text = meta, color = ArgosColors.TextSecondary, fontSize = 11.sp)
                        }
                    }
                }

                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Atualizar rede",
                        tint = ArgosColors.TextSecondary
                    )
                }
            }

            if (wifi.needsLocationForSsid && !wifi.hasLocationPermission) {
                Surface(
                    color = ArgosColors.AccentAmber.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ArgosColors.AccentAmber.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onRequestPermission() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = ArgosColors.AccentAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Toque para liberar Localização/Wi-Fi e exibir SSID, BSSID e Canal Radar.",
                            color = ArgosColors.AccentAmber,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricBox("IP Local", wifi.localIp ?: "—", Modifier.weight(1f))
                MetricBox("Gateway", wifi.gatewayIp ?: "—", Modifier.weight(1f))
                MetricBox("Sub-rede", wifi.subnetCidr ?: "—", Modifier.weight(1f))
            }

            if (!wifi.publicIp.isNullOrBlank() || wifi.isFetchingPublicIp) {
                HorizontalDivider(color = ArgosColors.BorderSubtle)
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
                        Icon(
                            imageVector = Icons.Rounded.Public,
                            contentDescription = null,
                            tint = ArgosColors.AccentEmerald,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (wifi.publicIp != null) {
                                listOfNotNull(wifi.publicIp, wifi.publicIsp).joinToString(" • ")
                            } else {
                                "Consultando IP público..."
                            },
                            color = ArgosColors.TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = MonoFont,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    wifi.publicIp?.let { pubIp ->
                        Surface(
                            color = ArgosColors.AccentCyan.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, ArgosColors.AccentCyan.copy(alpha = 0.4f)),
                            modifier = Modifier.clickable { onAuditPublicIp(pubIp) }
                        ) {
                            Text(
                                text = "Shodan",
                                color = ArgosColors.AccentCyan,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricBox(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(ArgosColors.BgInput)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Text(text = label, color = ArgosColors.TextMuted, fontSize = 10.sp)
        Text(
            text = value,
            color = ArgosColors.TextPrimary,
            fontSize = 11.sp,
            fontFamily = MonoFont,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HostCard(host: DiscoveredHost, onClick: () -> Unit) {
    val (icon, tint) = deviceVisual(host.deviceType)
    val borderColor = when {
        host.riskLevel == RiskLevel.HIGH -> ArgosColors.AccentRose.copy(alpha = 0.55f)
        host.isNewInScan -> ArgosColors.AccentEmerald.copy(alpha = 0.45f)
        else -> ArgosColors.BorderSubtle
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(tint.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = host.displayName,
                            color = ArgosColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (host.isGateway) SmallBadge("GATEWAY", ArgosColors.AccentCyan)
                        if (host.isSelf) SmallBadge("ESTE APARELHO", ArgosColors.AccentIndigo)
                        if (host.isNewInScan) SmallBadge("NOVO", ArgosColors.AccentEmerald)
                        if (host.isTrusted) SmallBadge("CONFIÁVEL", ArgosColors.AccentEmerald)
                        if (host.riskLevel == RiskLevel.HIGH) SmallBadge("ALERTA", ArgosColors.AccentRose)
                        else if (host.riskLevel == RiskLevel.MEDIUM) SmallBadge("ATENÇÃO", ArgosColors.AccentAmber)
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = host.ip,
                            color = ArgosColors.AccentCyan,
                            fontSize = 12.sp,
                            fontFamily = MonoFont
                        )
                        host.mac?.let { mac ->
                            Text(
                                text = mac,
                                color = ArgosColors.TextMuted,
                                fontSize = 11.sp,
                                fontFamily = MonoFont
                            )
                        }
                    }
                }

                host.latencyMs?.let { ms ->
                    Surface(
                        color = ArgosColors.BgElevated,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "${"%.0f".format(ms)} ms",
                            color = ArgosColors.AccentEmerald,
                            fontSize = 11.sp,
                            fontFamily = MonoFont,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            val subInfo = listOfNotNull(
                host.vendor?.takeIf { it != host.displayName },
                host.httpServer?.let { "HTTP: $it" },
                host.ssdpModel,
                host.discoverySources.takeIf { it.isNotEmpty() }?.joinToString(" · ")
            ).joinToString(" • ")

            if (subInfo.isNotBlank()) {
                Text(
                    text = subInfo,
                    color = ArgosColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (host.openPorts.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    host.openPorts.take(8).forEach { port ->
                        Surface(
                            color = ArgosColors.BgInput,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, ArgosColors.BorderSubtle)
                        ) {
                            Text(
                                text = "$port",
                                color = ArgosColors.TextSecondary,
                                fontSize = 10.sp,
                                fontFamily = MonoFont,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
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
private fun HostDetailSheet(
    host: DiscoveredHost,
    onSaveOverride: (String, Boolean) -> Unit,
    onPortScan: () -> Unit,
    onPing: () -> Unit,
    onTraceroute: () -> Unit,
    onHttpAudit: () -> Unit,
    onWol: () -> Unit,
    onLookupMac: () -> Unit,
    onOmniHunter: () -> Unit = {},
    onSaveCaseBackend: () -> Unit = {},
    onCopy: (String) -> Unit
) {
    var aliasInput by remember(host.ip) { mutableStateOf(host.customName ?: "") }
    var trustedInput by remember(host.ip) { mutableStateOf(host.isTrusted) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = host.displayName, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(
                    text = "${host.ip} • ${host.deviceType.label}",
                    color = ArgosColors.AccentCyan,
                    fontSize = 13.sp,
                    fontFamily = MonoFont
                )
            }
            IconButton(onClick = { onCopy(host.ip) }) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copiar IP", tint = ArgosColors.TextSecondary)
            }
        }

        if (host.securityFindings.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                border = BorderStroke(
                    1.dp,
                    if (host.riskLevel == RiskLevel.HIGH) ArgosColors.AccentRose.copy(alpha = 0.6f)
                    else ArgosColors.AccentAmber.copy(alpha = 0.5f)
                ),
                shape = RoundedCornerShape(10.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Auditoria Automática de Segurança",
                        color = if (host.riskLevel == RiskLevel.HIGH) ArgosColors.AccentRose else ArgosColors.AccentAmber,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    host.securityFindings.forEach { finding ->
                        val fColor = if (finding.risk == RiskLevel.HIGH) ArgosColors.AccentRose else ArgosColors.AccentAmber
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                            SmallBadge("${finding.port}", fColor)
                            Column {
                                Text(text = finding.title, color = ArgosColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                Text(text = finding.detail, color = ArgosColors.TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = ArgosColors.BorderSubtle)

        DetailRow("Endereço IP", host.ip)
        host.mac?.let { DetailRow("Endereço MAC", it) }
        host.vendor?.let { DetailRow("Fabricante (OUI)", it) }
        if (host.isRandomizedMac) DetailRow("Privacidade MAC", "MAC Randomizado / Localmente Administrado")
        host.hostname?.let { DetailRow("Hostname / rDNS", it) }
        host.mdnsName?.let { DetailRow("mDNS / Bonjour", it) }
        host.netbiosName?.let { DetailRow("Nome NetBIOS", it) }
        host.httpTitle?.let { DetailRow("Título HTTP", it) }
        host.httpServer?.let { DetailRow("Servidor HTTP", it) }
        host.tlsCommonName?.let { DetailRow("Certificado TLS CN", it) }
        host.ssdpFriendlyName?.let { DetailRow("UPnP / SSDP Nome", it) }
        host.ssdpModel?.let { DetailRow("Modelo SSDP", it) }
        host.ssdpServer?.let { DetailRow("Assinatura SSDP", it) }
        host.onvifModel?.let { DetailRow("Câmera / NVR ONVIF", it) }
        host.snmpSysName?.let { DetailRow("SNMP sysName", it) }
        host.snmpSysDescr?.let { DetailRow("SNMP sysDescr", it) }
        if (host.discoverySources.isNotEmpty()) {
            DetailRow("Fontes", host.discoverySources.joinToString(", "))
        }
        if (host.openPorts.isNotEmpty()) {
            DetailRow(
                "Portas Abertas",
                host.openPorts.joinToString(", ") { p ->
                    val svc = PortScannerEngine.PORT_SERVICES[p]
                    if (svc != null) "$p ($svc)" else "$p"
                }
            )
        }

        HorizontalDivider(color = ArgosColors.BorderSubtle)

        // Apelido & Confiança persistidos localmente
        Text(text = "Identidade Local (Salva no Aparelho)", color = ArgosColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        ArgosInputField(
            value = aliasInput,
            onValueChange = { aliasInput = it },
            label = "Apelido personalizado",
            placeholder = "ex: Câmera Garagem, PC Escritório..."
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = ArgosColors.AccentEmerald, modifier = Modifier.size(16.dp))
                Text(text = "Marcar como confiável", fontSize = 13.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(
                    checked = trustedInput,
                    onCheckedChange = { trustedInput = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = ArgosColors.AccentEmerald)
                )
                OutlinedButton(onClick = { onSaveOverride(aliasInput, trustedInput) }) {
                    Text("Salvar", fontSize = 12.sp)
                }
            }
        }

        HorizontalDivider(color = ArgosColors.BorderSubtle)
        Text(text = "Ações Rápidas", color = ArgosColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onPortScan,
                colors = ButtonDefaults.buttonColors(containerColor = ArgosColors.AccentCyan, contentColor = Color(0xFF04101B))
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Port Scan")
            }
            Button(
                onClick = onOmniHunter,
                colors = ButtonDefaults.buttonColors(containerColor = ArgosColors.AccentIndigo, contentColor = Color.White)
            ) {
                Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Enviar p/ Servidor Argos")
            }
            OutlinedButton(onClick = onSaveCaseBackend) {
                Icon(Icons.Rounded.Dns, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Salvar Caso no Banco")
            }
            OutlinedButton(onClick = onPing) {
                Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Ping")
            }
            OutlinedButton(onClick = onTraceroute) {
                Icon(Icons.Rounded.Timeline, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Traceroute")
            }
            OutlinedButton(onClick = onHttpAudit) {
                Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("HTTP/TLS")
            }
            if (!host.mac.isNullOrBlank()) {
                OutlinedButton(onClick = onWol) {
                    Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Wake-on-LAN")
                }
                OutlinedButton(onClick = onLookupMac) {
                    Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Analisar MAC")
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text = label, color = ArgosColors.TextMuted, fontSize = 12.sp, modifier = Modifier.width(136.dp))
        Text(
            text = value,
            color = ArgosColors.TextPrimary,
            fontSize = 12.sp,
            fontFamily = MonoFont,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun SmallBadge(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(5.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f))
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

fun deviceVisual(type: DeviceType): Pair<ImageVector, Color> {
    return when (type) {
        DeviceType.ROUTER -> Icons.Rounded.Router to ArgosColors.AccentCyan
        DeviceType.PHONE -> Icons.Rounded.Smartphone to ArgosColors.AccentIndigo
        DeviceType.COMPUTER -> Icons.Rounded.Computer to ArgosColors.AccentBlue
        DeviceType.TV_MEDIA -> Icons.Rounded.Tv to ArgosColors.AccentPurple
        DeviceType.PRINTER -> Icons.Rounded.Print to ArgosColors.AccentAmber
        DeviceType.CAMERA_IOT -> Icons.Rounded.Videocam to ArgosColors.AccentRose
        DeviceType.SERVER_NAS -> Icons.Rounded.Dns to ArgosColors.AccentEmerald
        DeviceType.SMART_HOME -> Icons.Rounded.Lightbulb to ArgosColors.AccentAmber
        DeviceType.UNKNOWN -> Icons.Rounded.DevicesOther to ArgosColors.TextSecondary
    }
}

fun copyText(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText("argos", text))
}

fun shareTextReport(context: Context, report: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        putExtra(Intent.EXTRA_SUBJECT, "Relatório de Rede — Argos")
        putExtra(Intent.EXTRA_TEXT, report)
        type = "text/plain"
    }
    val chooser = Intent.createChooser(sendIntent, "Compartilhar Relatório Argos")
    context.startActivity(chooser)
}
