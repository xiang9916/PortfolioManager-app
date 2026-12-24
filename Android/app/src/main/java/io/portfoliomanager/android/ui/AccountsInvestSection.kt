package io.portfoliomanager.android.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.portfoliomanager.android.domain.AssetMarket
import io.portfoliomanager.android.domain.Pool
import io.portfoliomanager.android.domain.PositionValuation
import io.portfoliomanager.android.domain.StrategyGroup
import io.portfoliomanager.android.ui.theme.LocalLedgerSpacing
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme

internal enum class InvestViewMode(val label: String) {
    BY_STRATEGY("按策略分组"),
    BY_MARKET("按地区市场"),
    FLAT("平铺展示"),
}

/** 投资区完整卡片：总成本/未实现资本利得/策略分组小计/持仓市值全部跟随顶栏展示币种折算。 */
@Composable
internal fun AccountsInvestCard(
    state: MainUiState,
    masked: Boolean,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    investViewMode: InvestViewMode,
    onChangeViewMode: (InvestViewMode) -> Unit,
    marketFilter: AssetMarket?,
    onChangeMarketFilter: (AssetMarket?) -> Unit,
    strategyGroups: List<StrategyGroup>,
    sortedPositions: List<PositionValuation>,
    filteredPositions: List<PositionValuation>,
    assetCountByGroup: Map<String, Int>,
    collapsedStrategyGroups: MutableMap<String, Boolean>,
    onOpenGroupManager: () -> Unit,
    onOpenStrategyAssign: () -> Unit,
    onOpenCreateStrategyGroup: () -> Unit,
    onRefreshMarket: () -> Unit,
    onAddHolding: () -> Unit,
    onClickPosition: (PositionValuation) -> Unit,
    onReorderGroupPositions: (List<String>) -> Unit,
    onReorderAllPositions: (List<String>) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val spacing = LocalLedgerSpacing.current
    val valuation = state.portfolioValuation
    val domesticValue = valuation.byPool[Pool.DOMESTIC]?.marketValueCny ?: 0.0
    val overseasValue = valuation.byPool[Pool.OVERSEAS]?.marketValueCny ?: 0.0
    val poolTotal = domesticValue + overseasValue
    val domesticShare = if (poolTotal > 0.0) domesticValue / poolTotal else 0.0
    val pnl = valuation.unrealizedPnlCny
    val costTotal = valuation.totalCostCny
    val pnlRatio = if (costTotal > 0.0) pnl / costTotal * 100.0 else null

    CollapsibleAccountGroupCard(
        title = "投资",
        summaryPrefix = "",
        summaryAmount = if (masked) "****" else state.displayMoney(valuation.totalMarketValueCny),
        summaryColor = theme.inkPrimary,
        expanded = expanded,
        onToggle = onToggleExpanded,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.cardPaddingHorizontal, vertical = spacing.cardPaddingVertical),
        ) {
            // 总成本 & 未实现资本利得（跟随展示币种折算）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(theme.trackGray.copy(alpha = if (theme.isDark) 0.50f else 0.55f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("总成本", style = MaterialTheme.typography.labelSmall, color = theme.textMuted)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (masked) "****" else state.displayMoney(costTotal),
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = theme.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(26.dp)
                        .background(theme.hairline),
                )
                Column(modifier = Modifier.weight(1.25f), horizontalAlignment = Alignment.End) {
                    Text("未实现资本利得", style = MaterialTheme.typography.labelSmall, color = theme.textMuted)
                    Spacer(Modifier.height(2.dp))
                    val pnlColor = if (pnl >= 0.0) theme.income else theme.expense
                    Text(
                        text = if (masked) {
                            "****"
                        } else {
                            buildString {
                                append(state.displayMoney(pnl, signed = true))
                                if (pnlRatio != null) append(" (${formatPercent(pnlRatio)})")
                            }
                        },
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = pnlColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(modifier = Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(theme.primary))
                    Text(
                        text = if (poolTotal > 0.0) "境内 ${formatPercent(domesticShare * 100.0, 0, signed = false)}" else "境内 0%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = theme.textSecondary,
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(modifier = Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(theme.accent))
                    Text(
                        text = if (poolTotal > 0.0) "境外 ${formatPercent((1.0 - domesticShare) * 100.0, 0, signed = false)}" else "境外 0%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = theme.textSecondary,
                    )
                }
                Text(
                    text = "${sortedPositions.size} 只标的",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = theme.textMuted,
                )
            }
            Spacer(Modifier.height(5.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(theme.trackGray),
            ) {
                val domWeight = domesticShare.toFloat().coerceIn(0f, 1f)
                val ovsWeight = (1f - domWeight).coerceIn(0f, 1f)
                if (poolTotal > 0.0 && domWeight > 0f) {
                    Box(
                        modifier = Modifier
                            .weight(domWeight.coerceAtLeast(0.01f))
                            .height(5.dp)
                            .background(theme.primary),
                    )
                }
                if (poolTotal > 0.0 && domWeight > 0f && ovsWeight > 0f) {
                    Spacer(Modifier.width(2.dp))
                }
                if (poolTotal > 0.0 && ovsWeight > 0f) {
                    Box(
                        modifier = Modifier
                            .weight(ovsWeight.coerceAtLeast(0.01f))
                            .height(5.dp)
                            .background(theme.accent),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            // 统一现代分段控制器
            LedgerSegmentedControl(
                options = InvestViewMode.entries,
                selected = investViewMode,
                labelOf = { mode ->
                    when (mode) {
                        InvestViewMode.BY_STRATEGY -> "策略分组"
                        InvestViewMode.BY_MARKET -> "地区市场"
                        InvestViewMode.FLAT -> "全部平铺"
                    }
                },
                onSelect = onChangeViewMode,
            )
            Spacer(Modifier.height(10.dp))
            // 紧凑操作工具栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (investViewMode == InvestViewMode.BY_STRATEGY) {
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onOpenGroupManager),
                        shape = RoundedCornerShape(50),
                        color = theme.subtleTagBg,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Menu, contentDescription = null, tint = theme.textSecondary, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("分组", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = theme.textSecondary)
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onOpenStrategyAssign),
                        shape = RoundedCornerShape(50),
                        color = theme.subtleTagBg,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Settings, contentDescription = null, tint = theme.textSecondary, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("归组", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = theme.textSecondary)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                RefreshMarketButton(syncing = state.syncingMarket, onClick = onRefreshMarket)
                AddHoldingButton(onClick = onAddHolding)
            }

            if (investViewMode == InvestViewMode.BY_MARKET) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactFilterChip(label = "全部", selected = marketFilter == null) { onChangeMarketFilter(null) }
                    AssetMarket.entries.forEach { market ->
                        CompactFilterChip(
                            label = market.name,
                            selected = marketFilter == market,
                        ) { onChangeMarketFilter(market) }
                    }
                }
            }
        }

        FullRowDivider()

        when (investViewMode) {
            InvestViewMode.BY_STRATEGY -> {
                val totalInvestCny = valuation.totalMarketValueCny
                val visibleGroups = strategyGroups.filter { grp ->
                    val cnt = assetCountByGroup[grp.id] ?: 0
                    !(grp.isDefault && cnt == 0)
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (visibleGroups.isEmpty() && sortedPositions.isEmpty()) {
                        EmptyHint("暂无证券持仓，点击「+ 持仓」录入或新建策略分组。")
                    } else {
                        visibleGroups.forEachIndexed { grpIdx, grp ->
                            if (grpIdx > 0) FullRowDivider()
                            val groupPositions = sortedPositions.filter {
                                it.strategyGroupId.ifBlank { StrategyGroup.DEFAULT_ID } == grp.id
                            }
                            val groupVal = groupPositions.sumOf { it.marketValueCny }
                            val groupShare = if (totalInvestCny > 0.0) groupVal / totalInvestCny * 100.0 else 0.0
                            val isGroupExpanded = collapsedStrategyGroups[grp.id] != true
                            // 扁平化现代分组头：左侧弹性占位 + 右侧金额/占比与箭头严格右对齐
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(theme.trackGray.copy(alpha = if (theme.isDark) 0.30f else 0.40f))
                                    .clickable { collapsedStrategyGroups[grp.id] = isGroupExpanded }
                                    .padding(horizontal = spacing.cardPaddingHorizontal, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    StrategyGroupBadge(iconKey = grp.icon, sizeDp = 24)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = grp.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = theme.inkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    SubtleInlineTag("${groupPositions.size}")
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = if (masked) "****" else state.displayMoney(groupVal),
                                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.SemiBold,
                                        color = theme.inkPrimary,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = if (masked) "****" else formatPercent(groupShare, 1, signed = false),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = theme.textMuted,
                                        maxLines = 1,
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Filled.KeyboardArrowDown,
                                    contentDescription = if (isGroupExpanded) "折叠分组" else "展开分组",
                                    tint = theme.textMuted,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .rotate(if (isGroupExpanded) 0f else -90f),
                                )
                            }
                            if (isGroupExpanded) {
                                if (groupPositions.isEmpty()) {
                                    EmptyHint("该策略分组暂无资产，可在「归组」中分配。")
                                } else {
                                    ReorderableHoldingList(
                                        state = state,
                                        positions = groupPositions,
                                        missingAssetKeys = valuation.missingAssetKeys,
                                        masked = masked,
                                        onClickPosition = onClickPosition,
                                        onReorder = onReorderGroupPositions,
                                    )
                                }
                            }
                        }
                    }
                    FullRowDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenCreateStrategyGroup)
                            .padding(vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "+ 新建策略分组",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = theme.primary,
                        )
                    }
                }
            }

            InvestViewMode.BY_MARKET -> {
                if (filteredPositions.isEmpty()) {
                    EmptyHint(
                        if (marketFilter == null) "暂无证券持仓，点击「+ 持仓」录入并自动获取行情。" else "该市场暂无持仓。",
                    )
                } else {
                    filteredPositions.forEachIndexed { index, position ->
                        if (index > 0) InsetRowDivider()
                        HoldingRow(
                            state = state,
                            position = position,
                            missingAsset = position.assetKey in valuation.missingAssetKeys,
                            masked = masked,
                            onClick = { onClickPosition(position) },
                        )
                    }
                }
            }

            InvestViewMode.FLAT -> {
                if (sortedPositions.isEmpty()) {
                    EmptyHint("暂无证券持仓，点击「+ 持仓」录入并自动获取行情。")
                } else {
                    ReorderableHoldingList(
                        state = state,
                        positions = sortedPositions,
                        missingAssetKeys = valuation.missingAssetKeys,
                        masked = masked,
                        onClickPosition = onClickPosition,
                        onReorder = onReorderAllPositions,
                    )
                }
            }
        }
    }
}

