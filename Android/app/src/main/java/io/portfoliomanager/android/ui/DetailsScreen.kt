@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.portfoliomanager.android.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.input.pointer.pointerInput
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
import io.portfoliomanager.android.domain.ValuationEngine
import io.portfoliomanager.android.ui.theme.ChartPalette
import io.portfoliomanager.android.ui.theme.LedgerDimens
import io.portfoliomanager.android.ui.theme.LocalLedgerSpacing
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import io.portfoliomanager.android.ui.theme.parseHexColor
import java.time.YearMonth
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private val WEEKDAY_LABELS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val X_AXIS_LABEL_DAYS = intArrayOf(5, 10, 15, 20, 25, 30)

/** 明细页：记录（收支日历 + 搜索流水）与报表（走势折线 + 类别环形图）。 */
@Composable
fun DetailsScreen(
    state: MainUiState,
    recordsListState: LazyListState = rememberLazyListState(),
    chartsListState: LazyListState = rememberLazyListState(),
    onShiftMonth: (Long) -> Unit,
    onSelectDate: (String?) -> Unit,
    onSetSearchQuery: (String) -> Unit,
    onSetSubTab: (DetailsSubTab) -> Unit,
    onEditTransaction: (LedgerTransaction) -> Unit,
    onSelectBook: (Long) -> Unit,
    onCreateBook: (String, String, Long?) -> Unit,
    onRenameBook: (Long, String) -> Unit,
    onReorderBooks: (List<Long>) -> Unit,
    onDeleteBook: (Long) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val spacing = LocalLedgerSpacing.current
    var showBookManager by remember { mutableStateOf(false) }
    var calendarVisible by rememberSaveable { mutableStateOf(true) }
    var searchVisible by rememberSaveable { mutableStateOf(true) }

    Box(modifier = Modifier.fillMaxSize().background(theme.pageBg)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.statusBarsPadding()) {
                LedgerTopBar(
                    left = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "明细",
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
                            IconButton(onClick = { onShiftMonth(-1L) }, modifier = Modifier.size(spacing.minTouchTarget)) {
                                Icon(Icons.Filled.KeyboardArrowLeft, contentDescription = "上个月", tint = theme.textSecondary, modifier = Modifier.size(20.dp))
                            }
                            Text(
                                text = monthTitle(state.selectedYearMonth),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = theme.inkPrimary,
                                modifier = Modifier.padding(horizontal = 2.dp),
                            )
                            IconButton(onClick = { onShiftMonth(1L) }, modifier = Modifier.size(spacing.minTouchTarget)) {
                                Icon(Icons.Filled.KeyboardArrowRight, contentDescription = "下个月", tint = theme.textSecondary, modifier = Modifier.size(20.dp))
                            }
                        }
                    },
                    right = {
                        if (state.detailsSubTab == DetailsSubTab.RECORDS) {
                            CircleIconButton(
                                onClick = {
                                    val next = !(calendarVisible && searchVisible)
                                    calendarVisible = next
                                    searchVisible = next
                                },
                                size = spacing.minTouchTarget,
                                containerColor = if (calendarVisible) theme.barBg else theme.subtleTagBg,
                            ) {
                                Icon(
                                    Icons.Filled.DateRange,
                                    contentDescription = "日历与搜索栏开关",
                                    tint = if (calendarVisible) theme.primary else theme.textMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    },
                )
                // 顶部分段控制器 [ 记录 | 报表 ]：彻底释放底部视口，不再与悬浮底栏叠罗汉
                LedgerSegmentedControl(
                    options = listOf(DetailsSubTab.RECORDS, DetailsSubTab.CHARTS),
                    selected = state.detailsSubTab,
                    labelOf = { tab -> if (tab == DetailsSubTab.RECORDS) "收支记录" else "趋势报表" },
                    onSelect = onSetSubTab,
                    modifier = Modifier.padding(horizontal = spacing.screenHorizontal, vertical = 4.dp),
                )
            }
            when (state.detailsSubTab) {
                DetailsSubTab.RECORDS -> RecordsView(
                    state = state,
                    listState = recordsListState,
                    calendarVisible = calendarVisible,
                    searchVisible = searchVisible,
                    onSelectDate = onSelectDate,
                    onSetSearchQuery = onSetSearchQuery,
                    onEditTransaction = onEditTransaction,
                )
                DetailsSubTab.CHARTS -> ChartsView(
                    state = state,
                    listState = chartsListState,
                    onEditTransaction = onEditTransaction,
                )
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
    listState: LazyListState,
    calendarVisible: Boolean,
    searchVisible: Boolean,
    onSelectDate: (String?) -> Unit,
    onSetSearchQuery: (String) -> Unit,
    onEditTransaction: (LedgerTransaction) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val spacing = LocalLedgerSpacing.current
    val month = remember(state.selectedYearMonth) { runCatching { YearMonth.parse(state.selectedYearMonth) }.getOrDefault(YearMonth.now()) }
    val query = state.searchQuery.trim()
    val selectedDate = state.selectedCalendarDate
    val monthTransactions = remember(state.activeBookTransactions, state.allCategoriesById, state.selectedYearMonth, selectedDate, query) {
        val prefix = "${state.selectedYearMonth}-"
        val lowered = query.lowercase(Locale.ROOT)
        state.activeBookTransactions
            .filter { it.date.startsWith(prefix) }
            .filter { tx -> selectedDate == null || tx.date == selectedDate }
            .filter { tx ->
                if (query.isEmpty()) return@filter true
                val category = tx.categoryId?.let { state.allCategoriesById[it] }
                listOfNotNull(category?.name, tx.subcategory, tx.note, tx.uuid)
                    .any { it.lowercase(Locale.ROOT).contains(lowered) }
            }
            .sortedWith(compareByDescending<LedgerTransaction> { it.date }.thenByDescending { it.timestampMillis })
    }
    val grouped = remember(monthTransactions) { monthTransactions.groupBy { it.date }.toSortedMap(compareByDescending { it }) }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(start = spacing.screenHorizontal, end = spacing.screenHorizontal, top = 6.dp, bottom = LedgerDimens.ScrollBottomClearance),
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
        if (selectedDate != null) {
            item(key = "selected-date-filter-banner") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = theme.barBg,
                    border = BorderStroke(1.dp, theme.primary.copy(alpha = 0.28f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "仅看当日 · ${formatMonthDay(selectedDate)} ${weekdayLabel(selectedDate)}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = theme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { onSelectDate(null) },
                            shape = RoundedCornerShape(50),
                            color = theme.surface,
                            border = BorderStroke(1.dp, theme.primary.copy(alpha = 0.25f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "清除日期筛选",
                                    tint = theme.primary,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = "清除",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = theme.primary,
                                )
                            }
                        }
                    }
                }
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
                    EmptyHint(
                        when {
                            query.isNotEmpty() -> "没有匹配「$query」的流水。"
                            selectedDate != null -> "${formatMonthDay(selectedDate)} 暂无流水，点击上方「清除」查看整月记录。"
                            else -> "本月还没有流水，回主页点击分类卡片记一笔。"
                        },
                    )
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
                        val hasFlow = (daySummary?.incomeCny ?: 0.0) > 0.0 || (daySummary?.expenseCny ?: 0.0) > 0.0
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = 54.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    when {
                                        selected -> theme.primary.copy(alpha = if (theme.isDark) 0.24f else 0.12f)
                                        hasFlow -> theme.trackGray.copy(alpha = if (theme.isDark) 0.30f else 0.38f)
                                        else -> Color.Transparent
                                    },
                                )
                                .then(
                                    when {
                                        selected -> Modifier.border(1.dp, theme.primary, RoundedCornerShape(10.dp))
                                        today -> Modifier.border(1.dp, theme.primary.copy(alpha = 0.40f), RoundedCornerShape(10.dp))
                                        else -> Modifier
                                    },
                                )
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
                                        selected -> theme.primary
                                        today -> theme.primary
                                        hasFlow -> theme.inkPrimary
                                        else -> theme.textMuted
                                    },
                                )
                                val income = daySummary?.incomeCny ?: 0.0
                                val expense = daySummary?.expenseCny ?: 0.0
                                val bookCurrency = state.activeBook.currency.uppercase(Locale.ROOT)
                                val bookPrefix = currencyPrefix(bookCurrency)
                                if (income > 0.0) {
                                    Text(
                                        text = "+${formatCompactMoney(state.convertFromCnyToBook(income), bookCurrency).removePrefix(bookPrefix)}",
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
                                        text = "-${formatCompactMoney(state.convertFromCnyToBook(expense), bookCurrency).removePrefix(bookPrefix)}",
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
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(theme.hairline))
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            CalendarFooterItem("本月收入", state.bookMoney(stats.incomeCny), theme.income, Modifier.weight(1f))
            CalendarFooterItem("本月支出", state.bookMoney(stats.expenseCny), theme.expense, Modifier.weight(1f))
            CalendarFooterItem("本月结余", state.bookMoney(stats.balanceCny), theme.inkPrimary, Modifier.weight(1f))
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
            Text("收 ${state.bookMoney(income)}", style = MaterialTheme.typography.labelSmall, color = theme.income, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
        }
        if (expense > 0.0) {
            Text("支 ${state.bookMoney(expense)}", style = MaterialTheme.typography.labelSmall, color = theme.expense, fontWeight = FontWeight.SemiBold)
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
    val category = tx.categoryId?.let { state.allCategoriesById[it] }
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
                if (!isTransfer) {
                    val account = state.accountsById[tx.accountId]
                    val crossCurrency = account != null &&
                        !account.currency.equals(tx.currency, ignoreCase = true)
                    if (crossCurrency) {
                        val actualAmount = tx.accountAmount ?: ValuationEngine.convert(
                            tx.amount,
                            tx.currency,
                            account!!.currency,
                            state.fxRates,
                        ).amount
                        val actionLabel = if (tx.txType == TxType.EXPENSE) "实扣" else "实入"
                        append(" · $actionLabel ${formatTrimMoney(actualAmount, account!!.currency)}")
                        if (tx.accountAmount != null) append("（手动）")
                    }
                }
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

private data class CategoryDrilldownTarget(
    val categoryId: Long?,
    val categoryName: String,
    val txType: TxType,
    val color: Color,
)

@Composable
private fun ChartsView(
    state: MainUiState,
    listState: LazyListState,
    onEditTransaction: (LedgerTransaction) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val spacing = LocalLedgerSpacing.current
    var trendExpense by rememberSaveable { mutableStateOf(true) }
    var categoryExpense by rememberSaveable { mutableStateOf(true) }
    var showPercent by rememberSaveable { mutableStateOf(true) }
    var selectedTrendDayIndex by remember(state.selectedYearMonth, trendExpense) { mutableStateOf<Int?>(null) }
    var selectedDonutIndex by remember(state.selectedYearMonth, categoryExpense) { mutableStateOf<Int?>(null) }
    var drilldownTarget by remember { mutableStateOf<CategoryDrilldownTarget?>(null) }

    val stats = state.monthlyStats
    val displayCurrency = state.activeBook.currency.uppercase(Locale.ROOT)
    val normalizedFxRates = state.normalizedFxRates
    val month = remember(state.selectedYearMonth) { runCatching { YearMonth.parse(state.selectedYearMonth) }.getOrDefault(YearMonth.now()) }
    val dailyValues = remember(stats, displayCurrency, trendExpense, normalizedFxRates, month) {
        (1..month.lengthOfMonth()).map { day ->
            val date = month.atDay(day).toString()
            val summary = stats.daily[date]
            val cny = if (trendExpense) summary?.expenseCny ?: 0.0 else summary?.incomeCny ?: 0.0
            state.convertFromCnyToBook(cny)
        }
    }
    val breakdown: List<CategoryBreakdown> = remember(stats, categoryExpense) {
        (if (categoryExpense) stats.expenseByCategory else stats.incomeByCategory).filter { it.amountCny > 0.0 }
    }
    val convertedBreakdownAmounts = remember(breakdown, displayCurrency, normalizedFxRates) {
        breakdown.map { state.convertFromCnyToBook(it.amountCny) }
    }

    LaunchedEffect(breakdown.size) {
        val idx = selectedDonutIndex
        if (idx != null && idx !in breakdown.indices) selectedDonutIndex = null
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(start = spacing.screenHorizontal, end = spacing.screenHorizontal, top = 6.dp, bottom = LedgerDimens.ScrollBottomClearance),
        verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
    ) {
        item(key = "trend-card") {
            val avgValue = remember(dailyValues) { if (dailyValues.isNotEmpty()) dailyValues.sum() / dailyValues.size else 0.0 }
            SectionCard(
                title = "走势",
                trailing = {
                    Text(
                        text = "日均 ${formatTrimMoney(avgValue, displayCurrency)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = theme.textMuted,
                    )
                },
            ) {
                val activeDayIdx = selectedTrendDayIndex?.takeIf { it in dailyValues.indices }
                if (activeDayIdx != null) {
                    val dayVal = dailyValues[activeDayIdx]
                    val dateStr = month.atDay(activeDayIdx + 1).toString()
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = theme.barBg,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${formatMonthDay(dateStr)} ${weekdayLabel(dateStr)}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = theme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${if (trendExpense) "支出" else "收入"} ${formatTrimMoney(dayVal, displayCurrency)}",
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = if (trendExpense) theme.expense else theme.income,
                            )
                        }
                    }
                } else {
                    Text(
                        text = "点击或左右滑动折线查看每日读数",
                        style = MaterialTheme.typography.labelSmall,
                        color = theme.textMuted,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                TrendChart(
                    values = dailyValues,
                    selectedIndex = activeDayIdx,
                    onSelectIndex = { selectedTrendDayIndex = it },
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
                    val activeSliceIdx = selectedDonutIndex?.takeIf { it in breakdown.indices }
                    if (activeSliceIdx != null) {
                        val activeItem = breakdown[activeSliceIdx]
                        val sliceColor = ChartPalette[activeSliceIdx % ChartPalette.size]
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    drilldownTarget = CategoryDrilldownTarget(
                                        categoryId = activeItem.categoryId,
                                        categoryName = activeItem.name,
                                        txType = if (categoryExpense) TxType.EXPENSE else TxType.INCOME,
                                        color = sliceColor,
                                    )
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = theme.barBg,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(sliceColor))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "${activeItem.name} · ${formatTrimMoney(convertedBreakdownAmounts[activeSliceIdx], displayCurrency)} (${formatPercent(activeItem.share * 100.0, 1, signed = false)})",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Bold,
                                    color = theme.inkPrimary,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "看流水 ›",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = theme.primary,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "点击扇区查看读数，点击下方分类查看当月流水",
                            style = MaterialTheme.typography.labelSmall,
                            color = theme.textMuted,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                    val donutCenterTitle = if (activeSliceIdx != null) {
                        breakdown[activeSliceIdx].name
                    } else {
                        if (categoryExpense) "本月支出" else "本月收入"
                    }
                    val donutCenterValue = if (activeSliceIdx != null) {
                        formatTrimMoney(convertedBreakdownAmounts[activeSliceIdx], displayCurrency)
                    } else {
                        formatTrimMoney(convertedBreakdownAmounts.sum(), displayCurrency)
                    }
                    DonutChart(
                        breakdown = breakdown,
                        convertedAmounts = convertedBreakdownAmounts,
                        selectedIndex = activeSliceIdx,
                        onSelectIndex = { idx ->
                            if (idx == selectedDonutIndex && idx != null && idx in breakdown.indices) {
                                val item = breakdown[idx]
                                drilldownTarget = CategoryDrilldownTarget(
                                    categoryId = item.categoryId,
                                    categoryName = item.name,
                                    txType = if (categoryExpense) TxType.EXPENSE else TxType.INCOME,
                                    color = ChartPalette[idx % ChartPalette.size],
                                )
                            } else {
                                selectedDonutIndex = idx
                            }
                        },
                        displayCurrency = displayCurrency,
                        showPercent = showPercent,
                        labelColor = theme.inkPrimary,
                        centerTitle = donutCenterTitle,
                        centerValue = donutCenterValue,
                        mutedLabelColor = theme.textMuted,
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
                val sliceColor = ChartPalette[index % ChartPalette.size]
                CategoryLegendCard(
                    index = index,
                    item = item,
                    convertedAmount = convertedBreakdownAmounts[index],
                    displayCurrency = displayCurrency,
                    highlighted = selectedDonutIndex == index,
                    onClick = {
                        selectedDonutIndex = index
                        drilldownTarget = CategoryDrilldownTarget(
                            categoryId = item.categoryId,
                            categoryName = item.name,
                            txType = if (categoryExpense) TxType.EXPENSE else TxType.INCOME,
                            color = sliceColor,
                        )
                    },
                )
            }
        }
    }

    drilldownTarget?.let { target ->
        CategoryDrilldownSheet(
            state = state,
            target = target,
            onDismiss = { drilldownTarget = null },
            onEditTransaction = { tx -> onEditTransaction(tx) },
        )
    }
}

@Composable
private fun CategoryDrilldownSheet(
    state: MainUiState,
    target: CategoryDrilldownTarget,
    onDismiss: () -> Unit,
    onEditTransaction: (LedgerTransaction) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val prefix = "${state.selectedYearMonth}-"
    val txs = remember(state.activeBookTransactions, prefix, target) {
        state.activeBookTransactions
            .filter { tx ->
                tx.date.startsWith(prefix) &&
                    tx.txType == target.txType &&
                    tx.categoryId == target.categoryId
            }
            .sortedWith(compareByDescending<LedgerTransaction> { it.date }.thenByDescending { it.timestampMillis })
    }
    val totalCny = remember(txs, state.normalizedFxRates) {
        txs.sumOf { tx ->
            val rate = state.normalizedFxRates[tx.currency.uppercase(Locale.ROOT)] ?: 1.0
            tx.amount * rate
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = theme.surface,
        contentColor = theme.inkPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(target.color))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${monthTitle(state.selectedYearMonth)} · ${target.categoryName}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = theme.inkPrimary,
                    )
                    Text(
                        text = "共 ${txs.size} 笔 · 合计 ${state.bookMoney(totalCny)}（点击单条可编辑）",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = theme.textMuted,
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭", tint = theme.textMuted, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = theme.hairline)
            Spacer(Modifier.height(8.dp))
            if (txs.isEmpty()) {
                EmptyHint("该分类当月暂无流水。")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(items = txs, key = { "drill-${it.id}-${it.uuid}" }) { tx ->
                        Column {
                            Text(
                                text = "${formatMonthDay(tx.date)} ${weekdayLabel(tx.date)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.textMuted,
                                modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
                            )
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
    }
}

@Composable
private fun CategoryLegendCard(
    index: Int,
    item: CategoryBreakdown,
    convertedAmount: Double,
    displayCurrency: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val color = ChartPalette[index % ChartPalette.size]
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (highlighted) theme.barBg.copy(alpha = 0.72f) else theme.surface,
        border = BorderStroke(if (highlighted) 1.5.dp else 1.dp, if (highlighted) color else theme.hairline),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp)) {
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
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowRight,
                    contentDescription = "查看当月流水",
                    tint = theme.textMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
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

/** 自定义 Canvas 主题色折线图：支持点击与水平滑动读数（竖向指示线 + 高亮圆点）。 */
@Composable
private fun TrendChart(
    values: List<Double>,
    selectedIndex: Int?,
    onSelectIndex: (Int?) -> Unit,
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
        fun indexForX(x: Float): Int? {
            if (!geometry.hasLine || geometry.pointsX.isEmpty()) return null
            val chartSpan = (geometry.right - geometry.left).coerceAtLeast(1f)
            val fraction = ((x - geometry.left) / chartSpan).coerceIn(0f, 1f)
            return (fraction * (geometry.pointsX.size - 1)).roundToInt().coerceIn(0, geometry.pointsX.lastIndex)
        }
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(geometry.pointsX.size, geometry.left, geometry.right) {
                    detectTapGestures { offset ->
                        onSelectIndex(indexForX(offset.x))
                    }
                }
                .pointerInput(geometry.pointsX.size, geometry.left, geometry.right) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        onSelectIndex(indexForX(change.position.x))
                    }
                },
        ) {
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
            if (selectedIndex != null && selectedIndex in g.pointsX.indices) {
                val sx = g.pointsX[selectedIndex]
                val sy = g.pointsY[selectedIndex]
                val topY = g.gridY.lastOrNull() ?: 0f
                val bottomY = g.gridY.firstOrNull() ?: size.height
                drawLine(
                    color = g.accent.copy(alpha = 0.55f),
                    start = Offset(sx, topY),
                    end = Offset(sx, bottomY),
                    strokeWidth = g.averageStrokeWidth,
                    pathEffect = g.dashEffect,
                )
                drawCircle(color = g.accent.copy(alpha = 0.22f), radius = g.pointFillRadius * 2.5f, center = Offset(sx, sy))
                drawCircle(color = g.pointFill, radius = g.pointFillRadius * 1.45f, center = Offset(sx, sy))
                drawCircle(color = g.accent, radius = g.pointStrokeRadius * 1.45f, center = Offset(sx, sy))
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

/** 自定义 Canvas 彩色环形图：支持点击扇区高亮读数，再次点击下钻当月流水。 */
@Composable
private fun DonutChart(
    breakdown: List<CategoryBreakdown>,
    convertedAmounts: List<Double>,
    selectedIndex: Int?,
    onSelectIndex: (Int?) -> Unit,
    displayCurrency: String,
    showPercent: Boolean,
    labelColor: Color,
    centerTitle: String = "",
    centerValue: String = "",
    mutedLabelColor: Color = labelColor.copy(alpha = 0.6f),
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
        val cx = widthPx / 2f
        val cy = heightPx / 2f
        val outer = minOf(widthPx * 0.17f, heightPx * 0.32f)
        val inner = outer * 0.56f
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(geometry.arcs.size, cx, cy, outer) {
                    detectTapGestures { offset ->
                        val dx = offset.x - cx
                        val dy = offset.y - cy
                        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                        if (dist < inner * 0.85f || dist > outer * 1.45f) {
                            onSelectIndex(null)
                            return@detectTapGestures
                        }
                        var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                        if (deg < -90f) deg += 360f
                        val hit = geometry.arcs.indexOfFirst { arc ->
                            deg >= arc.startAngle && deg <= arc.startAngle + arc.sweepAngle
                        }
                        onSelectIndex(if (hit >= 0) hit else null)
                    }
                },
        ) {
            val g = geometry
            val native = drawContext.canvas.nativeCanvas
            var index = 0
            while (index < g.arcs.size) {
                val arc = g.arcs[index]
                val isSelected = selectedIndex == index
                val dimmed = selectedIndex != null && !isSelected
                drawArc(
                    color = if (dimmed) arc.color.copy(alpha = 0.34f) else arc.color,
                    startAngle = arc.startAngle,
                    sweepAngle = arc.sweepAngle,
                    useCenter = false,
                    topLeft = g.arcTopLeft,
                    size = g.arcSize,
                    style = if (isSelected) Stroke(width = g.ringStroke.width * 1.18f, cap = StrokeCap.Butt) else g.ringStroke,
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
        // 环形中心动态核心读数：未选中展示本月总额，选中展示当前分类与金额
        if (centerTitle.isNotBlank() || centerValue.isNotBlank()) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(72.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = centerTitle,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    color = mutedLabelColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    text = centerValue,
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = labelColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}
