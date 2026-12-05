package com.argos.netlite.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Visibility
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argos.netlite.model.ConsolidatedAiReport
import com.argos.netlite.model.MobileCaseDetail
import com.argos.netlite.model.QuickOsintTool
import com.argos.netlite.ui.components.AnonMediaPayload
import com.argos.netlite.ui.components.ArgosAnonymousMediaDialog
import com.argos.netlite.ui.components.ArgosBentoMetric
import com.argos.netlite.ui.components.ArgosEntityGraphCanvas
import com.argos.netlite.ui.components.ArgosGlassCard
import com.argos.netlite.ui.components.ArgosGradientButton
import com.argos.netlite.ui.components.ArgosProxiedImage
import com.argos.netlite.ui.components.ArgosSegmentedControl
import com.argos.netlite.ui.components.ArgosStatusPill
import com.argos.netlite.ui.theme.ArgosBrushes
import com.argos.netlite.ui.theme.ArgosColors
import com.argos.netlite.ui.theme.MonoFont
import com.argos.netlite.viewmodel.ArgosViewModel
import com.argos.netlite.viewmodel.IntelSubTab
import java.util.Locale

@Composable
fun IntelScreen(viewModel: ArgosViewModel) {
    val activeSubTab by viewModel.activeIntelSubTab.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
    ) {
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(IntelSubTab.entries) { subTab ->
                val isSelected = subTab == activeSubTab
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) ArgosColors.BgElevated else ArgosColors.BgSurface
                        )
                        .border(
                            width = 1.dp,
                            color = if (isSelected) ArgosColors.AccentEmerald.copy(alpha = 0.55f) else ArgosColors.BorderSubtle,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { viewModel.selectIntelSubTab(subTab) }
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = subTab.label,
                        color = if (isSelected) ArgosColors.TextPrimary else ArgosColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        HorizontalDivider(color = ArgosColors.BorderSubtle)

        AnimatedContent(
            targetState = activeSubTab,
            transitionSpec = {
                fadeIn(animationSpec = tween(160)) togetherWith fadeOut(animationSpec = tween(120))
            },
            label = "intel_subtab"
        ) { currentSubTab ->
            when (currentSubTab) {
                IntelSubTab.CASES -> CasesPanel(viewModel)
                IntelSubTab.INSTAGRAM -> InstagramPanel(viewModel)
                IntelSubTab.MULTI -> MultiSearchPanel(viewModel)
                IntelSubTab.OMNI -> OmniConsolidatedPanel(viewModel)
                IntelSubTab.LAB -> OsintLabPanel(viewModel)
            }
        }
    }
}

