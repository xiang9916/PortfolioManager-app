@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.portfoliomanager.android.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.portfoliomanager.android.domain.CategoryBreakdown
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.ui.theme.ChartPalette
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import io.portfoliomanager.android.ui.theme.parseHexColor
import java.time.YearMonth
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val WEEKDAY_LABELS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val X_AXIS_LABEL_DAYS = intArrayOf(5, 10, 15, 20, 25, 30)

/** 明细页：记录（收支日历 + 搜索流水）与报表（走势折线 + 类别环形图）。 */
@Composable
fun DetailsScreen(
    state: MainUiState,
    onSetDisplayCurrency: (String) -> Unit,
    onShiftMonth: (Long) -> Unit,
    onSelectDate: (String?) -> Unit,
    onSetSearchQuery: (String) -> Unit,
    onSetSubTab: (DetailsSubTab) -> Unit,
    onEditTransaction: (LedgerTransaction) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    var showCurrencyPicker by remember { mutableStateOf(false) }
    var calendarVisible by rememberSaveable { mutableStateOf(true) }
    var searchVisible by rememberSaveable { mutableStateOf(true) }

    Box(modifier = Modifier.fillMaxSize().background(theme.pageBg)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.statusBarsPadding()) {
                LedgerTopBar(
                    left = {
                        Row(
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { showCurrencyPicker = true },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("日常账本", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = theme.primary)
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "切换展示币种", tint = theme.primary, modifier = Modifier.size(20.dp))
                        }
                    },
                    center = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { onShiftMonth(-1L) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Filled.KeyboardArrowLeft, contentDescription = "上个月", tint = theme.textMuted, modifier = Modifier.size(22.dp))
                            }
                            Text(
                                text = monthTitle(state.selectedYearMonth),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = theme.inkPrimary,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                            IconButton(onClick = { onShiftMonth(1L) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Filled.KeyboardArrowRight, contentDescription = "下个月", tint = theme.textMuted, modifier = Modifier.size(22.dp))
                            }
                        }
                    },
                    right = {
                        CircleIconButton(
                            onClick = {
                                if (state.detailsSubTab == DetailsSubTab.RECORDS) {
                                    val next = !(calendarVisible && searchVisible)
                                    calendarVisible = next
                                    searchVisible = next
                                } else {
                                    calendarVisible = !calendarVisible
                                    searchVisible = !searchVisible
                                }
                            },
                            size = 36.dp,
                        ) {
                            Icon(Icons.Filled.DateRange, contentDescription = "日历与搜索栏开关", tint = theme.primary, modifier = Modifier.size(19.dp))
                        }
                    },
                )
            }
            when (state.detailsSubTab) {
                DetailsSubTab.RECORDS -> RecordsView(
                    state = state,
                    calendarVisible = calendarVisible,
                    searchVisible = searchVisible,
                    onSelectDate = onSelectDate,
                    onSetSearchQuery = onSetSearchQuery,
                    onEditTransaction = onEditTransaction,
                )
                DetailsSubTab.CHARTS -> ChartsView(state = state)
            }
        }

        // 底部悬浮分段胶囊 [ 记录 | 报表 ]：定位于悬浮毛玻璃底栏正上方，避免重叠
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 82.dp),
            shape = RoundedCornerShape(50),
            color = theme.glassBarBg,
            border = BorderStroke(1.dp, theme.glassBarBorder),
            shadowElevation = 6.dp,
        ) {
            Row(modifier = Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FloatingSegment("记录", state.detailsSubTab == DetailsSubTab.RECORDS) { onSetSubTab(DetailsSubTab.RECORDS) }
                FloatingSegment("报表", state.detailsSubTab == DetailsSubTab.CHARTS) { onSetSubTab(DetailsSubTab.CHARTS) }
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

@Composable
internal fun FloatingSegment(label: String, selected: Boolean, onClick: () -> Unit) {
    val theme = LocalLedgerTheme.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) theme.accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) theme.accentInk else theme.textMuted,
        )
    }
}

