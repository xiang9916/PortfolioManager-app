@file:OptIn(ExperimentalFoundationApi::class)

package io.portfoliomanager.android.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.portfoliomanager.android.domain.CategoryPeriodTotal
import io.portfoliomanager.android.domain.HomePeriod
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.ui.theme.LedgerDimens
import io.portfoliomanager.android.ui.theme.LocalLedgerSpacing
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import io.portfoliomanager.android.ui.theme.categoryCardBg
import io.portfoliomanager.android.ui.theme.parseHexColor

/** 主页：顶栏日期/周期切换 + 周期收支结余条 + 支出/收入两段 3 列马卡龙分类卡片网格。 */
@Composable
fun HomeScreen(
    state: MainUiState,
    listState: LazyListState = rememberLazyListState(),
    onSetDisplayCurrency: (String) -> Unit,
    onCyclePeriod: () -> Unit,
    onShiftAnchor: (Long) -> Unit,
    onOpenEntry: (CalculatorEntryRequest) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val spacing = LocalLedgerSpacing.current
    var showCurrencyPicker by remember { mutableStateOf(false) }
    var expenseExpanded by rememberSaveable { mutableStateOf(true) }
    var incomeExpanded by rememberSaveable { mutableStateOf(true) }
    val expenseTotals = remember(state.homeCategoryTotals) {
        state.homeCategoryTotals.filter { it.category.txType == TxType.EXPENSE }.sortedWith(compareBy({ it.category.sortOrder }, { it.category.id }))
    }
    val incomeTotals = remember(state.homeCategoryTotals) {
        state.homeCategoryTotals.filter { it.category.txType == TxType.INCOME }.sortedWith(compareBy({ it.category.sortOrder }, { it.category.id }))
    }
    val expenseRows = remember(expenseTotals) { expenseTotals.chunked(3) }
    val incomeRows = remember(incomeTotals) { incomeTotals.chunked(3) }
    val periodBadge = when (state.homePeriod) {
        HomePeriod.DAY -> "日"
        HomePeriod.MONTH -> "月"
        HomePeriod.YEAR -> "年"
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(theme.pageBg).navigationBarsPadding(),
        contentPadding = PaddingValues(bottom = LedgerDimens.ScrollBottomClearance),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(key = "home-top") {
            Column(modifier = Modifier.statusBarsPadding()) {
                LedgerTopBar(
                    left = {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .combinedClickable(onClick = { showCurrencyPicker = true })
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "日常账本",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = theme.primary,
                            )
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "切换展示币种", tint = theme.primary, modifier = Modifier.size(20.dp))
                        }
                    },
                    center = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { onShiftAnchor(-1L) }, modifier = Modifier.size(spacing.minTouchTarget)) {
                                Icon(Icons.Filled.KeyboardArrowLeft, contentDescription = "上一个周期", tint = theme.textSecondary, modifier = Modifier.size(22.dp))
                            }
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .combinedClickable(onClick = onCyclePeriod),
                                shape = RoundedCornerShape(50),
                                color = theme.surface,
                                border = BorderStroke(1.dp, theme.hairline),
                                shadowElevation = 0.dp,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = formatHomeAnchorLabel(state.homePeriod, state.homeAnchorDate, state.todayDate),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = theme.inkPrimary,
                                        maxLines = 1,
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = theme.barBg,
                                    ) {
                                        Text(
                                            text = periodBadge,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = theme.primary,
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Filled.KeyboardArrowDown,
                                        contentDescription = "切换周期（日/月/年）",
                                        tint = theme.textMuted,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                            IconButton(onClick = { onShiftAnchor(1L) }, modifier = Modifier.size(spacing.minTouchTarget)) {
                                Icon(Icons.Filled.KeyboardArrowRight, contentDescription = "下一个周期", tint = theme.textSecondary, modifier = Modifier.size(22.dp))
                            }
                        }
                    },
                    right = {
                        CircleIconButton(
                            onClick = {
                                onOpenEntry(
                                    CalculatorEntryRequest(
                                        presetType = TxType.EXPENSE,
                                        presetDate = state.homeAnchorDate,
                                    ),
                                )
                            },
                            size = spacing.minTouchTarget,
                            containerColor = theme.barBg,
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = "快速记账", tint = theme.primary, modifier = Modifier.size(22.dp))
                        }
                    },
                )
                if (state.missingFxCurrencies.isNotEmpty()) {
                    InfoBanner(
                        text = "缺少汇率：${state.missingFxCurrencies.sorted().joinToString("、")}，按 1:1 估算",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        color = theme.expense,
                    )
                }
            }
        }

        item(key = "period-summary") {
            PeriodSummaryStrip(
                state = state,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        categorySection(
            keyPrefix = "expense",
            title = "支出",
            amountText = state.displayMoney(state.homeExpenseTotalCny),
            amountColor = theme.expense,
            expanded = expenseExpanded,
            rows = expenseRows,
            formatAmount = { state.displayPlainMoney(it) },
            onToggle = { expenseExpanded = !expenseExpanded },
            onClick = { total ->
                onOpenEntry(
                    CalculatorEntryRequest(
                        presetType = TxType.EXPENSE,
                        presetCategoryId = total.category.id,
                        presetDate = state.homeAnchorDate,
                    ),
                )
            },
        )

        categorySection(
            keyPrefix = "income",
            title = "收入",
            amountText = state.displayMoney(state.homeIncomeTotalCny),
            amountColor = theme.income,
            expanded = incomeExpanded,
            rows = incomeRows,
            formatAmount = { state.displayPlainMoney(it) },
            onToggle = { incomeExpanded = !incomeExpanded },
            onClick = { total ->
                onOpenEntry(
                    CalculatorEntryRequest(
                        presetType = TxType.INCOME,
                        presetCategoryId = total.category.id,
                        presetDate = state.homeAnchorDate,
                    ),
                )
            },
        )

        if (expenseTotals.isEmpty() && incomeTotals.isEmpty()) {
            item(key = "home-empty") {
                SectionCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    EmptyHint("当前没有可用分类。")
                }
            }
        }
    }

    if (showCurrencyPicker) {
        CurrencyPickerDialog(
            state = state,
            onDismiss = { showCurrencyPicker = false },
            onSelect = { code ->
                onSetDisplayCurrency(code)
                showCurrencyPicker = false
            },
        )
    }

}

