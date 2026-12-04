package com.argos.netlite.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argos.netlite.model.GraphNode
import com.argos.netlite.model.MobileCaseGraph
import com.argos.netlite.ui.theme.ArgosColors
import com.argos.netlite.ui.theme.MonoFont
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private fun nodeColor(node: GraphNode): Color {
    val risk = node.risk.uppercase()
    if (risk == "CRITICAL" || risk == "HIGH") return ArgosColors.AccentRose
    val t = node.type.lowercase()
    return when {
        "domain" in t || "ip" in t || "wifi" in t -> ArgosColors.AccentCyan
        "social" in t || "profile" in t || "ig" in t -> ArgosColors.AccentPurple
        "email" in t || "phone" in t || "leak" in t -> ArgosColors.AccentAmber
        "org" in t || "cnpj" in t -> ArgosColors.AccentEmerald
        else -> ArgosColors.AccentIndigo
    }
}

@Composable
fun ArgosEntityGraphCanvas(
    graph: MobileCaseGraph,
    onPivotEntity: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedNode by remember(graph.caseId) { mutableStateOf(graph.nodes.firstOrNull()) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val positions = remember(graph.nodes, canvasSize) {
        if (canvasSize.width <= 0 || canvasSize.height <= 0 || graph.nodes.isEmpty()) {
            emptyMap<String, Offset>()
        } else {
            val cx = canvasSize.width / 2f
            val cy = canvasSize.height / 2f
            val maxRadius = (minOf(canvasSize.width, canvasSize.height) / 2f) * 0.80f
            val map = LinkedHashMap<String, Offset>(graph.nodes.size)
            val root = graph.nodes.first()
            map[root.id] = Offset(cx, cy)

            val rest = graph.nodes.drop(1)
            val innerCount = minOf(rest.size, 10)
            val outerCount = (rest.size - innerCount).coerceAtLeast(0)

            rest.forEachIndexed { idx, node ->
                val (ringRadius, ringIndex, ringTotal) = if (idx < innerCount) {
                    Triple(maxRadius * 0.52f, idx, innerCount)
                } else {
                    Triple(maxRadius * 0.94f, idx - innerCount, outerCount.coerceAtLeast(1))
                }
                val angleOffset = if (idx >= innerCount) 0.25 else 0.0
                val angle = (2.0 * PI * ringIndex / ringTotal) + angleOffset - (PI / 2.0)
                val x = cx + (ringRadius * cos(angle)).toFloat()
                val y = cy + (ringRadius * sin(angle)).toFloat()
                map[node.id] = Offset(x, y)
            }
            map
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .background(ArgosColors.BgInput, RoundedCornerShape(12.dp))
                .border(1.dp, ArgosColors.BorderSubtle, RoundedCornerShape(12.dp))
                .onSizeChanged { canvasSize = it }
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .pointerInput(graph.nodes, positions) {
                        detectTapGestures { tap ->
                            var best: GraphNode? = null
                            var bestDist = Float.MAX_VALUE
                            graph.nodes.forEach { n ->
                                val pos = positions[n.id] ?: return@forEach
                                val d = hypot(tap.x - pos.x, tap.y - pos.y)
                                if (d < 56f && d < bestDist) {
                                    bestDist = d
                                    best = n
                                }
                            }
                            if (best != null) selectedNode = best
                        }
                    }
            ) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val maxR = (minOf(size.width, size.height) / 2f) * 0.80f

                // Anéis sutis de fundo
                drawCircle(
                    color = ArgosColors.BorderSubtle.copy(alpha = 0.4f),
                    radius = maxR * 0.52f,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.dp.toPx())
                )
                drawCircle(
                    color = ArgosColors.BorderSubtle.copy(alpha = 0.28f),
                    radius = maxR * 0.94f,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.dp.toPx())
                )

                // Arestas
                graph.edges.forEach { edge ->
                    val p1 = positions[edge.source] ?: return@forEach
                    val p2 = positions[edge.target] ?: return@forEach
                    val isHighlighted = selectedNode?.id == edge.source || selectedNode?.id == edge.target
                    drawLine(
                        color = if (isHighlighted) ArgosColors.AccentCyan.copy(alpha = 0.72f) else ArgosColors.BorderDefault.copy(alpha = 0.45f),
                        start = p1,
                        end = p2,
                        strokeWidth = if (isHighlighted) 2.dp.toPx() else 1.dp.toPx()
                    )
                }

                // Nós
                graph.nodes.forEachIndexed { idx, node ->
                    val pos = positions[node.id] ?: return@forEachIndexed
                    val baseColor = nodeColor(node)
                    val isSelected = selectedNode?.id == node.id
                    val radius = when {
                        idx == 0 -> 13.dp.toPx()
                        isSelected -> 10.dp.toPx()
                        else -> 7.dp.toPx()
                    }
                    if (isSelected || idx == 0) {
                        drawCircle(
                            color = baseColor.copy(alpha = 0.24f),
                            radius = radius + 6.dp.toPx(),
                            center = pos
                        )
                    }
                    drawCircle(
                        color = baseColor,
                        radius = radius,
                        center = pos
                    )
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

            Text(
                text = "Toque em um nó (${graph.nodes.size}/${graph.totalNodes})",
                color = ArgosColors.TextMuted,
                fontSize = 10.sp,
                fontFamily = MonoFont,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
            )
        }

        // Legenda de cores
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GraphLegendItem("Domínio/IP", ArgosColors.AccentCyan)
            GraphLegendItem("Social", ArgosColors.AccentPurple)
            GraphLegendItem("Contato", ArgosColors.AccentAmber)
            GraphLegendItem("Risco", ArgosColors.AccentRose)
        }

        selectedNode?.let { node ->
            ArgosGlassCard(borderColor = nodeColor(node).copy(alpha = 0.55f)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = node.label,
                            fontWeight = FontWeight.Bold,
                            color = ArgosColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        ArgosStatusPill(
                            text = "${node.type.uppercase()} • ${node.risk}",
                            color = nodeColor(node)
                        )
                    }
                    if (node.value.isNotBlank() && node.value != node.label) {
                        Text(
                            text = node.value,
                            color = ArgosColors.TextSecondary,
                            fontSize = 12.sp,
                            fontFamily = MonoFont
                        )
                    }
                    Button(
                        onClick = { onPivotEntity(node.value.ifBlank { node.label }) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ArgosColors.AccentIndigo,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pivotar no Omni-IA", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun GraphLegendItem(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape)
        )
        Text(text = label, color = ArgosColors.TextMuted, fontSize = 10.sp)
    }
}