@Composable
private fun RecordsView(
    state: MainUiState,
    calendarVisible: Boolean,
    searchVisible: Boolean,
    onSelectDate: (String?) -> Unit,
    onSetSearchQuery: (String) -> Unit,
    onEditTransaction: (LedgerTransaction) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val month = remember(state.selectedYearMonth) { runCatching { YearMonth.parse(state.selectedYearMonth) }.getOrDefault(YearMonth.now()) }
    val query = state.searchQuery.trim()
    val monthTransactions = remember(state.activeTransactions, state.categoriesById, state.selectedYearMonth, query) {
        val prefix = "${state.selectedYearMonth}-"
        val lowered = query.lowercase(Locale.ROOT)
        state.activeTransactions
            .filter { it.date.startsWith(prefix) }
            .filter { tx ->
                if (query.isEmpty()) return@filter true
                val category = tx.categoryId?.let { state.categoriesById[it] }
                listOfNotNull(category?.name, tx.subcategory, tx.note, tx.uuid)
                    .any { it.lowercase(Locale.ROOT).contains(lowered) }
            }
            .sortedWith(compareByDescending<LedgerTransaction> { it.date }.thenByDescending { it.timestampMillis })
    }
    val grouped = remember(monthTransactions) { monthTransactions.groupBy { it.date }.toSortedMap(compareByDescending { it }) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 152.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.missingFxCurrencies.isNotEmpty()) {
            item(key = "details-fx") {
                InfoBanner(
                    text = "缺少汇率：${state.missingFxCurrencies.sorted().joinToString("、")}，按 1:1 估算",
                    color = theme.expense,
                )
            }
        }
        if (calendarVisible) {
            item(key = "calendar") {
                CalendarCard(
                    state = state,
                    month = month,
                    onSelectDate = onSelectDate,
                )
            }
        }
        if (searchVisible) {
            item(key = "search") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = theme.surface,
                    shadowElevation = 0.dp,
                    border = if (theme.isDark) {
                        BorderStroke(1.dp, theme.hairline.copy(alpha = 0.78f))
                    } else {
                        BorderStroke(1.dp, theme.hairline)
                    },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = null, tint = theme.textMuted, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(8.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (state.searchQuery.isEmpty()) {
                                Text("输入类别、子类别、备注搜索", style = MaterialTheme.typography.bodyMedium, color = theme.textMuted)
                            }
                            BasicTextField(
                                value = state.searchQuery,
                                onValueChange = onSetSearchQuery,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = theme.inkPrimary, fontFeatureSettings = "tnum"),
                                cursorBrush = Brush.verticalGradient(listOf(theme.primary, theme.primary)),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (state.searchQuery.isNotEmpty()) {
                            Text(
                                text = "清空",
                                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onSetSearchQuery("") }.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
        if (grouped.isEmpty()) {
            item(key = "records-empty") {
                SectionCard {
                    EmptyHint(if (query.isEmpty()) "本月还没有流水，回主页点击分类卡片记一笔。" else "没有匹配「$query」的流水。")
                }
            }
        } else {
            grouped.forEach { (date, dayTransactions) ->
                item(key = "day-header-$date", contentType = "records-day-header") {
                    DayHeader(date = date, state = state)
                }
                itemsIndexed(
                    items = dayTransactions,
                    key = { index, tx -> "tx-${tx.id}-${tx.uuid.ifEmpty { index.toString() }}" },
                    contentType = { _, _ -> "records-transaction" },
                ) { _, tx ->
                    TransactionDetailCard(
                        tx = tx,
                        state = state,
                        onClick = { onEditTransaction(tx) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CalendarCard(
    state: MainUiState,
    month: YearMonth,
    onSelectDate: (String?) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val cells = remember(month) {
        val leading = month.atDay(1).dayOfWeek.value - 1
        val daysInMonth = month.lengthOfMonth()
        val list = mutableListOf<String?>()
        repeat(leading) { list += null }
        for (day in 1..daysInMonth) list += month.atDay(day).toString()
        while (list.size % 7 != 0) list += null
        list
    }
    val weeks = remember(cells) { cells.chunked(7) }
    val stats = state.monthlyStats
    SectionCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            WEEKDAY_LABELS.forEach { label ->
                Text(
                    text = label,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = theme.textMuted,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        weeks.forEach { week ->
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                week.forEach { date ->
                    if (date == null) {
                        Spacer(Modifier.weight(1f).fillMaxHeight().heightIn(min = 60.dp))
                    } else {
                        val dayNumber = date.takeLast(2).trimStart('0')
                        val selected = date == state.selectedCalendarDate
                        val daySummary = state.calendarDayMap[date]
                        val today = date == state.todayDate
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = 60.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) theme.accent else theme.trackGray.copy(alpha = 0.55f))
                                .clickable { onSelectDate(if (selected) null else date) },
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(horizontal = 1.dp, vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = dayNumber,
                                    fontSize = 12.sp,
                                    lineHeight = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (selected || today) FontWeight.Bold else FontWeight.Medium,
                                    color = when {
                                        selected -> theme.accentInk
                                        today -> theme.primary
                                        else -> theme.inkPrimary.copy(alpha = 0.78f)
                                    },
                                )
                                val income = daySummary?.incomeCny ?: 0.0
                                val expense = daySummary?.expenseCny ?: 0.0
                                if (income > 0.0) {
                                    Text(
                                        text = "收${formatCompactMoney(income, "CNY")}",
                                        fontSize = 9.sp,
                                        lineHeight = 11.sp,
                                        color = theme.income,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 1.dp),
                                    )
                                }
                                if (expense > 0.0) {
                                    Text(
                                        text = "支${formatCompactMoney(expense, "CNY")}",
                                        fontSize = 9.sp,
                                        lineHeight = 11.sp,
                                        color = theme.expense,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 1.dp),
                                    )
                                }
                            }
                            if (selected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(theme.primary),
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(theme.hairline))
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            CalendarFooterItem("本月收入", state.displayMoney(stats.incomeCny), theme.income, Modifier.weight(1f))
            CalendarFooterItem("本月支出", state.displayMoney(stats.expenseCny), theme.expense, Modifier.weight(1f))
            CalendarFooterItem("本月结余", state.displayMoney(stats.balanceCny), theme.inkPrimary, Modifier.weight(1f))
        }
    }
}

@Composable
private fun CalendarFooterItem(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    val theme = LocalLedgerTheme.current
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = theme.textMuted)
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
    }
}

@Composable
private fun DayHeader(date: String, state: MainUiState) {
    val theme = LocalLedgerTheme.current
    val day = state.calendarDayMap[date]
    val income = day?.incomeCny ?: 0.0
    val expense = day?.expenseCny ?: 0.0
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "${formatMonthDay(date)} ${weekdayLabel(date)}",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = theme.inkPrimary,
            modifier = Modifier.weight(1f),
        )
        if (income > 0.0) {
            Text("收 ${state.displayMoney(income)}", style = MaterialTheme.typography.labelSmall, color = theme.income, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
        }
        if (expense > 0.0) {
            Text("支 ${state.displayMoney(expense)}", style = MaterialTheme.typography.labelSmall, color = theme.expense, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TransactionDetailCard(
    tx: LedgerTransaction,
    state: MainUiState,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = theme.surface,
        contentColor = theme.inkPrimary,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = if (theme.isDark) {
            BorderStroke(1.dp, theme.hairline.copy(alpha = 0.78f))
        } else {
            BorderStroke(1.dp, theme.hairline)
        },
    ) {
        Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            TransactionDetailRow(tx = tx, state = state, onClick = onClick)
        }
    }
}

@Composable
private fun TransactionDetailRow(tx: LedgerTransaction, state: MainUiState, onClick: () -> Unit) {
    val theme = LocalLedgerTheme.current
    val category = tx.categoryId?.let { state.categoriesById[it] }
    val isTransfer = tx.txType == TxType.TRANSFER
    val accent = parseHexColor(category?.colorHex, theme.primary)
    val title = when {
        isTransfer && tx.toAccountId == null -> when {
            tx.tags.any { it == "余额调整" } -> "余额调整"
            tx.amount < 0.0 -> "单边转入"
            else -> "单边转出"
        }
        isTransfer -> "转账"
        category != null -> category.name
        else -> "未分类"
    }
    val amountColor = when (tx.txType) {
        TxType.EXPENSE -> theme.expense
        TxType.INCOME -> theme.income
        TxType.TRANSFER -> theme.primary
    }
    val amountText = when (tx.txType) {
        TxType.EXPENSE -> formatSignedMoney(-tx.amount, tx.currency)
        TxType.INCOME -> formatSignedMoney(tx.amount, tx.currency)
        TxType.TRANSFER -> if (tx.toAccountId == null) {
            formatSignedMoney(-tx.amount, tx.currency)
        } else {
            formatTrimMoney(tx.amount, tx.currency)
        }
    }
    val accountName = state.accountsById[tx.accountId]?.name ?: "未知账户"
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isTransfer) {
            Box(
                modifier = Modifier.size(38.dp).clip(CircleShape).background(theme.barBg),
                contentAlignment = Alignment.Center,
            ) { SwapArrowsGlyph(tint = theme.primary, size = 19.dp) }
        } else {
            CategoryIcon(
                iconKey = category?.iconKey ?: "more",
                categoryName = title,
                accentColor = accent,
                size = 38.dp,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.inkPrimary,
                    maxLines = 1,
                )
                if (!tx.subcategory.isNullOrBlank()) {
                    Spacer(Modifier.width(5.dp))
                    Pill(text = tx.subcategory ?: "", color = theme.primary, background = theme.barBg)
                }
            }
            val subtitle = buildString {
                append(accountName)
                if (tx.note.isNotBlank()) append(" · ${tx.note}")
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = theme.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = amountText,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = amountColor,
                maxLines = 1,
            )
            val timeText = formatTimeOfDay(tx.timestampMillis)
            Text(
                text = if (timeText.isBlank()) tx.currency.uppercase(Locale.ROOT) else timeText,
                style = MaterialTheme.typography.labelSmall,
                color = theme.textMuted,
            )
        }
    }
}

@Composable
private fun ChartsView(state: MainUiState) {
    val theme = LocalLedgerTheme.current
    var trendExpense by rememberSaveable { mutableStateOf(true) }
    var categoryExpense by rememberSaveable { mutableStateOf(true) }
    var showPercent by rememberSaveable { mutableStateOf(true) }
    val stats = state.monthlyStats
    val displayCurrency = state.displayCurrency
    val normalizedFxRates = state.normalizedFxRates
    val dailyValues = remember(stats, displayCurrency, trendExpense, normalizedFxRates) {
        val month = runCatching { YearMonth.parse(state.selectedYearMonth) }.getOrDefault(YearMonth.now())
        (1..month.lengthOfMonth()).map { day ->
            val date = month.atDay(day).toString()
            val summary = stats.daily[date]
            val cny = if (trendExpense) summary?.expenseCny ?: 0.0 else summary?.incomeCny ?: 0.0
            state.convertFromCny(cny)
        }
    }
    val breakdown: List<CategoryBreakdown> = remember(stats, categoryExpense) {
        (if (categoryExpense) stats.expenseByCategory else stats.incomeByCategory).filter { it.amountCny > 0.0 }
    }
    val convertedBreakdownAmounts = remember(breakdown, displayCurrency, normalizedFxRates) {
        breakdown.map { state.convertFromCny(it.amountCny) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 152.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "trend-card") {
            SectionCard(
                title = "走势",
                trailing = {
                    Surface(shape = RoundedCornerShape(50), color = theme.barBg) {
                        Text(
                            "所有",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = theme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                },
            ) {
                TrendChart(
                    values = dailyValues,
                    displayCurrency = displayCurrency,
                    accent = theme.primary,
                    labelColor = theme.textMuted,
                    axisColor = theme.hairline,
                    pointFill = theme.surface,
                )
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    TogglePill(
                        "支出",
                        trendExpense,
                        if (trendExpense) theme.expense else theme.trackGray,
                        if (trendExpense) MaterialTheme.colorScheme.onError else theme.textMuted,
                    ) { trendExpense = true }
                    Spacer(Modifier.width(10.dp))
                    TogglePill(
                        "收入",
                        !trendExpense,
                        if (!trendExpense) theme.income else theme.trackGray,
                        if (!trendExpense) MaterialTheme.colorScheme.onTertiary else theme.textMuted,
                    ) { trendExpense = false }
                }
            }
        }
        item(key = "category-card") {
            SectionCard(
                title = "类别",
                trailing = {
                    Surface(shape = RoundedCornerShape(50), color = theme.trackGray) {
                        Row(modifier = Modifier.padding(2.dp)) {
                            UnitToggle("%", showPercent) { showPercent = true }
                            UnitToggle("¥", !showPercent) { showPercent = false }
                        }
                    }
                },
            ) {
                if (breakdown.isEmpty()) {
                    EmptyHint(if (categoryExpense) "本月暂无支出数据" else "本月暂无收入数据")
                } else {
                    DonutChart(
                        breakdown = breakdown,
                        convertedAmounts = convertedBreakdownAmounts,
                        displayCurrency = displayCurrency,
                        showPercent = showPercent,
                        labelColor = theme.inkPrimary,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    TogglePill(
                        "支出",
                        categoryExpense,
                        if (categoryExpense) theme.expense else theme.trackGray,
                        if (categoryExpense) MaterialTheme.colorScheme.onError else theme.textMuted,
                    ) { categoryExpense = true }
                    Spacer(Modifier.width(10.dp))
                    TogglePill(
                        "收入",
                        !categoryExpense,
                        if (!categoryExpense) theme.income else theme.trackGray,
                        if (!categoryExpense) MaterialTheme.colorScheme.onTertiary else theme.textMuted,
                    ) { categoryExpense = false }
                }
            }
        }
        if (breakdown.isNotEmpty()) {
            itemsIndexed(
                items = breakdown,
                key = { _, item -> "category-legend-${item.categoryId ?: "none"}-${item.name}" },
                contentType = { _, _ -> "category-legend" },
            ) { index, item ->
                CategoryLegendCard(
                    index = index,
                    item = item,
                    convertedAmount = convertedBreakdownAmounts[index],
                    displayCurrency = displayCurrency,
                )
            }
        }
    }
}

@Composable
private fun CategoryLegendCard(
    index: Int,
    item: CategoryBreakdown,
    convertedAmount: Double,
    displayCurrency: String,
) {
    val theme = LocalLedgerTheme.current
    val color = ChartPalette[index % ChartPalette.size]
    SectionCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(7.dp))
                Text(item.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = theme.inkPrimary, modifier = Modifier.weight(1f))
                Text(
                    text = formatTrimMoney(convertedAmount, displayCurrency),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = theme.inkPrimary,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatPercent(item.share * 100.0, 1, signed = false),
                    style = MaterialTheme.typography.labelSmall,
                    color = theme.textMuted,
                )
            }
            Spacer(Modifier.height(5.dp))
            ProgressTrack(progress = item.share.toFloat(), color = color, trackColor = theme.trackGray, height = 6.dp)
        }
    }
}

@Composable
private fun UnitToggle(label: String, selected: Boolean, onClick: () -> Unit) {
    val theme = LocalLedgerTheme.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) theme.primary else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else theme.textMuted,
        )
    }
}