/** 紧凑周期汇总条：支出 / 收入 / 结余三列等宽。 */
@Composable
private fun PeriodSummaryStrip(state: MainUiState, modifier: Modifier = Modifier) {
    val theme = LocalLedgerTheme.current
    val income = state.homeIncomeTotalCny
    val expense = state.homeExpenseTotalCny
    val balance = income - expense
    val balanceColor = when {
        balance > 0.0 -> theme.income
        balance < 0.0 -> theme.expense
        else -> theme.inkPrimary
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = theme.surface,
        border = BorderStroke(1.dp, theme.hairline),
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SummaryColumn("支出", state.displayMoney(expense), theme.expense, Modifier.weight(1f))
            SummaryColumn("收入", state.displayMoney(income), theme.income, Modifier.weight(1f))
            SummaryColumn("结余", state.displayMoney(balance, signed = true), balanceColor, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SummaryColumn(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    val theme = LocalLedgerTheme.current
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = theme.textMuted)
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun LazyListScope.categorySection(
    keyPrefix: String,
    title: String,
    amountText: String,
    amountColor: Color,
    expanded: Boolean,
    rows: List<List<CategoryPeriodTotal>>,
    formatAmount: (Double) -> String,
    onToggle: () -> Unit,
    onClick: (CategoryPeriodTotal) -> Unit,
) {
    item(key = "$keyPrefix-section-header") {
        CategorySectionHeader(
            title = title,
            amountText = amountText,
            amountColor = amountColor,
            expanded = expanded,
            onToggle = onToggle,
        )
    }
    if (expanded) {
        if (rows.isEmpty()) {
            item(key = "$keyPrefix-section-empty") {
                EmptyHint("暂无${title}分类", modifier = Modifier.padding(horizontal = 16.dp))
            }
        } else {
            items(
                items = rows,
                key = { rowItems -> "$keyPrefix-row-${rowItems.first().category.id}" },
                contentType = { "$keyPrefix-category-row" },
            ) { rowItems ->
                CategoryCardRow(
                    rowItems = rowItems,
                    formatAmount = formatAmount,
                    onClick = onClick,
                )
            }
        }
    }
}

@Composable
private fun CategorySectionHeader(
    title: String,
    amountText: String,
    amountColor: Color,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "home_section_arrow",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .combinedClickable(onClick = onToggle)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "$title $amountText",
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = theme.inkPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(50))
                .background(amountColor),
        )
        Spacer(Modifier.width(6.dp))
        Icon(
            imageVector = Icons.Filled.KeyboardArrowDown,
            contentDescription = if (expanded) "折叠" else "展开",
            tint = theme.textMuted,
            modifier = Modifier.size(22.dp).rotate(arrowRotation),
        )
    }
}

@Composable
private fun CategoryCardRow(
    rowItems: List<CategoryPeriodTotal>,
    formatAmount: (Double) -> String,
    onClick: (CategoryPeriodTotal) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        rowItems.forEach { total ->
            MacaronCategoryCard(
                total = total,
                displayAmount = formatAmount(total.amountCny),
                modifier = Modifier.weight(1f),
                onClick = { onClick(total) },
            )
        }
        repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun MacaronCategoryCard(
    total: CategoryPeriodTotal,
    displayAmount: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val category = total.category
    val bg = categoryCardBg(category.cardBgHex, category.colorHex, theme.isDark)
    val accent = parseHexColor(category.colorHex, theme.primary)
    Column(
        modifier = modifier
            .height(112.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = category.name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = theme.inkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        CategoryIcon(
            iconKey = category.iconKey,
            categoryName = category.name,
            accentColor = accent,
            size = 42.dp,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = displayAmount,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = theme.inkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontSize = 14.sp,
        )
    }
}
