package com.argos.netlite.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argos.netlite.data.ScanHistoryStore
import com.argos.netlite.ui.theme.ArgosColors
import com.argos.netlite.ui.theme.MonoFont
import com.argos.netlite.viewmodel.ArgosViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen(viewModel: ArgosViewModel) {
    val history by viewModel.scanHistory.collectAsState()
    val diffReport by viewModel.diffReport.collectAsState()
    var expandedId by remember { mutableStateOf<String?>(null) }
    var selectedForDiffId by remember { mutableStateOf<String?>(null) }
    val formatter = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ArgosColors.BgCanvas),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Histórico de Varreduras (${history.size})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = ArgosColors.TextPrimary
                    )
                    if (history.size >= 2) {
                        Text(
                            text = if (selectedForDiffId == null) "Dica: toque no ícone ⇄ em duas capturas para comparar (Diff)"
                            else "Selecione a 2ª captura para gerar o Comparativo (Diff)",
                            color = ArgosColors.AccentCyan,
                            fontSize = 11.sp
                        )
                    }
                }
                if (history.isNotEmpty()) {
                    TextButton(onClick = viewModel::clearHistory) {
                        Text("Limpar tudo", color = ArgosColors.AccentRose, fontSize = 12.sp)
                    }
                }
            }
        }

        diffReport?.let { diff ->
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.AccentCyan.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Comparativo (Diff): ${diff.targetRecord.ssid}",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = ArgosColors.AccentCyan
                            )
                            TextButton(onClick = {
                                selectedForDiffId = null
                                viewModel.clearHistoryDiff()
                            }) {
                                Text("Fechar Diff", color = ArgosColors.TextSecondary, fontSize = 11.sp)
                            }
                        }

                        Text(
                            text = "Base: ${formatter.format(Date(diff.baseRecord.timestampMs))} (${diff.baseRecord.hostCount} hosts) → Alvo: ${formatter.format(Date(diff.targetRecord.timestampMs))} (${diff.targetRecord.hostCount} hosts)",
                            color = ArgosColors.TextSecondary,
                            fontSize = 11.sp
                        )

                        HorizontalDivider(color = ArgosColors.BorderSubtle)

                        if (diff.addedHosts.isEmpty() && diff.removedHosts.isEmpty() && diff.portChangedHosts.isEmpty()) {
                            Text(
                                text = "Nenhuma alteração de dispositivos ou portas entre as duas capturas.",
                                color = ArgosColors.AccentEmerald,
                                fontSize = 12.sp
                            )
                        } else {
                            if (diff.addedHosts.isNotEmpty()) {
                                Text(text = "+ Entraram na rede (${diff.addedHosts.size}):", color = ArgosColors.AccentEmerald, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                diff.addedHosts.forEach { h ->
                                    Text(text = "  + ${h.ip} (${h.displayName}) ${h.mac ?: ""}", color = ArgosColors.TextPrimary, fontSize = 11.sp, fontFamily = MonoFont)
                                }
                            }
                            if (diff.removedHosts.isNotEmpty()) {
                                Text(text = "- Saíram da rede (${diff.removedHosts.size}):", color = ArgosColors.AccentRose, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                diff.removedHosts.forEach { h ->
                                    Text(text = "  - ${h.ip} (${h.displayName}) ${h.mac ?: ""}", color = ArgosColors.TextSecondary, fontSize = 11.sp, fontFamily = MonoFont)
                                }
                            }
                            if (diff.portChangedHosts.isNotEmpty()) {
                                Text(text = "Δ Mudança de Portas (${diff.portChangedHosts.size}):", color = ArgosColors.AccentAmber, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                diff.portChangedHosts.forEach { (h, oldP, newP) ->
                                    Text(
                                        text = "  ~ ${h.ip} (${h.displayName}): [${oldP.joinToString(",")}] → [${newP.joinToString(",")}]",
                                        color = ArgosColors.AccentAmber,
                                        fontSize = 11.sp,
                                        fontFamily = MonoFont
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (history.isEmpty()) {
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
                        Icon(Icons.Rounded.History, contentDescription = null, tint = ArgosColors.AccentCyan, modifier = Modifier.size(34.dp))
                        Text("Nenhuma varredura salva ainda", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Cada scan de rede concluído (ou executado pelo Sentinela em background) é salvo aqui para auditoria e Diff.",
                            color = ArgosColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        } else {
            items(history, key = { it.id }) { record ->
                val expanded = expandedId == record.id
                val isSelectedForDiff = selectedForDiffId == record.id
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expandedId = if (expanded) null else record.id },
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(
                        1.dp,
                        if (isSelectedForDiff) ArgosColors.AccentCyan else ArgosColors.BorderSubtle
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(text = record.ssid, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    SmallBadge(
                                        text = "${record.securityScore}/100",
                                        color = if (record.securityScore >= 85) ArgosColors.AccentEmerald else ArgosColors.AccentAmber
                                    )
                                    if (record.newDevicesCount > 0) {
                                        SmallBadge("+${record.newDevicesCount} NOVO(S)", ArgosColors.AccentEmerald)
                                    }
                                }
                                Text(
                                    text = "${formatter.format(Date(record.timestampMs))} • ${record.subnetCidr} • ${record.hostCount} hosts",
                                    color = ArgosColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (history.size >= 2) {
                                    IconButton(
                                        onClick = {
                                            val firstId = selectedForDiffId
                                            if (firstId == null) {
                                                selectedForDiffId = record.id
                                            } else if (firstId == record.id) {
                                                selectedForDiffId = null
                                            } else {
                                                val firstRec = history.firstOrNull { it.id == firstId }
                                                if (firstRec != null) {
                                                    val (older, newer) = if (firstRec.timestampMs <= record.timestampMs) {
                                                        firstRec to record
                                                    } else {
                                                        record to firstRec
                                                    }
                                                    viewModel.computeHistoryDiff(older, newer)
                                                }
                                                selectedForDiffId = null
                                            }
                                        }
                                    ) {
                                        Icon(
                                            Icons.Rounded.CompareArrows,
                                            contentDescription = "Comparar Diff",
                                            tint = if (isSelectedForDiff) ArgosColors.AccentEmerald else ArgosColors.AccentCyan,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        shareTextReport(context, viewModel.buildShareReportForRecord(record))
                                    }
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = "Compartilhar", tint = ArgosColors.AccentCyan, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { viewModel.deleteHistoryRecord(record.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Remover", tint = ArgosColors.TextMuted, modifier = Modifier.size(18.dp))
                                }
                                Icon(
                                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = ArgosColors.TextSecondary
                                )
                            }
                        }

                        if (expanded) {
                            HorizontalDivider(color = ArgosColors.BorderSubtle)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        shareTextReport(context, ScanHistoryStore.formatScanJson(record))
                                    }
                                ) {
                                    Text("Exportar JSON", fontSize = 11.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        shareTextReport(context, ScanHistoryStore.formatScanCsv(record))
                                    }
                                ) {
                                    Text("Exportar CSV", fontSize = 11.sp)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            record.hosts.forEach { host ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${host.ip}  ${host.displayName}",
                                        color = ArgosColors.TextPrimary,
                                        fontSize = 12.sp,
                                        fontFamily = MonoFont,
                                        modifier = Modifier.weight(1f)
                                    )
                                    host.mac?.let {
                                        Text(text = it, color = ArgosColors.TextMuted, fontSize = 11.sp, fontFamily = MonoFont)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
