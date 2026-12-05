package com.argos.netlite.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Share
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argos.netlite.data.ScanHistoryStore
import com.argos.netlite.model.SavedScanRecord
import com.argos.netlite.model.ScanDiffReport
import com.argos.netlite.ui.components.ArgosBentoMetric
import com.argos.netlite.ui.components.ArgosGlassCard
import com.argos.netlite.ui.components.ArgosStatusPill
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
    var diffMode by remember { mutableStateOf(false) }
    var firstDiffId by remember { mutableStateOf<String?>(null) }

    val dateFormatter = remember { SimpleDateFormat("dd/MM/yy • HH:mm", Locale.getDefault()) }
    val context = LocalContext.current

    fun handleDiffPick(record: SavedScanRecord) {
        val currentFirst = firstDiffId
        if (currentFirst == null) {
            firstDiffId = record.id
        } else if (currentFirst == record.id) {
            firstDiffId = null
        } else {
            val firstRec = history.firstOrNull { it.id == currentFirst }
            if (firstRec != null) {
                val (older, newer) = if (firstRec.timestampMs <= record.timestampMs) {
                    firstRec to record
                } else {
                    record to firstRec
                }
                viewModel.computeHistoryDiff(older, newer)
            }
            firstDiffId = null
            diffMode = false
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ArgosColors.BgCanvas),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Cabeçalho limpo + ações
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Histórico de Varreduras",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = ArgosColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${history.size} captura(s) local(is) salva(s)",
                            color = ArgosColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (history.size >= 2) {
                            OutlinedButton(
                                onClick = {
                                    diffMode = !diffMode
                                    if (!diffMode) firstDiffId = null
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (diffMode) ArgosColors.AccentCyan else ArgosColors.BorderDefault
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.CompareArrows,
                                    contentDescription = null,
                                    tint = if (diffMode) ArgosColors.AccentCyan else ArgosColors.TextSecondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (diffMode) "Cancelar" else "Comparar",
                                    fontSize = 11.sp,
                                    color = if (diffMode) ArgosColors.AccentCyan else ArgosColors.TextPrimary
                                )
                            }
                        }
                        if (history.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    diffMode = false
                                    firstDiffId = null
                                    viewModel.clearHistoryDiff()
                                    viewModel.clearHistory()
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "Limpar histórico",
                                    tint = ArgosColors.AccentRose,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                if (history.isNotEmpty()) {
                    val avgHosts = history.map { it.hostCount }.average().toInt()
                    val latestScore = history.first().securityScore
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ArgosBentoMetric(
                            label = "Capturas",
                            value = history.size.toString(),
                            accent = ArgosColors.AccentCyan,
                            modifier = Modifier.weight(1f)
                        )
                        ArgosBentoMetric(
                            label = "Média Hosts",
                            value = avgHosts.toString(),
                            accent = ArgosColors.AccentIndigo,
                            modifier = Modifier.weight(1f)
                        )
                        ArgosBentoMetric(
                            label = "Últ. Score",
                            value = "$latestScore/100",
                            accent = if (latestScore >= 85) ArgosColors.AccentEmerald else ArgosColors.AccentAmber,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (diffMode) {
                    ArgosGlassCard(borderColor = ArgosColors.AccentCyan.copy(alpha = 0.65f)) {
                        Text(
                            text = if (firstDiffId == null) {
                                "Modo Comparar (Diff): toque na 1ª captura abaixo."
                            } else {
                                "1ª captura selecionada. Agora toque na 2ª captura para gerar o Diff."
                            },
                            color = ArgosColors.AccentCyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        // Card de Comparativo (Diff)
        diffReport?.let { diff ->
            item {
                HistoryDiffCard(
                    diff = diff,
                    dateFormatter = dateFormatter,
                    onClose = {
                        firstDiffId = null
                        diffMode = false
                        viewModel.clearHistoryDiff()
                    }
                )
            }
        }

        // Estado vazio
        if (history.isEmpty()) {
            item {
                ArgosGlassCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.History,
                            contentDescription = null,
                            tint = ArgosColors.AccentCyan,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "Nenhuma varredura salva ainda",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = ArgosColors.TextPrimary
                        )
                        Text(
                            text = "Cada scan concluído na aba Rede (ou pelo Modo Sentinela) aparece aqui para auditoria, exportação e Diff.",
                            color = ArgosColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        } else {
            items(history, key = { it.id }) { record ->
                val expanded = expandedId == record.id
                val isFirstSelected = firstDiffId == record.id
                val scoreColor = when {
                    record.securityScore >= 85 -> ArgosColors.AccentEmerald
                    record.securityScore >= 60 -> ArgosColors.AccentAmber
                    else -> ArgosColors.AccentRose
                }

                ArgosGlassCard(
                    borderColor = when {
                        isFirstSelected -> ArgosColors.AccentCyan
                        diffMode -> ArgosColors.AccentCyan.copy(alpha = 0.35f)
                        else -> ArgosColors.BorderSubtle
                    },
                    onClick = {
                        if (diffMode) {
                            handleDiffPick(record)
                        } else {
                            expandedId = if (expanded) null else record.id
                        }
                    }
                ) {
                    // Linha 1: SSID + Score + Expand
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = record.ssid.ifBlank { "Rede Local" },
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = ArgosColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        ArgosStatusPill(
                            text = "${record.securityScore}/100",
                            color = scoreColor
                        )
                        if (!diffMode) {
                            Icon(
                                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = ArgosColors.TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Linha 2: Data, Sub-rede e Chips de contagem
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = dateFormatter.format(Date(record.timestampMs)),
                            color = ArgosColors.TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = MonoFont
                        )
                        Text(
                            text = "• ${record.subnetCidr} • ${record.hostCount} hosts",
                            color = ArgosColors.TextMuted,
                            fontSize = 11.sp,
                            fontFamily = MonoFont
                        )
                        if (record.newDevicesCount > 0) {
                            ArgosStatusPill(
                                text = "+${record.newDevicesCount} novo(s)",
                                color = ArgosColors.AccentEmerald
                            )
                        }
                        if (isFirstSelected) {
                            ArgosStatusPill(
                                text = "SELECIONADA #1",
                                color = ArgosColors.AccentCyan
                            )
                        }
                    }

                    // Linha 3: Barra de ações espaçada (sem amontoar ícones)
                    if (!diffMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    shareTextReport(context, viewModel.buildShareReportForRecord(record))
                                },
                                border = BorderStroke(1.dp, ArgosColors.BorderDefault),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, tint = ArgosColors.AccentCyan, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Compartilhar", fontSize = 11.sp, color = ArgosColors.TextPrimary, maxLines = 1)
                            }

                            if (history.size >= 2) {
                                OutlinedButton(
                                    onClick = {
                                        diffMode = true
                                        firstDiffId = record.id
                                    },
                                    border = BorderStroke(1.dp, ArgosColors.AccentCyan.copy(alpha = 0.5f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.CompareArrows, contentDescription = null, tint = ArgosColors.AccentCyan, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Diff", fontSize = 11.sp, color = ArgosColors.AccentCyan, maxLines = 1)
                                }
                            }

                            IconButton(
                                onClick = { viewModel.deleteHistoryRecord(record.id) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "Excluir registro",
                                    tint = ArgosColors.TextMuted,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }

                    // Detalhes expandidos
                    if (expanded && !diffMode) {
                        HorizontalDivider(color = ArgosColors.BorderSubtle)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { shareTextReport(context, ScanHistoryStore.formatScanJson(record)) },
                                border = BorderStroke(1.dp, ArgosColors.BorderDefault),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Exportar JSON", fontSize = 11.sp, color = ArgosColors.AccentCyan)
                            }
                            OutlinedButton(
                                onClick = { shareTextReport(context, ScanHistoryStore.formatScanCsv(record)) },
                                border = BorderStroke(1.dp, ArgosColors.BorderDefault),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Exportar CSV", fontSize = 11.sp, color = ArgosColors.AccentCyan)
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            record.hosts.forEach { host ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(ArgosColors.BgInput, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = host.displayName,
                                            color = ArgosColors.TextPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = host.ip,
                                            color = ArgosColors.AccentCyan,
                                            fontSize = 11.sp,
                                            fontFamily = MonoFont
                                        )
                                    }
                                    val subLine = listOfNotNull(
                                        host.mac,
                                        host.vendor,
                                        host.openPorts.takeIf { it.isNotEmpty() }?.let { "Portas: ${it.joinToString(",")}" }
                                    ).joinToString(" • ")
                                    if (subLine.isNotBlank()) {
                                        Text(
                                            text = subLine,
                                            color = ArgosColors.TextMuted,
                                            fontSize = 10.sp,
                                            fontFamily = MonoFont,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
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

@Composable
private fun HistoryDiffCard(
    diff: ScanDiffReport,
    dateFormatter: SimpleDateFormat,
    onClose: () -> Unit
) {
    ArgosGlassCard(borderColor = ArgosColors.AccentCyan.copy(alpha = 0.65f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Comparativo (Diff): ${diff.targetRecord.ssid}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = ArgosColors.AccentCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${dateFormatter.format(Date(diff.baseRecord.timestampMs))} → ${dateFormatter.format(Date(diff.targetRecord.timestampMs))}",
                    color = ArgosColors.TextSecondary,
                    fontSize = 11.sp,
                    fontFamily = MonoFont
                )
            }
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Fechar Diff", tint = ArgosColors.TextSecondary, modifier = Modifier.size(18.dp))
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ArgosStatusPill("+${diff.addedHosts.size} entraram", ArgosColors.AccentEmerald)
            ArgosStatusPill("-${diff.removedHosts.size} saíram", ArgosColors.AccentRose)
            ArgosStatusPill("~${diff.portChangedHosts.size} portas", ArgosColors.AccentAmber)
        }

        HorizontalDivider(color = ArgosColors.BorderSubtle)

        if (diff.addedHosts.isEmpty() && diff.removedHosts.isEmpty() && diff.portChangedHosts.isEmpty()) {
            Text(
                text = "Nenhuma alteração de dispositivos ou portas entre as duas capturas.",
                color = ArgosColors.AccentEmerald,
                fontSize = 12.sp
            )
        } else {
            if (diff.addedHosts.isNotEmpty()) {
                Text("Novos dispositivos:", color = ArgosColors.AccentEmerald, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                diff.addedHosts.forEach { h ->
                    Text(
                        text = "+ ${h.ip} • ${h.displayName}",
                        color = ArgosColors.TextPrimary,
                        fontSize = 11.sp,
                        fontFamily = MonoFont,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (diff.removedHosts.isNotEmpty()) {
                Text("Saíram da rede:", color = ArgosColors.AccentRose, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                diff.removedHosts.forEach { h ->
                    Text(
                        text = "- ${h.ip} • ${h.displayName}",
                        color = ArgosColors.TextSecondary,
                        fontSize = 11.sp,
                        fontFamily = MonoFont,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (diff.portChangedHosts.isNotEmpty()) {
                Text("Mudança de portas:", color = ArgosColors.AccentAmber, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                diff.portChangedHosts.forEach { (h, oldP, newP) ->
                    Text(
                        text = "~ ${h.ip}: [${oldP.joinToString(",")}] → [${newP.joinToString(",")}]",
                        color = ArgosColors.AccentAmber,
                        fontSize = 11.sp,
                        fontFamily = MonoFont,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