@Composable
private fun TogglePill(label: String, selected: Boolean, bg: Color, fg: Color, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = bg,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = fg,
        )
    }
}

/** 折线图几何与绘图对象：只在 remember 内构建，Canvas 帧回调只读并绘制。 */
private class TrendChartGeometry(
    val left: Float,
    val right: Float,
    val tickLabelOffset: Float,
    val tickBaselineOffset: Float,
    val xBaseline: Float,
    val gridY: FloatArray,
    val gridStrokeWidth: Float,
    val axisColor: Color,
    val tickLabels: List<String>,
    val labelPaint: Paint,
    val hasLine: Boolean,
    val areaPath: Path,
    val areaBrush: Brush,
    val averageY: Float,
    val averageColor: Color,
    val averageStrokeWidth: Float,
    val dashEffect: PathEffect,
    val linePath: Path,
    val accent: Color,
    val lineStroke: Stroke,
    val pointsX: FloatArray,
    val pointsY: FloatArray,
    val pointFill: Color,
    val pointFillRadius: Float,
    val pointStrokeRadius: Float,
    val xLabels: List<String>,
    val xLabelPositions: FloatArray,
)

private fun buildTrendChartGeometry(
    values: List<Double>,
    yAxisTicks: List<Double>,
    tickLabels: List<String>,
    avgValue: Double,
    accent: Color,
    labelColor: Color,
    axisColor: Color,
    pointFill: Color,
    widthPx: Float,
    heightPx: Float,
    density: Density,
): TrendChartGeometry {
    val left = with(density) { 48.dp.toPx() }
    val right = widthPx - with(density) { 10.dp.toPx() }
    val top = with(density) { 12.dp.toPx() }
    val bottom = with(density) { 24.dp.toPx() }
    val chartW = (widthPx - left - with(density) { 10.dp.toPx() }).coerceAtLeast(1f)
    val chartH = (heightPx - top - bottom).coerceAtLeast(1f)
    val labelPaint = Paint().apply {
        color = labelColor.toArgb()
        textSize = with(density) { 10.dp.toPx() }
        isAntiAlias = true
    }
    val tickIntervals = yAxisTicks.lastIndex.coerceAtLeast(1)
    val gridY = FloatArray(yAxisTicks.size) { index ->
        top + chartH * (1f - index.toFloat() / tickIntervals)
    }
    val hasLine = values.size >= 2
    val pointsX = FloatArray(if (hasLine) values.size else 0)
    val pointsY = FloatArray(if (hasLine) values.size else 0)
    val areaPath = Path()
    val linePath = Path()
    val maxValue = yAxisTicks.last().coerceAtLeast(1.0)
    if (hasLine) {
        val count = values.size
        val denominator = (count - 1).toFloat()
        var i = 0
        while (i < count) {
            val x = left + chartW * i.toFloat() / denominator
            val y = top + chartH * (1f - (values[i] / maxValue).toFloat())
            pointsX[i] = x
            pointsY[i] = y
            i++
        }
        areaPath.moveTo(pointsX[0], top + chartH)
        i = 0
        while (i < count) {
            areaPath.lineTo(pointsX[i], pointsY[i])
            i++
        }
        areaPath.lineTo(pointsX[count - 1], top + chartH)
        areaPath.close()
        linePath.moveTo(pointsX[0], pointsY[0])
        i = 1
        while (i < count) {
            linePath.lineTo(pointsX[i], pointsY[i])
            i++
        }
    }
    val areaBrush = Brush.verticalGradient(
        colors = listOf(accent.copy(alpha = 0.28f), accent.copy(alpha = 0.02f)),
        startY = top,
        endY = top + chartH,
    )
    val averageY = top + chartH * (1f - (avgValue / maxValue).toFloat())
    val xLabelPositions = FloatArray(X_AXIS_LABEL_DAYS.size)
    val xLabels = ArrayList<String>(X_AXIS_LABEL_DAYS.size)
    if (hasLine) {
        val denominator = (values.size - 1).toFloat()
        for (day in X_AXIS_LABEL_DAYS) {
            if (day <= values.size) {
                xLabels += String.format(Locale.US, "%02d", day)
                xLabelPositions[xLabels.lastIndex] =
                    left + chartW * (day - 1).toFloat() / denominator
            }
        }
    }
    return TrendChartGeometry(
        left = left,
        right = right,
        tickLabelOffset = with(density) { 6.dp.toPx() },
        tickBaselineOffset = labelPaint.textSize * 0.35f,
        xBaseline = heightPx - with(density) { 5.dp.toPx() },
        gridY = gridY,
        gridStrokeWidth = with(density) { 1.dp.toPx() },
        axisColor = axisColor,
        tickLabels = tickLabels,
        labelPaint = labelPaint,
        hasLine = hasLine,
        areaPath = areaPath,
        areaBrush = areaBrush,
        averageY = averageY,
        averageColor = accent.copy(alpha = 0.45f),
        averageStrokeWidth = with(density) { 1.2.dp.toPx() },
        dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 7f), 0f),
        linePath = linePath,
        accent = accent,
        lineStroke = Stroke(
            width = with(density) { 2.6.dp.toPx() },
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        ),
        pointsX = pointsX,
        pointsY = pointsY,
        pointFill = pointFill,
        pointFillRadius = with(density) { 3.4.dp.toPx() },
        pointStrokeRadius = with(density) { 2.3.dp.toPx() },
        xLabels = xLabels,
        xLabelPositions = xLabelPositions,
    )
}