/** 证券持仓列表：隐藏常驻手柄，长按触发震动与浮起拖拽，按每行实测高度动态交换。 */
@Composable
internal fun ReorderableHoldingList(
    state: MainUiState,
    positions: List<PositionValuation>,
    missingAssetKeys: Set<String>,
    masked: Boolean,
    onClickPosition: (PositionValuation) -> Unit,
    onReorder: (List<String>) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val haptic = LocalHapticFeedback.current
    val fallbackHeightPx = with(LocalDensity.current) { 58.dp.toPx() }
    val dividerHeightPx = with(LocalDensity.current) { 0.5.dp.toPx() }
    val items = remember { mutableStateListOf<PositionValuation>() }
    val itemHeights = remember { mutableStateMapOf<String, Int>() }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(positions) {
        if (draggingKey == null) {
            items.clear()
            items.addAll(positions)
        }
    }
    val canReorder = items.size > 1

    Column(modifier = Modifier.fillMaxWidth()) {
        items.forEachIndexed { index, position ->
            androidx.compose.runtime.key(position.assetKey) {
                val isDragging = draggingKey == position.assetKey
                val scale by animateFloatAsState(
                    targetValue = if (isDragging) 1.015f else 1f,
                    animationSpec = tween(140),
                    label = "holding_drag_scale",
                )
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (index > 0) InsetRowDivider()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { size -> if (size.height > 0) itemHeights[position.assetKey] = size.height }
                            .zIndex(if (isDragging) 10f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragging) dragOffsetY else 0f
                                scaleX = scale
                                scaleY = scale
                                shadowElevation = if (isDragging) 12f else 0f
                            }
                            .clip(RoundedCornerShape(if (isDragging) 12.dp else 0.dp))
                            .background(if (isDragging) theme.barBg.copy(alpha = 0.85f) else Color.Transparent)
                            .then(
                                if (canReorder) {
                                    Modifier.pointerInput(position.assetKey) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                draggingKey = position.assetKey
                                                dragOffsetY = 0f
                                            },
                                            onDragEnd = {
                                                draggingKey = null
                                                dragOffsetY = 0f
                                                onReorder(items.map { it.assetKey })
                                            },
                                            onDragCancel = {
                                                draggingKey = null
                                                dragOffsetY = 0f
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragOffsetY += dragAmount.y
                                                var cur = items.indexOfFirst { it.assetKey == position.assetKey }
                                                while (cur >= 0) {
                                                    var swapped = false
                                                    if (cur < items.lastIndex) {
                                                        val nextStep = (itemHeights[items[cur + 1].assetKey] ?: fallbackHeightPx.toInt()).toFloat() + dividerHeightPx
                                                        if (dragOffsetY > nextStep * 0.55f) {
                                                            val moved = items.removeAt(cur)
                                                            items.add(cur + 1, moved)
                                                            dragOffsetY -= nextStep
                                                            cur += 1
                                                            swapped = true
                                                        }
                                                    }
                                                    if (!swapped && cur > 0) {
                                                        val prevStep = (itemHeights[items[cur - 1].assetKey] ?: fallbackHeightPx.toInt()).toFloat() + dividerHeightPx
                                                        if (dragOffsetY < -prevStep * 0.55f) {
                                                            val moved = items.removeAt(cur)
                                                            items.add(cur - 1, moved)
                                                            dragOffsetY += prevStep
                                                            cur -= 1
                                                            swapped = true
                                                        }
                                                    }
                                                    if (!swapped) break
                                                }
                                            },
                                        )
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        HoldingRow(
                            state = state,
                            position = position,
                            missingAsset = position.assetKey in missingAssetKeys,
                            masked = masked,
                            onClick = { if (draggingKey == null) onClickPosition(position) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun HoldingRow(
    state: MainUiState,
    position: PositionValuation,
    missingAsset: Boolean,
    masked: Boolean,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val spacing = LocalLedgerSpacing.current
    val hasQuote = position.quotePrice != null
    val pnlRatio = if (position.costCny > 0.0) position.unrealizedPnlCny / position.costCny * 100.0 else null
    val pnlColor = if (position.unrealizedPnlCny >= 0.0) theme.income else theme.expense
    val marketTag = position.market?.name ?: "未识别"
    val poolTag = if (position.pool == Pool.DOMESTIC) "境内" else "境外"
    val metaLine = buildString {
        append(position.assetKey)
        append(" · ")
        append(marketTag)
        append(" · ")
        append(poolTag)
        if (hasQuote && !masked) {
            append(" · ")
            append(formatTrimMoney(position.quotePrice!!, position.currency))
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = spacing.rowPaddingHorizontal, vertical = spacing.rowPaddingVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HoldingIcon(market = position.market, size = spacing.rowIconSize)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = position.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (missingAsset) {
                    Spacer(Modifier.width(6.dp))
                    SubtleInlineTag("缺档案")
                }
            }
            Spacer(Modifier.height(1.5.dp))
            Text(
                text = metaLine,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = theme.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = if (masked) "****" else state.displayMoney(position.marketValueCny),
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = theme.inkPrimary,
                maxLines = 1,
            )
            Spacer(Modifier.height(1.5.dp))
            if (!hasQuote) {
                Text(
                    text = "缺行情",
                    style = MaterialTheme.typography.labelSmall,
                    color = theme.expense,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            } else if (masked) {
                Text("****", style = MaterialTheme.typography.labelSmall, color = theme.textMuted)
            } else {
                Text(
                    text = pnlRatio?.let { formatPercent(it) } ?: "--",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = pnlColor,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CompactFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val shape = RoundedCornerShape(50)
    Surface(
        modifier = Modifier
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (selected) theme.primary else theme.subtleTagBg,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else theme.textSecondary,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun RefreshMarketButton(
    syncing: Boolean,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val shape = RoundedCornerShape(50)
    Surface(
        modifier = Modifier
            .clip(shape)
            .clickable(enabled = !syncing, onClick = onClick),
        shape = shape,
        color = theme.subtleTagBg,
        contentColor = theme.primary,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (syncing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.6.dp,
                    color = theme.primary,
                )
            } else {
                RefreshGlyph(tint = theme.primary, size = 13.dp)
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (syncing) "更新中" else "刷新",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun AddHoldingButton(onClick: () -> Unit) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = theme.barBg,
        contentColor = theme.primary,
    ) {
        Text(
            text = "+ 持仓",
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}