@Composable
private fun CasesPanel(viewModel: ArgosViewModel) {
    val selectedCase by viewModel.selectedCase.collectAsState()
    val isLoadingDetail by viewModel.isLoadingCaseDetail.collectAsState()

    if (isLoadingDetail) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = ArgosColors.AccentCyan)
        }
        return
    }

    val detail = selectedCase
    if (detail != null) {
        CaseDetailView(viewModel = viewModel, detail = detail)
        return
    }

    val query by viewModel.caseSearchQuery.collectAsState()
    val cases by viewModel.cases.collectAsState()
    val isLoading by viewModel.isLoadingCases.collectAsState()
    val actionMessage by viewModel.caseActionMessage.collectAsState()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ArgosGlassCard(accentBrush = ArgosBrushes.BrandAccent) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Casos & Investigações", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(
                            "Sincronizado com o PostgreSQL do servidor Argos.",
                            color = ArgosColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    IconButton(onClick = { viewModel.loadCases() }, enabled = !isLoading) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Atualizar", tint = ArgosColors.AccentCyan)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        ArgosInputField(
                            value = query,
                            onValueChange = viewModel::onCaseSearchQueryChange,
                            label = "Filtrar casos",
                            placeholder = "alvo, domínio, @user..."
                        )
                    }
                    Button(
                        onClick = { viewModel.loadCases() },
                        enabled = !isLoading,
                        modifier = Modifier.height(52.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ArgosColors.AccentCyan,
                            contentColor = Color(0xFF04101B)
                        )
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = "Buscar", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        actionMessage?.let { msg ->
            item {
                Text(text = msg, color = ArgosColors.AccentAmber, fontSize = 12.sp, fontFamily = MonoFont)
            }
        }

        if (isLoading) {
            items(3) {
                CaseSkeletonCard()
            }
        } else if (cases.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = ArgosColors.TextMuted, modifier = Modifier.size(32.dp))
                        Text("Nenhum caso encontrado", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(
                            "Execute uma busca no Omni-IA ou verifique a URL/Token em Ajustes.",
                            color = ArgosColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        } else {
            items(cases, key = { it.id }) { item ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.openCase(item.id) }
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.title,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            IntelBadge(item.riskLevel, riskColor(item.riskLevel))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IntelBadge(item.entityType.uppercase(), ArgosColors.AccentCyan)
                            if (item.hasAiReport) {
                                IntelBadge("IA CONSOLIDADA", ArgosColors.AccentEmerald)
                            }
                            Text(
                                text = "${item.nodesCount} nós • ${item.edgesCount} vínculos",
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CaseDetailView(viewModel: ArgosViewModel, detail: MobileCaseDetail) {
    val context = LocalContext.current
    val isConsolidating by viewModel.isConsolidatingCase.collectAsState()
    val actionMessage by viewModel.caseActionMessage.collectAsState()
    val caseGraph by viewModel.caseGraph.collectAsState()
    val isLoadingGraph by viewModel.isLoadingCaseGraph.collectAsState()

    var notesText by remember(detail.id, detail.analystNotes) { mutableStateOf(detail.analystNotes) }
    var newPivot by remember(detail.id) { mutableStateOf("") }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { viewModel.closeCaseDetail() },
                    border = BorderStroke(1.dp, ArgosColors.BorderDefault)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Casos", fontSize = 12.sp)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(
                        onClick = {
                            viewModel.exportSelectedCaseReport(detail.id) { markdown ->
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "Argos Dossiê — ${detail.title}")
                                    putExtra(Intent.EXTRA_TEXT, markdown)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Compartilhar Relatório Argos"))
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = "Compartilhar", tint = ArgosColors.AccentCyan)
                    }
                    IconButton(onClick = { viewModel.deleteSelectedCase(detail.id) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Excluir", tint = ArgosColors.AccentRose)
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                border = BorderStroke(1.dp, ArgosColors.AccentCyan.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(detail.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        IntelBadge(detail.entityType.uppercase(), ArgosColors.AccentCyan)
                    }

                    Text(
                        text = "ID: ${detail.id} • Grafo: ${detail.nodesCount} nós / ${detail.edgesCount} arestas",
                        color = ArgosColors.TextSecondary,
                        fontSize = 11.sp,
                        fontFamily = MonoFont
                    )
                    detail.sha256Hash?.let { sha ->
                        Text(
                            text = "SHA-256: ${sha.take(24)}...",
                            color = ArgosColors.AccentEmerald,
                            fontSize = 11.sp,
                            fontFamily = MonoFont
                        )
                    }

                    if (detail.summaryLines.isNotEmpty()) {
                        HorizontalDivider(color = ArgosColors.BorderSubtle)
                        detail.summaryLines.forEach { line ->
                            Text(text = line, color = ArgosColors.TextPrimary, fontSize = 12.sp, fontFamily = MonoFont)
                        }
                    }

                    if (detail.pivotsTrail.isNotEmpty()) {
                        HorizontalDivider(color = ArgosColors.BorderSubtle)
                        Text("Trilha de Pivôs", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = ArgosColors.TextSecondary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            detail.pivotsTrail.forEach { pivot ->
                                IntelBadge(pivot, ArgosColors.AccentIndigo)
                            }
                        }
                    }
                }
            }
        }

        item {
            ArgosGradientButton(
                text = if (isConsolidating) "Consolidando com IA..." else if (detail.aiReport != null) "Re-consolidar Relatório por IA" else "Consolidar Relatório por IA",
                onClick = { viewModel.consolidateSelectedCase() },
                icon = Icons.Rounded.AutoAwesome,
                isLoading = isConsolidating
            )
        }

        actionMessage?.let { msg ->
            item {
                Text(text = msg, color = ArgosColors.AccentAmber, fontSize = 12.sp, fontFamily = MonoFont)
            }
        }

        detail.aiReport?.let { ai ->
            item { ConsolidatedAiCard(ai) }
        }

        if (detail.topFindings.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Principais Achados", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        HorizontalDivider(color = ArgosColors.BorderSubtle)
                        detail.topFindings.forEach { f ->
                            Text(text = "• $f", color = ArgosColors.TextPrimary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        if (detail.iocsSummary.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("IOCs Extraídos", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        HorizontalDivider(color = ArgosColors.BorderSubtle)
                        detail.iocsSummary.forEach { ioc ->
                            Text(text = "• $ioc", color = ArgosColors.AccentCyan, fontSize = 11.sp, fontFamily = MonoFont)
                        }
                    }
                }
            }
        }

        item {
            ArgosGlassCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Grafo de Vínculos", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        IconButton(onClick = { viewModel.loadCaseGraph(detail.id) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Recarregar grafo", tint = ArgosColors.AccentCyan, modifier = Modifier.size(18.dp))
                        }
                    }
                    when {
                        isLoadingGraph -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 18.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = ArgosColors.AccentCyan, strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp))
                                Text("Mapeando nós e vínculos...", color = ArgosColors.TextSecondary, fontSize = 12.sp)
                            }
                        }
                        caseGraph != null && caseGraph!!.nodes.isNotEmpty() -> {
                            ArgosEntityGraphCanvas(
                                graph = caseGraph!!,
                                onPivotEntity = { entity -> viewModel.openOmniHunterFor(entity) }
                            )
                        }
                        else -> {
                            Text(
                                text = "Nenhum nó de relacionamento disponível para este caso.",
                                color = ArgosColors.TextMuted,
                                fontSize = 12.sp
                            )
                        }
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
                    Text("Notas do Analista & Pivô", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    OutlinedTextField(
                        value = notesText,
                        onValueChange = { notesText = it },
                        label = { Text("Anotações investigativas", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ArgosColors.AccentCyan,
                            unfocusedBorderColor = ArgosColors.BorderDefault,
                            focusedContainerColor = ArgosColors.BgInput,
                            unfocusedContainerColor = ArgosColors.BgInput,
                            focusedTextColor = ArgosColors.TextPrimary,
                            unfocusedTextColor = ArgosColors.TextPrimary
                        )
                    )
                    ArgosInputField(
                        value = newPivot,
                        onValueChange = { newPivot = it },
                        label = "Adicionar Pivô (opcional)",
                        placeholder = "ex: IP, @handle ou domínio relacionado"
                    )
                    Button(
                        onClick = {
                            viewModel.saveCaseNotes(detail.id, notesText, newPivot.ifBlank { null })
                            newPivot = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ArgosColors.AccentEmerald, contentColor = Color(0xFF021A12))
                    ) {
                        Text("Salvar Notas no Servidor", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsolidatedAiCard(report: ConsolidatedAiReport) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
        border = BorderStroke(1.dp, riskColor(report.riskLevel).copy(alpha = 0.65f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Relatório Consolidado por IA", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                IntelBadge("${report.riskLevel} • ${report.riskScore}/100", riskColor(report.riskLevel))
            }

            Text(
                text = "Confiança: ${report.confidence}",
                color = ArgosColors.TextMuted,
                fontSize = 11.sp,
                fontFamily = MonoFont
            )
            HorizontalDivider(color = ArgosColors.BorderSubtle)
            Text(text = report.executiveSummary, color = ArgosColors.TextPrimary, fontSize = 12.sp)

            if (report.keyFindings.isNotEmpty()) {
                HorizontalDivider(color = ArgosColors.BorderSubtle)
                Text("Achados Críticos", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = ArgosColors.AccentCyan)
                report.keyFindings.forEach { kf ->
                    Text(text = "• $kf", color = ArgosColors.TextPrimary, fontSize = 12.sp)
                }
            }

            if (report.iocs.isNotEmpty()) {
                HorizontalDivider(color = ArgosColors.BorderSubtle)
                Text("IOCs Mapeados", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = ArgosColors.AccentAmber)
                report.iocs.forEach { ioc ->
                    Text(text = "• $ioc", color = ArgosColors.TextSecondary, fontSize = 11.sp, fontFamily = MonoFont)
                }
            }

            if (report.recommendedPivots.isNotEmpty()) {
                HorizontalDivider(color = ArgosColors.BorderSubtle)
                Text("Próximos Pivôs Recomendados", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = ArgosColors.AccentEmerald)
                report.recommendedPivots.forEach { p ->
                    Text(text = "→ $p", color = ArgosColors.TextPrimary, fontSize = 12.sp)
                }
            }
        }
    }
}

private enum class IgProfileTab(val label: String) {
    POSTS("Posts"),
    STORIES("Stories"),
    HIGHLIGHTS("Destaques"),
    AI_SIGNALS("IA & Sinais")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstagramPanel(viewModel: ArgosViewModel) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsState()
    val username by viewModel.instagramUsername.collectAsState()
    val scan by viewModel.instagramScan.collectAsState()
    val reports by viewModel.instagramReports.collectAsState()
    val isLoadingReports by viewModel.isLoadingInstagramReports.collectAsState()
    val chatMessages by viewModel.instagramChatMessages.collectAsState()
    val isSendingChat by viewModel.isSendingInstagramChat.collectAsState()
    val withStories by viewModel.igWithStories.collectAsState()
    val withHighlights by viewModel.igWithHighlights.collectAsState()
    val withTagged by viewModel.igWithTagged.collectAsState()
    val withComments by viewModel.igWithComments.collectAsState()

    var chatInput by remember { mutableStateOf("") }
    var igSubTab by remember { mutableStateOf(IgProfileTab.POSTS) }
    var activeAnonMedia by remember { mutableStateOf<AnonMediaPayload?>(null) }

    val openExternalBioUrl: (String) -> Unit = { url ->
        val clean = url.trim()
        if (clean.startsWith("http://") || clean.startsWith("https://")) {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(clean)))
            }
        }
    }

    activeAnonMedia?.let { media ->
        ArgosAnonymousMediaDialog(
            settings = settings,
            media = media,
            onDismiss = { activeAnonMedia = null }
        )
    }

    LaunchedEffect(Unit) {
        if (reports.isEmpty() && !isLoadingReports) {
            viewModel.loadInstagramReports()
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ArgosGlassCard(
                accentBrush = ArgosBrushes.InstagramAccent,
                borderColor = ArgosColors.IgPink.copy(alpha = 0.4f)
            ) {
                Text("Instagram Recon (Servidor)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    "Coleta perfil, posts, stories, destaques e sinais 100% no servidor Argos.",
                    color = ArgosColors.TextSecondary,
                    fontSize = 12.sp
                )
                ArgosInputField(
                    value = username,
                    onValueChange = viewModel::onInstagramUsernameChange,
                    label = "Perfil do Instagram",
                    placeholder = "@usuario"
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IgOptionChip("Stories", withStories) { viewModel.toggleIgStories() }
                    IgOptionChip("Destaques", withHighlights) { viewModel.toggleIgHighlights() }
                    IgOptionChip("Marcados", withTagged) { viewModel.toggleIgTagged() }
                    IgOptionChip("Comentários", withComments) { viewModel.toggleIgComments() }
                }
                ArgosGradientButton(
                    text = if (scan.isRunning) scan.statusLabel else "Iniciar Scan Instagram",
                    onClick = { viewModel.startInstagramScan() },
                    icon = Icons.Rounded.PersonSearch,
                    isLoading = scan.isRunning,
                    enabled = username.isNotBlank(),
                    brush = ArgosBrushes.InstagramAccent
                )
            }
        }

        scan.error?.let { err ->
            item {
                ArgosGlassCard(borderColor = ArgosColors.AccentRose.copy(alpha = 0.65f)) {
                    Text(text = err, color = ArgosColors.AccentRose, fontSize = 12.sp)
                }
            }
        }

        scan.summary?.let { summary ->
            item {
                ArgosGlassCard(
                    accentBrush = ArgosBrushes.InstagramAccent,
                    borderColor = ArgosColors.AccentEmerald.copy(alpha = 0.45f)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ArgosProxiedImage(
                            settings = settings,
                            remoteUrl = summary.profilePicUrl,
                            contentDescription = "Avatar @${summary.username}",
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !summary.profilePicUrl.isNullOrBlank()) {
                                    activeAnonMedia = AnonMediaPayload(
                                        title = "@${summary.username}",
                                        subtitle = "Avatar do Perfil",
                                        imageUrl = summary.profilePicUrl,
                                        caption = summary.biography
                                    )
                                }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("@${summary.username}", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = ArgosColors.AccentCyan)
                                if (summary.isVerified) {
                                    Icon(
                                        imageVector = Icons.Rounded.Verified,
                                        contentDescription = "Verificado",
                                        tint = ArgosColors.AccentCyan,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            if (summary.fullName.isNotBlank()) {
                                Text(summary.fullName, color = ArgosColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                        IntelBadge(
                            String.format(Locale.US, "ENG %.2f%%", summary.engagementRate),
                            ArgosColors.AccentEmerald
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (summary.isBusiness) IntelBadge("BUSINESS", ArgosColors.AccentIndigo)
                        if (summary.isPrivate) IntelBadge("PRIVADO", ArgosColors.AccentRose)
                        summary.category?.let { IntelBadge(it.uppercase(), ArgosColors.AccentAmber) }
                    }

                    if (summary.biography.isNotBlank()) {
                        Text(summary.biography, color = ArgosColors.TextSecondary, fontSize = 12.sp)
                    }

                    summary.externalUrl?.let { ext ->
                        Surface(
                            color = ArgosColors.BgElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, ArgosColors.AccentCyan.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { openExternalBioUrl(ext) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.Link, contentDescription = null, tint = ArgosColors.AccentCyan, modifier = Modifier.size(15.dp))
                                Text(
                                    text = ext,
                                    color = ArgosColors.AccentCyan,
                                    fontSize = 11.sp,
                                    fontFamily = MonoFont,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(Icons.Rounded.OpenInNew, contentDescription = "Abrir link", tint = ArgosColors.AccentCyan, modifier = Modifier.size(14.dp))
                            }
                        }
                    }

                    HorizontalDivider(color = ArgosColors.BorderSubtle)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ArgosBentoMetric("Seguidores", formatCompactNumber(summary.followers), Modifier.weight(1f), ArgosColors.AccentCyan)
                            ArgosBentoMetric("Seguindo", formatCompactNumber(summary.following), Modifier.weight(1f), ArgosColors.AccentIndigo)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ArgosBentoMetric("Posts", formatCompactNumber(summary.postsCount), Modifier.weight(1f), ArgosColors.AccentEmerald)
                            ArgosBentoMetric("Média Likes", formatCompactNumber(summary.avgLikes.toInt()), Modifier.weight(1f), ArgosColors.IgPink)
                        }
                    }

                    val timingText = buildList {
                        if (summary.bestDay != null || summary.bestHour != null) {
                            val dayPart = summary.bestDay ?: ""
                            val hourPart = summary.bestHour?.let { "${it}h" } ?: ""
                            add("Pico: ${listOf(dayPart, hourPart).filter { it.isNotBlank() }.joinToString(" às ")}")
                        }
                        summary.postsPerWeek?.let { add(String.format(Locale.US, "%.1f posts/sem", it)) }
                        add("${summary.stories.size} stories • ${summary.highlights.size} destaques")
                    }.joinToString(" • ")

                    Text(
                        text = timingText,
                        color = ArgosColors.TextMuted,
                        fontSize = 11.sp,
                        fontFamily = MonoFont
                    )
                }
            }

            item {
                ArgosSegmentedControl(
                    items = IgProfileTab.entries,
                    selected = igSubTab,
                    labelOf = { tab ->
                        when (tab) {
                            IgProfileTab.POSTS -> "Posts (${summary.topPosts.size})"
                            IgProfileTab.STORIES -> "Stories (${summary.stories.size})"
                            IgProfileTab.HIGHLIGHTS -> "Destaques (${summary.highlights.size})"
                            IgProfileTab.AI_SIGNALS -> "IA & Sinais"
                        }
                    },
                    onSelect = { igSubTab = it }
                )
            }

            when (igSubTab) {
                IgProfileTab.POSTS -> {
                    if (summary.topPosts.isEmpty()) {
                        item {
                            ArgosGlassCard {
                                Text("Nenhum post público retornado para @${summary.username}.", color = ArgosColors.TextSecondary, fontSize = 12.sp)
                            }
                        }
                    } else {
                        items(summary.topPosts) { post ->
                            val hasMedia = post.mediaItems.isNotEmpty() || !post.imageUrl.isNullOrBlank() || !post.videoUrl.isNullOrBlank()
                            val postPayload = AnonMediaPayload(
                                title = "@${summary.username} • ${post.mediaType}",
                                subtitle = post.timestamp?.take(16)?.replace("T", " "),
                                imageUrl = post.imageUrl,
                                videoUrl = post.videoUrl,
                                isVideo = post.isVideo,
                                caption = post.caption,
                                slides = post.mediaItems
                            )
                            ArgosGlassCard(
                                onClick = if (hasMedia) {
                                    { activeAnonMedia = postPayload }
                                } else null
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        IntelBadge(if (post.isVideo) "VIDEO" else post.mediaType.uppercase(), ArgosColors.AccentCyan)
                                        if (post.mediaItems.size > 1) {
                                            IntelBadge("${post.mediaItems.size} SLIDES", ArgosColors.AccentIndigo)
                                        }
                                        post.timestamp?.take(10)?.let {
                                            Text(it, color = ArgosColors.TextMuted, fontSize = 10.sp, fontFamily = MonoFont)
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.Favorite, contentDescription = "Curtidas", tint = ArgosColors.IgPink, modifier = Modifier.size(13.dp))
                                            Text(formatCompactNumber(post.likes), color = ArgosColors.TextSecondary, fontSize = 11.sp, style = TextStyle(fontFamily = MonoFont, fontFeatureSettings = "tnum"))
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = "Comentários", tint = ArgosColors.AccentCyan, modifier = Modifier.size(13.dp))
                                            Text(formatCompactNumber(post.comments), color = ArgosColors.TextSecondary, fontSize = 11.sp, style = TextStyle(fontFamily = MonoFont, fontFeatureSettings = "tnum"))
                                        }
                                    }
                                }
                                if (hasMedia) {
                                    ArgosProxiedImage(
                                        settings = settings,
                                        remoteUrl = post.imageUrl ?: post.videoUrl,
                                        contentDescription = post.caption.ifBlank { "Post de @${summary.username}" },
                                        contentScale = ContentScale.Crop,
                                        showVideoBadge = post.isVideo,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(190.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                    )
                                }
                                post.location?.let { loc ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = ArgosColors.AccentAmber, modifier = Modifier.size(13.dp))
                                        Text(loc, color = ArgosColors.AccentAmber, fontSize = 11.sp)
                                    }
                                }
                                if (post.caption.isNotBlank()) {
                                    Text(post.caption, color = ArgosColors.TextPrimary, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                                if (hasMedia) {
                                    OutlinedButton(
                                        onClick = { activeAnonMedia = postPayload },
                                        border = BorderStroke(1.dp, ArgosColors.AccentEmerald.copy(alpha = 0.45f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Rounded.Visibility, contentDescription = null, tint = ArgosColors.AccentEmerald, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = when {
                                                post.mediaItems.size > 1 -> "Ver Carrossel (${post.mediaItems.size} mídias)"
                                                post.isVideo -> "Reproduzir Anonimamente"
                                                else -> "Visualizar em Tela Cheia"
                                            },
                                            color = ArgosColors.AccentEmerald,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                IgProfileTab.STORIES -> {
                    if (summary.stories.isEmpty()) {
                        item {
                            ArgosGlassCard {
                                Text(
                                    "Nenhum story ativo encontrado nas últimas 24h para @${summary.username} (ou o coletor não retornou stories públicos).",
                                    color = ArgosColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    } else {
                        items(summary.stories) { st ->
                            val previewUrl = st.imageUrl ?: st.url.ifBlank { st.videoUrl }
                            val payload = AnonMediaPayload(
                                title = "@${summary.username} • Story",
                                subtitle = st.timestamp?.take(16)?.replace("T", " "),
                                imageUrl = previewUrl,
                                videoUrl = st.videoUrl,
                                isVideo = st.isVideo,
                                caption = st.caption
                            )
                            ArgosGlassCard(
                                borderColor = ArgosColors.IgPink.copy(alpha = 0.4f),
                                onClick = { activeAnonMedia = payload }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IntelBadge(if (st.isVideo) "STORY VÍDEO" else "STORY FOTO", ArgosColors.IgPink)
                                    st.timestamp?.take(16)?.replace("T", " ")?.let {
                                        Text(it, color = ArgosColors.TextMuted, fontSize = 10.sp, fontFamily = MonoFont)
                                    }
                                }
                                if (!previewUrl.isNullOrBlank()) {
                                    ArgosProxiedImage(
                                        settings = settings,
                                        remoteUrl = previewUrl,
                                        contentDescription = "Story de @${summary.username}",
                                        contentScale = ContentScale.Crop,
                                        showVideoBadge = st.isVideo,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(220.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                    )
                                }
                                st.caption?.let {
                                    Text(it, color = ArgosColors.TextPrimary, fontSize = 12.sp)
                                }
                                st.linkSticker?.let { link ->
                                    Text(
                                        text = "Link Sticker: $link",
                                        color = ArgosColors.AccentAmber,
                                        fontSize = 11.sp,
                                        fontFamily = MonoFont
                                    )
                                }
                                OutlinedButton(
                                    onClick = { activeAnonMedia = payload },
                                    border = BorderStroke(1.dp, ArgosColors.IgPink.copy(alpha = 0.5f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Rounded.Visibility, contentDescription = null, tint = ArgosColors.IgPink, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (st.isVideo) "Assistir Story Anonimamente" else "Abrir Story Anonimamente",
                                        color = ArgosColors.IgPink,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                IgProfileTab.HIGHLIGHTS -> {
                    if (summary.highlights.isEmpty() && summary.taggedPosts.isEmpty()) {
                        item {
                            ArgosGlassCard {
                                Text("Nenhum destaque ou post marcado encontrado para @${summary.username}.", color = ArgosColors.TextSecondary, fontSize = 12.sp)
                            }
                        }
                    } else {
                        items(summary.highlights) { hl ->
                            ArgosGlassCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ArgosProxiedImage(
                                        settings = settings,
                                        remoteUrl = hl.coverUrl,
                                        contentDescription = hl.title,
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(CircleShape)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(hl.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ArgosColors.TextPrimary)
                                        Text("${hl.itemsCount} itens no destaque", color = ArgosColors.TextMuted, fontSize = 11.sp, fontFamily = MonoFont)
                                    }
                                    IntelBadge("ANÔNIMO", ArgosColors.AccentEmerald)
                                }
                                if (hl.items.isNotEmpty()) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(hl.items) { hi ->
                                            val hiPreview = hi.imageUrl ?: hi.url.ifBlank { hi.videoUrl }
                                            ArgosProxiedImage(
                                                settings = settings,
                                                remoteUrl = hiPreview,
                                                contentDescription = hl.title,
                                                showVideoBadge = hi.isVideo,
                                                modifier = Modifier
                                                    .size(width = 86.dp, height = 132.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable {
                                                        activeAnonMedia = AnonMediaPayload(
                                                            title = "${hl.title} • @${summary.username}",
                                                            subtitle = hi.timestamp?.take(16)?.replace("T", " "),
                                                            imageUrl = hiPreview,
                                                            videoUrl = hi.videoUrl,
                                                            isVideo = hi.isVideo,
                                                            caption = hi.caption
                                                        )
                                                    }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (summary.taggedPosts.isNotEmpty()) {
                            item {
                                Text("Posts Marcados (${summary.taggedPosts.size})", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = ArgosColors.TextSecondary)
                            }
                            items(summary.taggedPosts) { tp ->
                                val tpMedia = tp.mediaItems.isNotEmpty() || !tp.imageUrl.isNullOrBlank() || !tp.videoUrl.isNullOrBlank()
                                ArgosGlassCard(
                                    onClick = if (tpMedia) {
                                        {
                                            activeAnonMedia = AnonMediaPayload(
                                                title = "Marcado • @${summary.username}",
                                                subtitle = tp.timestamp?.take(16)?.replace("T", " "),
                                                imageUrl = tp.imageUrl,
                                                videoUrl = tp.videoUrl,
                                                isVideo = tp.isVideo,
                                                caption = tp.caption,
                                                slides = tp.mediaItems
                                            )
                                        }
                                    } else null
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IntelBadge("MARCADO", ArgosColors.AccentAmber)
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Rounded.Favorite, contentDescription = "Curtidas", tint = ArgosColors.IgPink, modifier = Modifier.size(13.dp))
                                                Text(formatCompactNumber(tp.likes), color = ArgosColors.TextSecondary, fontSize = 11.sp, style = TextStyle(fontFamily = MonoFont, fontFeatureSettings = "tnum"))
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = "Comentários", tint = ArgosColors.AccentCyan, modifier = Modifier.size(13.dp))
                                                Text(formatCompactNumber(tp.comments), color = ArgosColors.TextSecondary, fontSize = 11.sp, style = TextStyle(fontFamily = MonoFont, fontFeatureSettings = "tnum"))
                                            }
                                        }
                                    }
                                    if (tpMedia) {
                                        ArgosProxiedImage(
                                            settings = settings,
                                            remoteUrl = tp.imageUrl ?: tp.videoUrl,
                                            contentDescription = tp.caption,
                                            showVideoBadge = tp.isVideo,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(170.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                        )
                                    }
                                    if (tp.caption.isNotBlank()) {
                                        Text(tp.caption, color = ArgosColors.TextPrimary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }

                IgProfileTab.AI_SIGNALS -> {
                    item {
                        ArgosGlassCard {
                            Text("Sinais OSINT Extraídos", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            if (summary.topHashtags.isNotEmpty()) {
                                Text("Top Hashtags", fontSize = 11.sp, color = ArgosColors.TextMuted)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    summary.topHashtags.forEach { tag -> IntelBadge("#$tag", ArgosColors.AccentCyan) }
                                }
                            }
                            if (summary.topMentions.isNotEmpty()) {
                                Text("Menções Frequentes", fontSize = 11.sp, color = ArgosColors.TextMuted)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    summary.topMentions.forEach { m -> IntelBadge("@$m", ArgosColors.AccentIndigo) }
                                }
                            }
                            if (summary.topLocations.isNotEmpty()) {
                                Text("Locais Mapeados", fontSize = 11.sp, color = ArgosColors.TextMuted)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    summary.topLocations.forEach { l -> IntelBadge(l, ArgosColors.AccentAmber) }
                                }
                            }
                            if (summary.commentsTotal > 0) {
                                Text(
                                    "Sentimento (${summary.commentsTotal} comentários): ${summary.commentsPositive} pos • ${summary.commentsNeutral} neu • ${summary.commentsNegative} neg",
                                    color = ArgosColors.TextSecondary,
                                    fontSize = 11.sp,
                                    fontFamily = MonoFont
                                )
                            }
                            ArgosGradientButton(
                                text = if (scan.isGeneratingAi) "Gerando Diagnóstico IA..." else "Gerar Diagnóstico Estratégico IA",
                                onClick = { viewModel.runInstagramAiDiagnose() },
                                icon = Icons.Rounded.AutoAwesome,
                                isLoading = scan.isGeneratingAi
                            )
                        }
                    }

                    scan.aiDiagnosis?.let { diag ->
                        item {
                            ArgosGlassCard(
                                accentBrush = ArgosBrushes.BrandAccent,
                                borderColor = ArgosColors.AccentIndigo.copy(alpha = 0.6f)
                            ) {
                                Text("Diagnóstico IA — @${summary.username}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                HorizontalDivider(color = ArgosColors.BorderSubtle)
                                Text(diag, color = ArgosColors.TextPrimary, fontSize = 12.sp)
                            }
                        }
                    }

                    item {
                        ArgosGlassCard {
                            Text("Chat Investigativo IA (por report_id)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            chatMessages.forEach { msg ->
                                val isUser = msg.role == "user"
                                Surface(
                                    color = if (isUser) ArgosColors.AccentCyan.copy(alpha = 0.14f) else ArgosColors.BgElevated,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "${if (isUser) "Você" else "Argos IA"}: ${msg.content}",
                                        color = ArgosColors.TextPrimary,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    ArgosInputField(
                                        value = chatInput,
                                        onValueChange = { chatInput = it },
                                        label = "Perguntar sobre @${summary.username}",
                                        placeholder = "ex: padrão de horários ou riscos OPSEC?"
                                    )
                                }
                                Button(
                                    onClick = {
                                        val q = chatInput
                                        chatInput = ""
                                        viewModel.sendInstagramChatMessage(q)
                                    },
                                    enabled = !isSendingChat && chatInput.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(containerColor = ArgosColors.AccentCyan, contentColor = Color(0xFF04101B))
                                ) {
                                    if (isSendingChat) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF04101B))
                                    } else {
                                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Enviar", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (reports.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Relatórios Salvos no Servidor", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = ArgosColors.TextSecondary)
                    IconButton(onClick = { viewModel.loadInstagramReports() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Atualizar", tint = ArgosColors.AccentCyan, modifier = Modifier.size(18.dp))
                    }
                }
            }
            items(reports, key = { it.id }) { rep ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.selectInstagramReport(rep.id) }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("@${rep.username}", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = ArgosColors.AccentCyan)
                            Text(
                                "${formatCompactNumber(rep.followers)} seg • ${rep.postsCount} posts",
                                color = ArgosColors.TextMuted,
                                fontSize = 11.sp,
                                style = TextStyle(fontFamily = MonoFont, fontFeatureSettings = "tnum")
                            )
                        }
                        IntelBadge(String.format(Locale.US, "%.2f%%", rep.engagementRate), ArgosColors.AccentEmerald)
                    }
                }
            }
        }
    }
}

@Composable
private fun OmniConsolidatedPanel(viewModel: ArgosViewModel) {
    val query by viewModel.omniQuery.collectAsState()
    val state by viewModel.omniState.collectAsState()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ArgosGlassCard(accentBrush = ArgosBrushes.BrandAccent) {
                Text("Omni-Hunter + Consolidação Server-Side", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    "Executa transforms no servidor, salva no PostgreSQL e consolida o briefing via case_id.",
                    color = ArgosColors.TextSecondary,
                    fontSize = 12.sp
                )
                ArgosInputField(
                    value = query,
                    onValueChange = viewModel::onOmniQueryChange,
                    label = "Entidade ou Alvo OSINT",
                    placeholder = "e-mail, IP, domínio, CNPJ, CPF, @user, CVE, hash..."
                )
                ArgosGradientButton(
                    text = if (state.isRunning) state.statusLabel else "Investigar no Servidor",
                    onClick = { viewModel.runOmniHunter() },
                    icon = Icons.Rounded.Search,
                    isLoading = state.isRunning,
                    enabled = query.isNotBlank()
                )
            }
        }

        state.error?.let { err ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.AccentRose.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(text = err, color = ArgosColors.AccentRose, fontSize = 12.sp, modifier = Modifier.padding(14.dp))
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
                            Text(state.query, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            IntelBadge(state.entityType.uppercase(), ArgosColors.AccentCyan)
                        }
                        state.caseId?.let { cid ->
                            Text(
                                "Caso Salvo: $cid • ${state.graphNodesCount} nós / ${state.graphEdgesCount} arestas",
                                color = ArgosColors.AccentEmerald,
                                fontSize = 11.sp,
                                fontFamily = MonoFont
                            )
                        }
                        HorizontalDivider(color = ArgosColors.BorderSubtle)
                        state.summaryLines.forEach { line ->
                            Text(text = line, color = ArgosColors.TextPrimary, fontSize = 12.sp, fontFamily = MonoFont)
                        }

                        if (!state.caseId.isNullOrBlank() || state.rawDossierJson != null) {
                            Button(
                                onClick = { viewModel.requestOmniAiDossier() },
                                enabled = !state.isGeneratingAi,
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = ArgosColors.AccentIndigo, contentColor = Color.White)
                            ) {
                                if (state.isGeneratingAi) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                } else {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (state.isGeneratingAi) "Consolidando com IA..." else "Consolidar Relatório por IA",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        state.consolidatedReport?.let { consolidated ->
            item { ConsolidatedAiCard(consolidated) }
        } ?: state.aiBriefing?.let { briefing ->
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
                            Text("Briefing IA", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            state.aiRiskLevel?.let { IntelBadge(it, ArgosColors.AccentAmber) }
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
private fun CaseSkeletonCard() {
    Card(
        colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
        border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .height(14.dp)
                        .background(ArgosColors.BgElevated, RoundedCornerShape(4.dp))
                )
                Box(
                    modifier = Modifier
                        .width(58.dp)
                        .height(18.dp)
                        .background(ArgosColors.BgElevated, RoundedCornerShape(6.dp))
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .width(70.dp)
                        .height(18.dp)
                        .background(ArgosColors.BgElevated, RoundedCornerShape(6.dp))
                )
                Box(
                    modifier = Modifier
                        .width(120.dp)
                        .height(14.dp)
                        .background(ArgosColors.BgElevated, RoundedCornerShape(4.dp))
                )
            }
        }
    }
}

@Composable
private fun KpiBox(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            color = ArgosColors.TextPrimary,
            style = TextStyle(fontFamily = MonoFont, fontFeatureSettings = "tnum")
        )
        Text(label, fontSize = 10.sp, color = ArgosColors.TextMuted)
    }
}

@Composable
private fun IntelBadge(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f))
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = MonoFont,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun IgOptionChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontSize = 11.sp, maxLines = 1, softWrap = false) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = ArgosColors.AccentEmerald.copy(alpha = 0.16f),
            selectedLabelColor = ArgosColors.AccentEmerald,
            containerColor = ArgosColors.BgSurface,
            labelColor = ArgosColors.TextSecondary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = ArgosColors.BorderSubtle,
            selectedBorderColor = ArgosColors.AccentEmerald.copy(alpha = 0.55f)
        )
    )
}

private fun formatCompactNumber(value: Int): String {
    return when {
        value >= 1_000_000 -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
        value >= 1_000 -> String.format(Locale.US, "%.1fK", value / 1_000.0)
        else -> value.toString()
    }
}

private fun riskColor(risk: String): Color {
    return when (risk.trim().uppercase()) {
        "CRITICAL", "HIGH" -> ArgosColors.AccentRose
        "MEDIUM" -> ArgosColors.AccentAmber
        "LOW" -> ArgosColors.AccentEmerald
        else -> ArgosColors.TextMuted
    }
}

// ==========================================
// Multi-Rede 360° Panel (Social Listening)
// ==========================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MultiSearchPanel(viewModel: ArgosViewModel) {
    val context = LocalContext.current
    val state by viewModel.multiSearchState.collectAsState()
    val runs by viewModel.multiSearchRuns.collectAsState()
    val isLoadingRuns by viewModel.isLoadingMultiRuns.collectAsState()
    val allPlatforms = remember {
        listOf(
            "youtube" to "YouTube",
            "reddit" to "Reddit",
            "tiktok" to "TikTok",
            "twitter" to "X / Twitter",
            "threads" to "Threads",
            "instagram" to "Instagram",
            "web" to "Web"
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ArgosGlassCard(borderColor = ArgosColors.AccentCyan.copy(alpha = 0.55f)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Social Listening Multi-Rede 360°", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        ArgosStatusPill(
                            text = if (state.searchMode == "profile") "PERFIL" else "TÓPICO",
                            color = ArgosColors.AccentIndigo
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IgOptionChip(
                            label = "Por Tópico",
                            selected = state.searchMode == "topic",
                            onClick = { viewModel.setMultiSearchMode("topic") }
                        )
                        IgOptionChip(
                            label = "Por Perfil",
                            selected = state.searchMode == "profile",
                            onClick = { viewModel.setMultiSearchMode("profile") }
                        )
                    }

                    ArgosInputField(
                        value = state.query,
                        onValueChange = viewModel::onMultiSearchQueryChange,
                        label = if (state.searchMode == "profile") "Handle / Criador" else "Termo, Marca ou Assunto",
                        placeholder = if (state.searchMode == "profile") "ex: @gabriel_seg" else "ex: osint brasil"
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        allPlatforms.forEach { (key, title) ->
                            IgOptionChip(
                                label = title,
                                selected = key in state.selectedPlatforms,
                                onClick = { viewModel.toggleMultiSearchPlatform(key) }
                            )
                        }
                    }

                    ArgosGradientButton(
                        text = if (state.isRunning) state.statusLabel else "Executar Coleta 360°",
                        icon = Icons.Rounded.Search,
                        enabled = !state.isRunning && state.query.isNotBlank(),
                        onClick = viewModel::runMultiSearch
                    )

                    state.error?.let { err ->
                        Text(text = err, color = ArgosColors.AccentRose, fontSize = 12.sp)
                    }
                }
            }
        }

        state.summary?.let { sum ->
            item {
                ArgosGlassCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(sum.query, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(
                                    text = "${sum.totalItems} resultados em ${sum.platformCounts.size} redes",
                                    color = ArgosColors.TextSecondary,
                                    fontSize = 12.sp,
                                    fontFamily = MonoFont
                                )
                            }
                            if (sum.searchId.isNotBlank()) {
                                Button(
                                    onClick = viewModel::runMultiSearchAiAudit,
                                    enabled = !state.isAuditing,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ArgosColors.AccentPurple,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (state.isAuditing) "Auditando..." else "IA 360°", fontSize = 12.sp)
                                }
                            }
                        }

                        if (sum.platformCounts.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                sum.platformCounts.forEach { (plat, cnt) ->
                                    IntelBadge("${plat.uppercase()}: $cnt", ArgosColors.AccentCyan)
                                }
                            }
                        }
                    }
                }
            }

            state.aiAudit?.let { audit ->
                item {
                    ArgosGlassCard(borderColor = ArgosColors.AccentPurple.copy(alpha = 0.6f)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Auditoria Omnichannel IA", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                if (audit.model.isNotBlank()) {
                                    IntelBadge(audit.model, ArgosColors.AccentPurple)
                                }
                            }
                            Text(audit.executiveSummary, color = ArgosColors.TextPrimary, fontSize = 12.sp)
                            if (audit.keyInsights.isNotEmpty()) {
                                HorizontalDivider(color = ArgosColors.BorderSubtle)
                                audit.keyInsights.forEach { insight ->
                                    Text("• $insight", color = ArgosColors.AccentCyan, fontSize = 12.sp)
                                }
                            }
                            if (audit.contentIdeas.isNotEmpty()) {
                                HorizontalDivider(color = ArgosColors.BorderSubtle)
                                Text("Adaptações Recomendadas:", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                audit.contentIdeas.forEach { idea ->
                                    Text("• $idea", color = ArgosColors.TextSecondary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            items(sum.topItems) { post ->
                ArgosGlassCard {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IntelBadge(post.platform.uppercase(), ArgosColors.AccentIndigo)
                            Text(
                                text = "Eng: ${formatCompactNumber(post.engagement)}",
                                color = ArgosColors.AccentEmerald,
                                fontSize = 11.sp,
                                fontFamily = MonoFont
                            )
                        }
                        if (post.author.isNotBlank()) {
                            Text("@${post.author}", color = ArgosColors.AccentCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            text = post.title.ifBlank { "(Conteúdo sem título)" },
                            color = ArgosColors.TextPrimary,
                            fontSize = 12.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (post.url.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(post.url)))
                                    }
                                },
                                border = BorderStroke(1.dp, ArgosColors.BorderDefault),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Abrir Origem", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Histórico Multi-Rede", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                IconButton(onClick = viewModel::loadMultiSearchRuns, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Atualizar histórico", tint = ArgosColors.AccentCyan, modifier = Modifier.size(18.dp))
                }
            }
        }

        if (isLoadingRuns) {
            item {
                Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), color = ArgosColors.AccentCyan)
                }
            }
        } else {
            items(runs, key = { it.id }) { run ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = ArgosColors.BgCard),
                    border = BorderStroke(1.dp, ArgosColors.BorderSubtle),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.openMultiSearchRun(run.id) }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(run.query, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "${run.searchMode.uppercase()} • ${run.platforms.joinToString(", ")}",
                                color = ArgosColors.TextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IntelBadge("${run.totalItems} itens", ArgosColors.AccentCyan)
                    }
                }
            }
        }
    }
}

// ==========================================
// OSINT Lab Panel (Ferramentas Rápidas & Forense)
// ==========================================

@Composable
private fun OsintLabPanel(viewModel: ArgosViewModel) {
    val selectedTool by viewModel.selectedLabTool.collectAsState()
    val labInput by viewModel.labInput.collectAsState()
    val labResult by viewModel.labResult.collectAsState()
    val isRunning by viewModel.isRunningLab.collectAsState()
    val forensicsState by viewModel.forensicsState.collectAsState()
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
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(QuickOsintTool.entries) { tool ->
                    IgOptionChip(
                        label = tool.label,
                        selected = tool == selectedTool,
                        onClick = { viewModel.selectLabTool(tool) }
                    )
                }
            }
        }

        if (selectedTool != QuickOsintTool.FILE_FORENSICS) {
            item {
                ArgosGlassCard(borderColor = ArgosColors.AccentCyan.copy(alpha = 0.55f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "OSINT Lab — ${selectedTool.label}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        OutlinedTextField(
                            value = labInput,
                            onValueChange = viewModel::onLabInputChange,
                            label = { Text("Alvo / Entrada", fontSize = 12.sp) },
                            placeholder = { Text(selectedTool.placeholder, fontSize = 12.sp, color = ArgosColors.TextMuted) },
                            minLines = if (selectedTool == QuickOsintTool.BULK_IOC) 4 else 1,
                            maxLines = if (selectedTool == QuickOsintTool.BULK_IOC) 8 else 2,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ArgosColors.AccentCyan,
                                unfocusedBorderColor = ArgosColors.BorderDefault,
                                focusedContainerColor = ArgosColors.BgInput,
                                unfocusedContainerColor = ArgosColors.BgInput,
                                focusedTextColor = ArgosColors.TextPrimary,
                                unfocusedTextColor = ArgosColors.TextPrimary
                            )
                        )
                        ArgosGradientButton(
                            text = if (isRunning) "Executando no Servidor..." else "Executar ${selectedTool.label}",
                            icon = Icons.Rounded.Search,
                            enabled = !isRunning && labInput.isNotBlank(),
                            onClick = viewModel::runLabTool
                        )
                    }
                }
            }

            labResult?.let { res ->
                item {
                    ArgosGlassCard(borderColor = riskColor(res.riskLevel).copy(alpha = 0.6f)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(res.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                IntelBadge(res.riskLevel, riskColor(res.riskLevel))
                            }

                            res.error?.let { err ->
                                Text(err, color = ArgosColors.AccentRose, fontSize = 12.sp)
                            }

                            res.summaryLines.forEach { line ->
                                Text("• $line", color = ArgosColors.TextPrimary, fontSize = 12.sp)
                            }

                            if (res.highlights.isNotEmpty()) {
                                HorizontalDivider(color = ArgosColors.BorderSubtle)
                                res.highlights.forEach { hl ->
                                    Text("• $hl", color = ArgosColors.AccentCyan, fontSize = 11.sp, fontFamily = MonoFont)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            item {
                ArgosGlassCard(borderColor = ArgosColors.AccentIndigo.copy(alpha = 0.55f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(text = "Forense de Arquivos & Share-to-Argos", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(
                            text = "Analise fotos (EXIF/GPS/dHash), PDFs, DOCX/XLSX, cabeçalhos .eml, APKs ou logs. Você também pode usar 'Compartilhar → Argos' direto do WhatsApp, Galeria ou Chrome.",
                            color = ArgosColors.TextSecondary,
                            fontSize = 12.sp
                        )
                        ArgosGradientButton(
                            text = if (forensicsState.isRunning) "Analisando ${forensicsState.filename}..." else "Selecionar Arquivo para Perícia",
                            icon = Icons.Rounded.UploadFile,
                            enabled = !forensicsState.isRunning,
                            onClick = { filePicker.launch("*/*") }
                        )
                    }
                }
            }

            forensicsState.error?.let { err ->
                item {
                    ArgosGlassCard(borderColor = ArgosColors.AccentRose.copy(alpha = 0.6f)) {
                        Text(text = err, color = ArgosColors.AccentRose, fontSize = 12.sp)
                    }
                }
            }

            if (forensicsState.sha256.isNotBlank()) {
                item {
                    ArgosGlassCard(borderColor = ArgosColors.AccentEmerald.copy(alpha = 0.55f)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(text = forensicsState.filename, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                IntelBadge(
                                    "RISCO ${forensicsState.riskScore}/100",
                                    if (forensicsState.riskScore >= 50) ArgosColors.AccentRose else ArgosColors.AccentEmerald
                                )
                            }
                            Text(text = "Categoria: ${forensicsState.fileCategory}", color = ArgosColors.TextSecondary, fontSize = 12.sp)
                            Text(text = "SHA-256: ${forensicsState.sha256}", color = ArgosColors.AccentCyan, fontSize = 11.sp, fontFamily = MonoFont)
                            forensicsState.caseId?.let { cid ->
                                Text(text = "Caso Forense Salvo: $cid", color = ArgosColors.AccentEmerald, fontSize = 11.sp, fontFamily = MonoFont)
                            }
                            forensicsState.exifGpsSummary?.let { exif ->
                                HorizontalDivider(color = ArgosColors.BorderSubtle)
                                Text(text = "Metadados EXIF / Geointeligência", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = ArgosColors.AccentAmber)
                                Text(text = exif, color = ArgosColors.TextPrimary, fontSize = 12.sp, fontFamily = MonoFont)
                            }
                            if (forensicsState.findings.isNotEmpty()) {
                                HorizontalDivider(color = ArgosColors.BorderSubtle)
                                Text(text = "Achados Forenses & Threat Intel", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                forensicsState.findings.forEach { f ->
                                    Text(text = "• $f", color = ArgosColors.TextPrimary, fontSize = 12.sp)
                                }
                            }
                            if (forensicsState.iocsSummary.isNotEmpty()) {
                                HorizontalDivider(color = ArgosColors.BorderSubtle)
                                Text(text = "IOCs Extraídos", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                forensicsState.iocsSummary.forEach { ioc ->
                                    Text(text = "• $ioc", color = ArgosColors.TextSecondary, fontSize = 11.sp, fontFamily = MonoFont)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