/** 自定义 Canvas 主题色折线图：圆点节点 + 水平虚线日均参考线 + Y 轴刻度 + X 轴日期。 */
@Composable
private fun TrendChart(
    values: List<Double>,
    displayCurrency: String,
    accent: Color,
    labelColor: Color,
    axisColor: Color,
    pointFill: Color,
) {
    val density = LocalDensity.current
    val yAxisTicks = remember(values) { trendAxisTicks(values) }
    val avgValue = remember(values) { if (values.isNotEmpty()) values.sum() / values.size else 0.0 }
    val tickLabels = remember(yAxisTicks, displayCurrency) {
        yAxisTicks.map { formatCompactMoney(it, displayCurrency) }
    }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(190.dp)) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val geometry = remember(
            values, yAxisTicks, tickLabels, avgValue, accent, labelColor, axisColor, pointFill,
            widthPx, heightPx, density,
        ) {
            buildTrendChartGeometry(
                values = values,
                yAxisTicks = yAxisTicks,
                tickLabels = tickLabels,
                avgValue = avgValue,
                accent = accent,
                labelColor = labelColor,
                axisColor = axisColor,
                pointFill = pointFill,
                widthPx = widthPx,
                heightPx = heightPx,
                density = density,
            )
        }
        Canvas(modifier = Modifier.fillMaxSize()) {
            val g = geometry
            val native = drawContext.canvas.nativeCanvas
            var index = 0
            while (index < g.gridY.size) {
                val y = g.gridY[index]
                drawLine(g.axisColor, Offset(g.left, y), Offset(g.right, y), strokeWidth = g.gridStrokeWidth)
                g.labelPaint.textAlign = Paint.Align.RIGHT
                native.drawText(
                    g.tickLabels[index],
                    g.left - g.tickLabelOffset,
                    y + g.tickBaselineOffset,
                    g.labelPaint,
                )
                index++
            }
            if (!g.hasLine) return@Canvas
            drawPath(g.areaPath, brush = g.areaBrush)
            drawLine(
                color = g.averageColor,
                start = Offset(g.left, g.averageY),
                end = Offset(g.right, g.averageY),
                strokeWidth = g.averageStrokeWidth,
                pathEffect = g.dashEffect,
            )
            drawPath(g.linePath, color = g.accent, style = g.lineStroke)
            index = 0
            while (index < g.pointsX.size) {
                val center = Offset(g.pointsX[index], g.pointsY[index])
                drawCircle(color = g.pointFill, radius = g.pointFillRadius, center = center)
                drawCircle(color = g.accent, radius = g.pointStrokeRadius, center = center)
                index++
            }
            g.labelPaint.textAlign = Paint.Align.CENTER
            index = 0
            while (index < g.xLabels.size) {
                native.drawText(g.xLabels[index], g.xLabelPositions[index], g.xBaseline, g.labelPaint)
                index++
            }
        }
    }
}

