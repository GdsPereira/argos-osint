package com.argos.netlite.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argos.netlite.BuildConfig
import com.argos.netlite.model.PortScanPreset
import com.argos.netlite.ui.components.ArgosStatusPill
import com.argos.netlite.ui.theme.ArgosColors
import com.argos.netlite.ui.theme.MonoFont
import com.argos.netlite.viewmodel.ArgosViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: ArgosViewModel,
    onRequestWifiPermissions: () -> Unit
) {
    val wifi by viewModel.wifiInfo.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val backendStatus by viewModel.backendStatus.collectAsState()
    val serverKeys by viewModel.serverKeys.collectAsState()
    val isLoadingKeys by viewModel.isLoadingServerKeys.collectAsState()
    val context = LocalContext.current

    var serverUrlInput by remember(settings.serverUrl) { mutableStateOf(settings.serverUrl) }
    var apiTokenInput by remember(settings.apiToken) { mutableStateOf(settings.apiToken) }
    var cfClientIdInput by remember(settings.cfAccessClientId) { mutableStateOf(settings.cfAccessClientId) }
    var cfClientSecretInput by remember(settings.cfAccessClientSecret) { mutableStateOf(settings.cfAccessClientSecret) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ArgosColors.BgCanvas),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Conector Seguro Servidor Argos + Cloudflare Zero Trust
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                border = BorderStroke(1.dp, ArgosColors.AccentCyan.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Hub, contentDescription = null, tint = ArgosColors.AccentCyan, modifier = Modifier.size(18.dp))
                        Text(text = "Conector Servidor Argos (Cloudflare Zero Trust)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    Text(
                        text = "Conexão isolada via Cloudflare Tunnel + Access (Service Auth) e ARGOS_API_TOKEN com a sua VM OCI ARM.",
                        color = ArgosColors.TextSecondary,
                        fontSize = 11.sp
                    )

                    SettingsTextField(
                        value = serverUrlInput,
                        onValueChange = { serverUrlInput = it },
                        label = "URL do Servidor Argos (HTTPS / Cloudflare Tunnel)",
                        placeholder = "https://argos-api.gabesp.com.br"
                    )
                    SettingsTextField(
                        value = apiTokenInput,
                        onValueChange = { apiTokenInput = it },
                        label = "ARGOS_API_TOKEN (Bearer / X-API-Key)",
                        placeholder = "argos_...",
                        isSecret = true
                    )
                    SettingsTextField(
                        value = cfClientIdInput,
                        onValueChange = { cfClientIdInput = it },
                        label = "CF-Access-Client-Id (Cloudflare Zero Trust)",
                        placeholder = "xxxx.access"
                    )
                    SettingsTextField(
                        value = cfClientSecretInput,
                        onValueChange = { cfClientSecretInput = it },
                        label = "CF-Access-Client-Secret (Cloudflare Zero Trust)",
                        placeholder = "cfast_...",
                        isSecret = true
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                viewModel.updateBackendConnectionSettings(
                                    serverUrl = serverUrlInput,
                                    apiToken = apiTokenInput,
                                    cfClientId = cfClientIdInput,
                                    cfClientSecret = cfClientSecretInput
                                )
                                Toast.makeText(context, "Credenciais salvas no aparelho", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Salvar", fontSize = 12.sp)
                        }

                        Button(
                            onClick = {
                                viewModel.updateBackendConnectionSettings(
                                    serverUrl = serverUrlInput,
                                    apiToken = apiTokenInput,
                                    cfClientId = cfClientIdInput,
                                    cfClientSecret = cfClientSecretInput
                                )
                                viewModel.testBackendConnection()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ArgosColors.AccentCyan,
                                contentColor = Color(0xFF04101B)
                            ),
                            modifier = Modifier.weight(1.3f)
                        ) {
                            if (backendStatus.isChecking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color(0xFF04101B)
                                )
                            } else {
                                Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Testar Conexão", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }

                    if (backendStatus.isConnected || backendStatus.error != null) {
                        HorizontalDivider(color = ArgosColors.BorderSubtle)
                        if (backendStatus.isConnected) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = ArgosColors.AccentEmerald, modifier = Modifier.size(16.dp))
                                Text(
                                    text = backendStatus.message ?: "Conectado ao Servidor Argos",
                                    color = ArgosColors.AccentEmerald,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp
                                )
                            }
                            Text(
                                text = "Banco: ${backendStatus.dbEngine} (${if (backendStatus.dbConnected) "Online" else "Offline"}) • IA: ${backendStatus.aiProvider} (${backendStatus.aiModel}) • Auth Token: ${if (backendStatus.authEnabled) "Ativo" else "Aberto"}",
                                color = ArgosColors.TextSecondary,
                                fontSize = 11.sp,
                                fontFamily = MonoFont
                            )
                        } else if (backendStatus.error != null) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.Warning, contentDescription = null, tint = ArgosColors.AccentRose, modifier = Modifier.size(16.dp))
                                Text(
                                    text = backendStatus.error ?: "Erro de conexão",
                                    color = ArgosColors.AccentRose,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // 1B. Status das Chaves OSINT no Servidor (BYOK / .env)
        item {
            val activeKeysCount = serverKeys.count { it.configured }
            Card(
                colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Key, contentDescription = null, tint = ArgosColors.AccentEmerald, modifier = Modifier.size(18.dp))
                            Column {
                                Text(text = "Chaves OSINT no Servidor (.env)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(
                                    text = if (serverKeys.isNotEmpty()) "$activeKeysCount/${serverKeys.size} integrações ativas" else "Toque para consultar status",
                                    color = ArgosColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        IconButton(onClick = viewModel::loadServerKeys, enabled = !isLoadingKeys) {
                            if (isLoadingKeys) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ArgosColors.AccentCyan)
                            } else {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Atualizar chaves", tint = ArgosColors.AccentCyan)
                            }
                        }
                    }

                    if (serverKeys.isNotEmpty()) {
                        HorizontalDivider(color = ArgosColors.BorderSubtle)
                        serverKeys.forEach { keyItem ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = keyItem.keyName,
                                    color = ArgosColors.TextPrimary,
                                    fontSize = 11.sp,
                                    fontFamily = MonoFont
                                )
                                ArgosStatusPill(
                                    text = if (keyItem.configured) "ATIVA (${keyItem.maskedValue})" else "INATIVA",
                                    color = if (keyItem.configured) ArgosColors.AccentEmerald else ArgosColors.TextMuted
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Modo Sentinela em Background (WorkManager)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = ArgosColors.AccentEmerald, modifier = Modifier.size(18.dp))
                            Column {
                                Text(text = "Modo Sentinela em Background", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(
                                    text = "Varre o Wi-Fi periodicamente e alerta sobre novos dispositivos ou portas críticas",
                                    color = ArgosColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        Switch(
                            checked = settings.sentinelEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled) onRequestWifiPermissions()
                                viewModel.updateSentinelMode(enabled, settings.sentinelIntervalMinutes)
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = ArgosColors.AccentEmerald)
                        )
                    }

                    Text(text = "Intervalo do Sentinela (WorkManager)", color = ArgosColors.TextSecondary, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15 to "15 min", 30 to "30 min", 60 to "1 hora", 180 to "3 horas").forEach { (mins, label) ->
                            val selected = settings.sentinelIntervalMinutes == mins
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.updateSentinelMode(settings.sentinelEnabled, mins) },
                                label = { Text(label, fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ArgosColors.AccentEmerald.copy(alpha = 0.18f),
                                    selectedLabelColor = ArgosColors.AccentEmerald,
                                    containerColor = ArgosColors.BgElevated,
                                    labelColor = ArgosColors.TextSecondary
                                )
                            )
                        }
                    }
                }
            }
        }

        // 3. Permissões Wi-Fi / Localização / Notificação
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = "Permissões Wi-Fi / Localização & Alertas", fontWeight = FontWeight.Bold)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (wifi.hasLocationPermission) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = if (wifi.hasLocationPermission) ArgosColors.AccentEmerald else ArgosColors.AccentAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (wifi.hasLocationPermission) {
                                "Permissão concedida (SSID, BSSID, Radar Wi-Fi e Sentinela liberados)"
                            } else {
                                "Permissão pendente (Android oculta o SSID e canais Wi-Fi sem localização)"
                            },
                            color = ArgosColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    if (!wifi.hasLocationPermission) {
                        Button(
                            onClick = onRequestWifiPermissions,
                            colors = ButtonDefaults.buttonColors(containerColor = ArgosColors.AccentCyan, contentColor = Color(0xFF04101B))
                        ) {
                            Text("Conceder Permissão", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // 4. Ajustes de Varredura LAN (ICMP + TCP + ONVIF + SNMP + SSDP + mDNS)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(text = "Ajustes de Varredura Nativa", fontWeight = FontWeight.Bold)
                    Text(text = "Timeout de sonda TCP/UDP na LAN", color = ArgosColors.TextSecondary, fontSize = 12.sp)

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(150 to "Rápido (150ms)", 260 to "Equilibrado (260ms)", 450 to "Profundo (450ms)").forEach { (ms, label) ->
                            val selected = settings.probeTimeoutMs == ms
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.updateProbeTimeout(ms) },
                                label = { Text(label, fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ArgosColors.AccentCyan.copy(alpha = 0.16f),
                                    selectedLabelColor = ArgosColors.AccentCyan,
                                    containerColor = ArgosColors.BgElevated,
                                    labelColor = ArgosColors.TextSecondary
                                )
                            )
                        }
                    }

                    Text(text = "Preset padrão do Port Scanner", color = ArgosColors.TextSecondary, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(PortScanPreset.TOP_25, PortScanPreset.TOP_100, PortScanPreset.WEB_REMOTE).forEach { preset ->
                            val selected = settings.defaultPortPreset == preset
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.updateDefaultPreset(preset) },
                                label = { Text(preset.label, fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ArgosColors.AccentIndigo.copy(alpha = 0.2f),
                                    selectedLabelColor = ArgosColors.AccentCyan,
                                    containerColor = ArgosColors.BgElevated,
                                    labelColor = ArgosColors.TextSecondary
                                )
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "Consultar IP Público e ISP", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                            Text(text = "Exibe IP externo e operadora na aba Rede", color = ArgosColors.TextMuted, fontSize = 11.sp)
                        }
                        Switch(
                            checked = settings.autoFetchPublicIp,
                            onCheckedChange = viewModel::updateAutoPublicIp,
                            colors = SwitchDefaults.colors(checkedTrackColor = ArgosColors.AccentCyan)
                        )
                    }
                }
            }
        }

        // 5. Nota Técnica
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Security, contentDescription = null, tint = ArgosColors.AccentCyan, modifier = Modifier.size(16.dp))
                        Text(text = "Motor Híbrido Argos v${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Text(
                        text = "Descoberta LAN multi-protocolo (ICMP, TCP, mDNS/Bonjour, SSDP/UPnP, NetBIOS NBSTAT, ONVIF WS-Discovery UDP/3702, SNMPv2c UDP/161, HTTP Titles e TLS CN) combinada com ponte Zero-Trust via Cloudflare Access para Omni-Hunter, Share-to-Forensics e Dossiê IA.",
                        color = ArgosColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    isSecret: Boolean = false
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = label, color = ArgosColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text(placeholder, color = ArgosColors.TextMuted, fontSize = 12.sp) },
            singleLine = true,
            visualTransformation = if (isSecret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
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
}
