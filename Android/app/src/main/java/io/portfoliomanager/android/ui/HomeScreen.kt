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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.CategoryPeriodTotal
import io.portfoliomanager.android.domain.HomePeriod
import io.portfoliomanager.android.domain.Subcategory
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.ui.theme.LedgerDimens
import io.portfoliomanager.android.ui.theme.LocalLedgerSpacing
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import io.portfoliomanager.android.ui.theme.parseHexColor

/** 主页：极简金融风顶栏 + 周期收支概览卡 + 高级白底微光 3 列分类网格（零消费自动降噪）。 */
@Composable
fun HomeScreen(
    state: MainUiState,
    listState: LazyListState = rememberLazyListState(),
    onCyclePeriod: () -> Unit,
    onShiftAnchor: (Long) -> Unit,
    onOpenEntry: (CalculatorEntryRequest) -> Unit,
    onOpenDailyNavHistory: () -> Unit = {},
    onSelectBook: (Long) -> Unit,
    onCreateBook: (String, String, Long?) -> Unit,
    onRenameBook: (Long, String) -> Unit,
    onReorderBooks: (List<Long>) -> Unit,
    onDeleteBook: (Long) -> Unit,
    onSaveCategory: (Category, List<Subcategory>) -> Unit,
    onReorderCategories: (TxType, List<Long>) -> Unit,
    onDeleteCategory: (Long) -> Unit,
    onRestoreDefaultCategories: (TxType) -> Unit,
    onSaveSubcategory: (Long, String, Long?) -> Unit,
    onReorderSubcategories: (Long, List<Long>) -> Unit,
    onDeleteSubcategory: (Long) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val spacing = LocalLedgerSpacing.current
    var showBookManager by remember { mutableStateOf(false) }
    var showCategoryManager by remember { mutableStateOf(false) }
    var categoryManagerType by remember { mutableStateOf(TxType.EXPENSE) }
    var categoryManagerEditId by remember { mutableStateOf<Long?>(null) }
    var expenseExpanded by rememberSaveable { mutableStateOf(true) }
    var incomeExpanded by rememberSaveable { mutableStateOf(true) }
    val totalsByCategory = remember(state.homeCategoryTotals) {
        state.homeCategoryTotals.associateBy { it.category.id }
    }
    val expenseTotals = remember(state.activeBookCategories, totalsByCategory) {
        state.activeBookCategories
            .filter { it.txType == TxType.EXPENSE }
            .sortedWith(compareBy({ it.sortOrder }, { it.id }))
            .map { category -> totalsByCategory[category.id] ?: CategoryPeriodTotal(category, 0.0) }
    }
    val incomeTotals = remember(state.activeBookCategories, totalsByCategory) {
        state.activeBookCategories
            .filter { it.txType == TxType.INCOME }
            .sortedWith(compareBy({ it.sortOrder }, { it.id }))
            .map { category -> totalsByCategory[category.id] ?: CategoryPeriodTotal(category, 0.0) }
    }
    val expenseRows = remember(expenseTotals) {
        (expenseTotals.map { HomeGridCell(it, null) } + HomeGridCell(null, TxType.EXPENSE)).chunked(3)
    }
    val incomeRows = remember(incomeTotals) {
        (incomeTotals.map { HomeGridCell(it, null) } + HomeGridCell(null, TxType.INCOME)).chunked(3)
    }
    val periodBadge = when (state.homePeriod) {
        HomePeriod.DAY -> "日"
        HomePeriod.MONTH -> "月"
        HomePeriod.YEAR -> "年"
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(theme.pageBg)
            .navigationBarsPadding(),
        contentPadding = PaddingValues(bottom = LedgerDimens.ScrollBottomClearance),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "home-top") {
            Column(modifier = Modifier.statusBarsPadding()) {
                LedgerTopBar(
                    left = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "账本",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = theme.inkPrimary,
                            )
                            BookBadgePill(
                                book = state.activeBook,
                                onClick = { showBookManager = true },
                            )
                        }
                    },
                    center = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { onShiftAnchor(-1L) },
                                modifier = Modifier.size(spacing.minTouchTarget),
                            ) {
                                Icon(
                                    Icons.Filled.KeyboardArrowLeft,
                                    contentDescription = "上一个周期",
                                    tint = theme.textSecondary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .combinedClickable(onClick = onCyclePeriod),
                                shape = RoundedCornerShape(50),
                                color = if (theme.isDark) theme.surfaceElevated else theme.surface,
                                border = BorderStroke(1.dp, theme.hairline),
                                shadowElevation = 0.dp,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = formatHomeAnchorLabel(state.homePeriod, state.homeAnchorDate, state.todayDate),
                                        style = MaterialTheme.typography.labelLarge,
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
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onShiftAnchor(1L) },
                                modifier = Modifier.size(spacing.minTouchTarget),
                            ) {
                                Icon(
                                    Icons.Filled.KeyboardArrowRight,
                                    contentDescription = "下一个周期",
                                    tint = theme.textSecondary,
                                    modifier = Modifier.size(20.dp),
                                )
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
                            containerColor = theme.primary,
                            contentColor = theme.heroOnSurface,
                            contentDescription = "快速记账",
                        ) {
                            Icon(
                                Icons.Filled.Add,
                                contentDescription = "快速记账",
                                tint = theme.heroOnSurface,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                )
                if (state.missingFxCurrencies.isNotEmpty()) {
                    InfoBanner(
                        text = "缺少汇率：${state.missingFxCurrencies.sorted().joinToString("、")}，按 1:1 估算",
                        modifier = Modifier.padding(horizontal = spacing.screenHorizontal, vertical = 4.dp),
                        color = theme.expense,
                    )
                }
            }
        }

        item(key = "period-summary") {
            PeriodOverviewCard(
                state = state,
                modifier = Modifier.padding(horizontal = spacing.screenHorizontal, vertical = 2.dp),
            )
        }

        item(key = "daily-nav-entry") {
            val snapCount = state.snapshot.dailyNavSnapshots.size
            val latestSnap = state.snapshot.dailyNavSnapshots.lastOrNull()
            val netWorthText = if (state.privacyMasked) {
                "****"
            } else {
                state.displayMoney(state.netWorthSummary.netWorthCny)
            }
            val subText = if (snapCount == 0) {
                "将于 2027-01-01 自动记录第一期"
            } else {
                "已记录 $snapCount 期 · 最新 ${latestSnap?.date ?: ""}"
            }
            SectionCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.screenHorizontal, vertical = 2.dp),
                contentPadding = PaddingValues(0.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenDailyNavHistory)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(theme.barBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        TrendLineGlyph(tint = theme.primary, size = 18.dp)
                    }
                    Spacer(Modifier.width(11.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "每日净值回溯",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = theme.inkPrimary,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subText,
                            style = MaterialTheme.typography.labelSmall,
                            color = theme.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "当前净资产",
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.textMuted,
                            )
                            Text(
                                text = netWorthText,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = theme.primary,
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowRight,
                            contentDescription = "查看每日净值回溯",
                            tint = theme.textMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        categorySection(
            keyPrefix = "expense",
            title = "支出",
            amountText = state.bookMoney(state.homeExpenseTotalCny),
            amountColor = theme.expense,
            expanded = expenseExpanded,
            rows = expenseRows,
            horizontalPadding = spacing.screenHorizontal,
            formatAmount = { state.bookPlainMoney(it) },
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
            onLongClick = { category ->
                categoryManagerType = category.txType
                categoryManagerEditId = category.id
                showCategoryManager = true
            },
            onManageCategories = {
                categoryManagerType = TxType.EXPENSE
                categoryManagerEditId = null
                showCategoryManager = true
            },
        )

        categorySection(
            keyPrefix = "income",
            title = "收入",
            amountText = state.bookMoney(state.homeIncomeTotalCny),
            amountColor = theme.income,
            expanded = incomeExpanded,
            rows = incomeRows,
            horizontalPadding = spacing.screenHorizontal,
            formatAmount = { state.bookPlainMoney(it) },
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
            onLongClick = { category ->
                categoryManagerType = category.txType
                categoryManagerEditId = category.id
                showCategoryManager = true
            },
            onManageCategories = {
                categoryManagerType = TxType.INCOME
                categoryManagerEditId = null
                showCategoryManager = true
            },
        )

        if (expenseTotals.isEmpty() && incomeTotals.isEmpty()) {
            item(key = "home-empty") {
                SectionCard(modifier = Modifier.padding(horizontal = spacing.screenHorizontal, vertical = 8.dp)) {
                    EmptyHint("当前没有可用分类。")
                }
            }
        }
    }

    if (showBookManager) {
        BookManagerSheet(
            state = state,
            onDismiss = { showBookManager = false },
            onSelectBook = onSelectBook,
            onCreateBook = onCreateBook,
            onRenameBook = onRenameBook,
            onReorderBooks = onReorderBooks,
            onDeleteBook = onDeleteBook,
        )
    }

    if (showCategoryManager) {
        CategoryManagerSheet(
            state = state,
            onDismiss = {
                showCategoryManager = false
                categoryManagerEditId = null
            },
            onSaveCategory = onSaveCategory,
            onReorderCategories = onReorderCategories,
            onDeleteCategory = onDeleteCategory,
            onRestoreDefaultCategories = onRestoreDefaultCategories,
            onSaveSubcategory = onSaveSubcategory,
            onReorderSubcategories = onReorderSubcategories,
            onDeleteSubcategory = onDeleteSubcategory,
            initialEditCategoryId = categoryManagerEditId,
        )
    }
}