private class DonutArc(val startAngle: Float, val sweepAngle: Float, val color: Color)
private class DonutLeader(val path: Path, val color: Color)
private data class DonutLabel(
    val text: String,
    val x: Float,
    val baselineY: Float,
    val side: Int,
    val colorArgb: Int,
)

private data class DonutSpec(
    val side: Int,
    val desiredY: Float,
    val x: Float,
    val text: String,
    val color: Color,
)

/** 环形图几何、Paint、Typeface 与标签布局：remember 一次，Canvas 帧内只复用。 */
private class DonutChartGeometry(
    val labelPaint: Paint,
    val arcTopLeft: Offset,
    val arcSize: Size,
    val ringStroke: Stroke,
    val leaderStroke: Stroke,
    val arcs: List<DonutArc>,
    val leaders: List<DonutLeader>,
    val labels: List<DonutLabel>,
)

private fun buildDonutChartGeometry(
    breakdown: List<CategoryBreakdown>,
    convertedAmounts: List<Double>,
    displayCurrency: String,
    showPercent: Boolean,
    labelColor: Color,
    widthPx: Float,
    heightPx: Float,
    density: Density,
): DonutChartGeometry {
    val cx = widthPx / 2f
    val cy = heightPx / 2f
    val outer = minOf(widthPx * 0.17f, heightPx * 0.32f)
    val ring = outer * 0.38f
    val mid = outer - ring / 2f
    val gap = if (breakdown.size > 1) 3.2f else 0f
    val total = breakdown.sumOf { it.amountCny }.takeIf { it > 0.0 } ?: 1.0
    val labelPaint = Paint().apply {
        color = labelColor.toArgb()
        textSize = with(density) { 11.dp.toPx() }
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        isAntiAlias = true
    }
    val arcs = ArrayList<DonutArc>(breakdown.size)
    val leaders = ArrayList<DonutLeader>(breakdown.size)
    val specs = ArrayList<DonutSpec>(breakdown.size)
    var startAngle = -90f
    breakdown.forEachIndexed { index, item ->
        val color = ChartPalette[index % ChartPalette.size]
        val fullSweep = (item.amountCny / total * 360.0).toFloat()
        val sweep = (fullSweep - gap).coerceAtLeast(0.6f)
        arcs += DonutArc(startAngle + gap / 2f, sweep, color)
        if (index < 7 && (item.share >= 0.035 || breakdown.size <= 5)) {
            val midAngleDeg = startAngle + fullSweep / 2f
            val rad = Math.toRadians(midAngleDeg.toDouble())
            val dirX = cos(rad).toFloat()
            val dirY = sin(rad).toFloat()
            val side = if (dirX >= 0f) 1 else -1
            val outerPad = outer + with(density) { 2.dp.toPx() }
            val p0 = Offset(cx + dirX * outerPad, cy + dirY * outerPad)
            val elbowRadius = outer + with(density) { 22.dp.toPx() }
            val p1 = Offset(
                cx + dirX * elbowRadius + side * with(density) { 6.dp.toPx() },
                cy + dirY * elbowRadius,
            )
            val labelX = cx + side * (outer + with(density) { 45.dp.toPx() })
            val label = if (showPercent) {
                "${(item.share * 100.0).roundToInt()}% ${item.name}"
            } else {
                "${formatTrimMoney(convertedAmounts[index], displayCurrency)} ${item.name}"
            }
            specs += DonutSpec(side, p1.y, labelX, label, color)
            leaders += DonutLeader(
                Path().apply {
                    moveTo(p0.x, p0.y)
                    lineTo(p1.x, p1.y)
                    lineTo(labelX, p1.y)
                },
                color,
            )
        }
        startAngle += fullSweep
    }
    val minGap = labelPaint.textSize * 1.45f
    val maxY = heightPx - labelPaint.textSize * 0.6f
    val labels = ArrayList<DonutLabel>(specs.size)
    for (side in intArrayOf(-1, 1)) {
        val sideSpecs = specs.filter { it.side == side }.sortedBy { it.desiredY }
        var lastY = -Float.MAX_VALUE
        for (spec in sideSpecs) {
            val y = maxOf(spec.desiredY, lastY + minGap)
            lastY = y
            val clampedY = minOf(y, maxY)
            labels += DonutLabel(
                text = spec.text,
                x = spec.x,
                baselineY = clampedY + labelPaint.textSize * 0.35f,
                side = side,
                colorArgb = spec.color.toArgb(),
            )
        }
    }
    return DonutChartGeometry(
        labelPaint = labelPaint,
        arcTopLeft = Offset(cx - mid, cy - mid),
        arcSize = Size(mid * 2f, mid * 2f),
        ringStroke = Stroke(width = ring, cap = StrokeCap.Butt),
        leaderStroke = Stroke(
            width = with(density) { 1.4.dp.toPx() },
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        ),
        arcs = arcs,
        leaders = leaders,
        labels = labels,
    )
}

