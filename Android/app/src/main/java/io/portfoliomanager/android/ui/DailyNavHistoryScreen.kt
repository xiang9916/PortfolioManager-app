package io.portfoliomanager.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.portfoliomanager.android.domain.FIRST_DAILY_NAV_SNAPSHOT_DATE
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import kotlin.math.abs

private enum class DailyNavLayer(val label: String) {
    ASSETS("资产"),
    INVEST("投资"),
    STRATEGY("策略"),
}

private data class DailyNavPoint(
    val date: String,
    val primaryValue: Double,
    val secondaryLabel: String,
    val secondaryValue: Double,
    val gainValue: Double?,
)

/** 每日净值回溯弹窗：支持切换「资产 / 投资 / 各策略」曲线与按日明细（ADR 0016）。 */
@Composable
fun DailyNavHistoryDialog(
    state: MainUiState,
    onDismiss: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val snapshots = state.snapshot.dailyNavSnapshots
    var layer by remember { mutableStateOf(DailyNavLayer.ASSETS) }

    val strategyOptions = remember(snapshots) {
        val seen = LinkedHashMap<String, String>()
        snapshots.forEach { snap ->
            snap.strategies.forEach { s -> seen[s.groupId] = s.groupName }
        }
        seen.entries.map { it.key to it.value }
    }
    var selectedStrategyId by remember(strategyOptions) {
        mutableStateOf(strategyOptions.firstOrNull()?.first)
    }

    val points = remember(snapshots, layer, selectedStrategyId) {
        snapshots.map { snap ->
            when (layer) {
                DailyNavLayer.ASSETS -> {
                    val nw = snap.netWorth ?: snap.investMarketValue
                    val liab = snap.totalLiabilities ?: 0.0
                    DailyNavPoint(
                        date = snap.date,
                        primaryValue = nw,
                        secondaryLabel = "总负债",
                        secondaryValue = liab,
                        gainValue = null,
                    )
                }
                DailyNavLayer.INVEST -> DailyNavPoint(
                    date = snap.date,
                    primaryValue = snap.investMarketValue,
                    secondaryLabel = "成本",
                    secondaryValue = snap.investCost,
                    gainValue = snap.investUnrealizedGain,
                )
                DailyNavLayer.STRATEGY -> {
                    val match = snap.strategies.firstOrNull { it.groupId == selectedStrategyId }
                    val mv = match?.marketValue ?: 0.0
                    val cost = match?.cost ?: 0.0
                    DailyNavPoint(
                        date = snap.date,
                        primaryValue = mv,
                        secondaryLabel = "成本",
                        secondaryValue = cost,
                        gainValue = mv - cost,
                    )
                }
            }
        }
    }

    val masked = state.privacyMasked
    fun formatMoney(v: Double): String = if (masked) "****" else state.displayMoney(v)
    fun formatSignedMoney(v: Double): String = if (masked) "****" else state.displayMoney(v, signed = true)

    AppDialog(
        title = "每日净值回溯",
        subtitle = if (snapshots.isEmpty()) {
            "自 $FIRST_DAILY_NAV_SNAPSHOT_DATE 起按自然日自动记录"
        } else {
            "已记录 ${snapshots.size} 期（${snapshots.first().date} — ${snapshots.last().date}）"
        },
        onDismiss = onDismiss,
        confirmText = "关闭",
        onConfirm = onDismiss,
        maxHeight = 640.dp,
    ) {
        LedgerSegmentedControl(
            options = DailyNavLayer.entries,
            selected = layer,
            labelOf = { it.label },
            onSelect = { layer = it },
            modifier = Modifier.fillMaxWidth(),
        )

        if (layer == DailyNavLayer.STRATEGY && strategyOptions.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                strategyOptions.forEach { (id, name) ->
                    QuickChip(
                        label = name,
                        selected = id == selectedStrategyId,
                        onClick = { selectedStrategyId = id },
                    )
                }
            }
        }

        if (points.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = theme.trackGray.copy(alpha = 0.55f),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "将于 $FIRST_DAILY_NAV_SNAPSHOT_DATE 自动记录第一期",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.inkPrimary,
                    )
                    Text(
                        text = "每日打开应用、刷新行情或修改持仓/账本时自动更新当日净值；若某天未打开应用，后续刷新行情时将按历史收盘价自动反算补齐。",
                        style = MaterialTheme.typography.bodySmall,
                        color = theme.textMuted,
                    )
                }
            }
        } else {
            val first = points.first()
            val latest = points.last()
            val delta = latest.primaryValue - first.primaryValue
            val deltaPct = if (abs(first.primaryValue) > 1e-6) delta / abs(first.primaryValue) * 100.0 else 0.0

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = theme.trackGray.copy(alpha = 0.45f),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Column {
                            Text(
                                text = when (layer) {
                                    DailyNavLayer.ASSETS -> "最新净资产（${latest.date}）"
                                    DailyNavLayer.INVEST -> "最新投资市值（${latest.date}）"
                                    DailyNavLayer.STRATEGY -> "最新策略市值（${latest.date}）"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.textMuted,
                            )
                            Text(
                                text = formatMoney(latest.primaryValue),
                                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = theme.inkPrimary,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "较首期",
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.textMuted,
                            )
                            Text(
                                text = if (masked) "****" else "${formatSignedMoney(delta)} (${String.format("%+.2f%%", deltaPct)})",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = if (delta >= 0) theme.income else theme.expense,
                            )
                        }
                    }

                    DailyNavLineChart(
                        points = points,
                        lineColor = theme.primary,
                        gridColor = theme.hairline,
                        labelColor = theme.textMuted,
                        masked = masked,
                        formatValue = { state.displayPlainMoney(it) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp),
                    )
                }
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "按日明细（最新在前）",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.textSecondary,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                val reversed = points.indices.reversed().toList()
                reversed.forEachIndexed { pos, idx ->
                    val p = points[idx]
                    val prev = if (idx > 0) points[idx - 1].primaryValue else null
                    val dayDelta = prev?.let { p.primaryValue - it }
                    if (pos > 0) HorizontalDivider(color = theme.hairline)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = p.date,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = theme.inkPrimary,
                            )
                            Text(
                                text = "${p.secondaryLabel} ${formatMoney(p.secondaryValue)}" +
                                    (p.gainValue?.let { " · 利得 ${formatSignedMoney(it)}" } ?: ""),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = theme.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = formatMoney(p.primaryValue),
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = theme.inkPrimary,
                            )
                            Text(
                                text = dayDelta?.let { formatSignedMoney(it) } ?: "首期",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = when {
                                    dayDelta == null -> theme.textMuted
                                    dayDelta >= 0 -> theme.income
                                    else -> theme.expense
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyNavLineChart(
    points: List<DailyNavPoint>,
    lineColor: Color,
    gridColor: Color,
    labelColor: Color,
    masked: Boolean,
    formatValue: (Double) -> String,
    modifier: Modifier = Modifier,
) {
    val values = remember(points) { points.map { it.primaryValue } }
    val minVal = values.minOrNull() ?: 0.0
    val maxVal = values.maxOrNull() ?: 1.0
    val span = (maxVal - minVal).takeIf { it > 1e-6 } ?: 1.0

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (masked) "高 ****" else "高 ${formatValue(maxVal)}",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = labelColor,
            )
            Text(
                text = if (masked) "低 ****" else "低 ${formatValue(minVal)}",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = labelColor,
            )
        }
        Spacer(Modifier.height(4.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f || points.isEmpty()) return@Canvas
            val topPad = 8f
            val bottomPad = 8f
            val usableH = (h - topPad - bottomPad).coerceAtLeast(1f)

            drawLine(gridColor, Offset(0f, topPad), Offset(w, topPad), strokeWidth = 1f)
            drawLine(gridColor, Offset(0f, h - bottomPad), Offset(w, h - bottomPad), strokeWidth = 1f)

            val coords = points.mapIndexed { idx, p ->
                val x = if (points.size == 1) w * 0.5f else w * idx / (points.size - 1).toFloat()
                val norm = ((p.primaryValue - minVal) / span).toFloat().coerceIn(0f, 1f)
                val y = topPad + usableH * (1f - norm)
                Offset(x, y)
            }

            if (coords.size == 1) {
                drawCircle(color = lineColor, radius = 6f, center = coords.first())
                return@Canvas
            }

            val linePath = Path().apply {
                moveTo(coords.first().x, coords.first().y)
                for (i in 1 until coords.size) lineTo(coords[i].x, coords[i].y)
            }
            val fillPath = Path().apply {
                addPath(linePath)
                lineTo(coords.last().x, h - bottomPad)
                lineTo(coords.first().x, h - bottomPad)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(lineColor.copy(alpha = 0.22f), lineColor.copy(alpha = 0.01f)),
                    startY = topPad,
                    endY = h - bottomPad,
                ),
            )
            drawPath(
                path = linePath,
                color = lineColor,
                style = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawCircle(color = lineColor, radius = 5f, center = coords.last())
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = points.first().date,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = labelColor,
            )
            Text(
                text = points.last().date,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = labelColor,
            )
        }
    }
}