/** 周期收支概览卡：突出周期结余核心数字，辅以支出/收入对比与可视化进度条。 */
@Composable
private fun PeriodOverviewCard(state: MainUiState, modifier: Modifier = Modifier) {
    val theme = LocalLedgerTheme.current
    val income = state.homeIncomeTotalCny
    val expense = state.homeExpenseTotalCny
    val balance = income - expense
    val totalFlow = income + expense
    val expenseShare = if (totalFlow > 0.0) (expense / totalFlow).toFloat().coerceIn(0f, 1f) else 0f
    val periodName = when (state.homePeriod) {
        HomePeriod.DAY -> "当日"
        HomePeriod.MONTH -> "本月"
        HomePeriod.YEAR -> "本年"
    }
    val balanceColor = when {
        balance > 0.0 -> theme.income
        balance < 0.0 -> theme.expense
        else -> theme.inkPrimary
    }

    SectionCard(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${periodName}结余",
                    style = MaterialTheme.typography.labelMedium,
                    color = theme.textMuted,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = state.bookMoney(balance, signed = true),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = balanceColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (totalFlow > 0.0 && income > 0.0) {
                val savingsRate = ((income - expense) / income * 100.0)
                Pill(
                    text = "结余率 ${formatPercent(savingsRate, 0)}",
                    color = if (savingsRate >= 0.0) theme.income else theme.expense,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        // 双色收支对比细轨
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(50))
                .background(theme.trackGray),
        ) {
            if (totalFlow > 0.0) {
                if (expenseShare > 0f) {
                    Box(
                        modifier = Modifier
                            .weight(expenseShare.coerceAtLeast(0.01f))
                            .height(5.dp)
                            .background(theme.expense),
                    )
                }
                val incomeShare = (1f - expenseShare).coerceAtLeast(0f)
                if (expenseShare > 0f && incomeShare > 0f) {
                    Spacer(Modifier.width(2.dp))
                }
                if (incomeShare > 0f) {
                    Box(
                        modifier = Modifier
                            .weight(incomeShare.coerceAtLeast(0.01f))
                            .height(5.dp)
                            .background(theme.income),
                    )
                }
            }
        }
        Spacer(Modifier.height(11.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FlowMetricItem(
                dotColor = theme.expense,
                label = "${periodName}支出",
                value = state.bookMoney(expense),
                valueColor = theme.inkPrimary,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(28.dp)
                    .background(theme.hairline)
                    .align(Alignment.CenterVertically),
            )
            FlowMetricItem(
                dotColor = theme.income,
                label = "${periodName}收入",
                value = state.bookMoney(income),
                valueColor = theme.inkPrimary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun FlowMetricItem(
    dotColor: Color,
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    val theme = LocalLedgerTheme.current
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(label, style = MaterialTheme.typography.labelSmall, color = theme.textMuted)
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private data class HomeGridCell(
    val total: CategoryPeriodTotal?,
    val manageType: TxType?,
)

private fun LazyListScope.categorySection(
    keyPrefix: String,
    title: String,
    amountText: String,
    amountColor: Color,
    expanded: Boolean,
    rows: List<List<HomeGridCell>>,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    formatAmount: (Double) -> String,
    onToggle: () -> Unit,
    onClick: (CategoryPeriodTotal) -> Unit,
    onLongClick: (Category) -> Unit,
    onManageCategories: () -> Unit,
) {
    item(key = "$keyPrefix-section-header") {
        CategorySectionHeader(
            title = title,
            amountText = amountText,
            amountColor = amountColor,
            expanded = expanded,
            horizontalPadding = horizontalPadding,
            onToggle = onToggle,
        )
    }
    if (expanded) {
        if (rows.isEmpty()) {
            item(key = "$keyPrefix-section-empty") {
                EmptyHint("暂无${title}分类", modifier = Modifier.padding(horizontal = horizontalPadding))
            }
        } else {
            items(
                items = rows,
                key = { rowItems ->
                    val first = rowItems.first()
                    "$keyPrefix-row-${first.total?.category?.id ?: "manage-${first.manageType}"}"
                },
                contentType = { "$keyPrefix-category-row" },
            ) { rowItems ->
                CategoryCardRow(
                    rowItems = rowItems,
                    horizontalPadding = horizontalPadding,
                    formatAmount = formatAmount,
                    onClick = onClick,
                    onLongClick = onLongClick,
                    onManageCategories = onManageCategories,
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
    horizontalPadding: androidx.compose.ui.unit.Dp,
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
            .padding(horizontal = horizontalPadding + 2.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 3.5.dp, height = 14.dp)
                .clip(RoundedCornerShape(50))
                .background(amountColor),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = theme.inkPrimary,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = amountText,
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = amountColor,
            maxLines = 1,
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.Filled.KeyboardArrowDown,
            contentDescription = if (expanded) "折叠" else "展开",
            tint = theme.textMuted,
            modifier = Modifier
                .size(20.dp)
                .rotate(arrowRotation),
        )
    }
}

@Composable
private fun CategoryCardRow(
    rowItems: List<HomeGridCell>,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    formatAmount: (Double) -> String,
    onClick: (CategoryPeriodTotal) -> Unit,
    onLongClick: (Category) -> Unit,
    onManageCategories: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        rowItems.forEach { cell ->
            val total = cell.total
            if (total != null) {
                CategoryGridCard(
                    total = total,
                    displayAmount = formatAmount(total.amountCny),
                    modifier = Modifier.weight(1f),
                    onClick = { onClick(total) },
                    onLongClick = { onLongClick(total.category) },
                )
            } else {
                ManageCategoryCard(
                    txType = cell.manageType ?: TxType.EXPENSE,
                    modifier = Modifier.weight(1f),
                    onClick = onManageCategories,
                )
            }
        }
        repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** 分类网格末尾的「管理分类」卡片。 */
@Composable
private fun ManageCategoryCard(
    txType: TxType,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val surfaceColor = if (theme.isDark) theme.surfaceElevated else theme.surface
    Surface(
        modifier = modifier
            .height(104.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, theme.primary.copy(alpha = 0.30f)),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(theme.barBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = "管理分类",
                    tint = theme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "管理分类",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = theme.primary,
                maxLines = 1,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (txType == TxType.EXPENSE) "支出分类" else "收入分类",
                style = MaterialTheme.typography.labelSmall,
                color = theme.textMuted,
                maxLines = 1,
            )
        }
    }
}

/** 极简现代分类网格卡片：统一白底细描边 + 轻盈分类色图标；零金额自动降噪弱化，消费类目一目了然。 */
@Composable
private fun CategoryGridCard(
    total: CategoryPeriodTotal,
    displayAmount: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
) {
    val theme = LocalLedgerTheme.current
    val category = total.category
    val accent = parseHexColor(category.colorHex, theme.primary)
    val hasAmount = kotlin.math.abs(total.amountCny) > 0.0001
    val surfaceColor = if (theme.isDark) theme.surfaceElevated else theme.surface
    val borderColor = if (hasAmount) {
        accent.copy(alpha = if (theme.isDark) 0.42f else 0.34f)
    } else {
        theme.hairline
    }

    Surface(
        modifier = modifier
            .height(104.dp)
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(16.dp),
        color = surfaceColor,
        border = BorderStroke(if (hasAmount) 1.dp else 0.75.dp, borderColor),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CategoryIcon(
                iconKey = category.iconKey,
                categoryName = category.name,
                accentColor = accent,
                size = 38.dp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = category.name,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (hasAmount) FontWeight.SemiBold else FontWeight.Medium,
                color = if (hasAmount) theme.inkPrimary else theme.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (hasAmount) displayAmount else "—",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (hasAmount) FontWeight.Bold else FontWeight.Normal,
                color = if (hasAmount) theme.inkPrimary else theme.textMuted.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 13.5.sp,
            )
        }
    }
}