/** 自定义 Canvas 彩色环形图：卡片底色缝隙 + 径向折线引线外部标注（百分比或金额 + 类别名）。 */
@Composable
private fun DonutChart(
    breakdown: List<CategoryBreakdown>,
    convertedAmounts: List<Double>,
    displayCurrency: String,
    showPercent: Boolean,
    labelColor: Color,
) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(230.dp)) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val geometry = remember(
            breakdown, convertedAmounts, displayCurrency, showPercent, labelColor,
            widthPx, heightPx, density,
        ) {
            buildDonutChartGeometry(
                breakdown = breakdown,
                convertedAmounts = convertedAmounts,
                displayCurrency = displayCurrency,
                showPercent = showPercent,
                labelColor = labelColor,
                widthPx = widthPx,
                heightPx = heightPx,
                density = density,
            )
        }
        Canvas(modifier = Modifier.fillMaxSize()) {
            val g = geometry
            val native = drawContext.canvas.nativeCanvas
            var index = 0
            while (index < g.arcs.size) {
                val arc = g.arcs[index]
                drawArc(
                    color = arc.color,
                    startAngle = arc.startAngle,
                    sweepAngle = arc.sweepAngle,
                    useCenter = false,
                    topLeft = g.arcTopLeft,
                    size = g.arcSize,
                    style = g.ringStroke,
                )
                index++
            }
            index = 0
            while (index < g.leaders.size) {
                val leader = g.leaders[index]
                drawPath(leader.path, color = leader.color, style = g.leaderStroke)
                index++
            }
            index = 0
            while (index < g.labels.size) {
                val label = g.labels[index]
                g.labelPaint.textAlign = if (label.side > 0) Paint.Align.LEFT else Paint.Align.RIGHT
                g.labelPaint.color = label.colorArgb
                native.drawText(label.text, label.x, label.baselineY, g.labelPaint)
                index++
            }
        }
    }
}
