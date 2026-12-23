@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package io.portfoliomanager.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.DefaultCatalog
import io.portfoliomanager.android.domain.ExpressionEvaluator
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import io.portfoliomanager.android.ui.theme.parseHexColor
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

/** 打开全屏计算器记账页的请求：编辑已有流水，或从分类卡片预设类型/分类/日期新建。 */
data class CalculatorEntryRequest(
    val existing: LedgerTransaction? = null,
    val presetType: TxType = TxType.EXPENSE,
    val presetCategoryId: Long? = null,
    val presetDate: String? = null,
)

private val CALC_OPERATORS = "+-×÷"

/** 全屏计算器记账页：表达式金额、子分类胶囊、奶黄快捷栏与 4×4 键盘。 */
@Composable
fun CalculatorEntrySheet(
    state: MainUiState,
    request: CalculatorEntryRequest,
    onDismiss: () -> Unit,
    onSave: (LedgerTransaction, (Boolean) -> Unit) -> Unit,
    onDelete: (LedgerTransaction) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val accounts = remember(state.snapshot.accounts, state.snapshot.transactions.size) {
        state.snapshot.accounts.filter { it.deletedAt == null }
    }
    val categories = remember(state.snapshot.categories, state.snapshot.transactions.size) {
        state.snapshot.categories.filter { it.deletedAt == null }.sortedBy { it.sortOrder }
    }
    var editingExisting by remember(request) { mutableStateOf(request.existing) }
    var txType by remember(request) { mutableStateOf(request.existing?.txType ?: request.presetType) }
    var categoryId by remember(request) {
        mutableStateOf(
            request.existing?.categoryId ?: request.presetCategoryId ?: categories
                .firstOrNull { it.txType == (request.existing?.txType ?: request.presetType) }?.id,
        )
    }
    var accountId by remember(request) {
        mutableStateOf(request.existing?.accountId ?: accounts.firstOrNull()?.id)
    }
    var currency by remember(request) {
        mutableStateOf(
            request.existing?.currency?.uppercase(Locale.ROOT)
                ?: accounts.firstOrNull { it.id == (request.existing?.accountId ?: accounts.firstOrNull()?.id) }?.currency
                ?: "CNY",
        )
    }
    var expression by remember(request) { mutableStateOf(request.existing?.amount?.let(::plainNumber) ?: "") }
    var subcategory by remember(request) { mutableStateOf(request.existing?.subcategory) }
    var note by remember(request) { mutableStateOf(request.existing?.note ?: "") }
    var date by remember(request) {
        mutableStateOf(request.existing?.date ?: request.presetDate ?: state.todayDate.ifBlank { LocalDate.now().toString() })
    }
    var continuous by remember(request) { mutableStateOf(false) }
    var saving by remember(request) { mutableStateOf(false) }
    var error by remember(request) { mutableStateOf<String?>(null) }
    var showNoteDialog by remember { mutableStateOf(false) }
    var showAccountPicker by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }
    var showRecent by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val account = accounts.firstOrNull { it.id == accountId }
    val category = categoryId?.let { id -> categories.firstOrNull { it.id == id } }
    val accent = parseColorOrDefault(category?.colorHex, theme.primary)
    // A leading minus on an existing negative amount is a sign, not a binary operator.
    val hasOperator = ExpressionEvaluator.hasOperator(expression.removePrefix("-"))
    val previewValue: Double? = if (hasOperator) ExpressionEvaluator.evaluate(expression) else null
    val title = when {
        txType == TxType.TRANSFER -> "转账"
        category != null -> category.name
        else -> "未分类"
    }

    fun appendKey(key: String) {
        error = null
        when (key) {
            "+", "-", "×", "÷" -> {
                if (expression.isEmpty()) return
                expression = if (expression.last() in CALC_OPERATORS) expression.dropLast(1) + key else expression + key
            }
            "." -> {
                val tail = expression.takeLastWhile { it.isDigit() || it == '.' }
                if (tail.contains('.')) return
                expression = when {
                    expression.isEmpty() -> "0."
                    expression.last() in CALC_OPERATORS -> expression + "0."
                    else -> expression + "."
                }
            }
            "⌫" -> expression = expression.dropLast(1)
            else -> {
                if (expression.length >= 16) return
                expression = when {
                    expression == "0" -> key
                    expression.isEmpty() -> key
                    expression.last() in CALC_OPERATORS -> expression + key
                    else -> expression + key
                }
            }
        }
    }

    fun loadForEdit(tx: LedgerTransaction) {
        editingExisting = tx
        txType = tx.txType
        categoryId = tx.categoryId
        accountId = tx.accountId
        currency = tx.currency.uppercase(Locale.ROOT)
        expression = plainNumber(tx.amount)
        subcategory = tx.subcategory
        note = tx.note
        date = tx.date
        error = null
    }

    fun saveEntry() {
        val selectedAccount = accounts.firstOrNull { it.id == accountId }
        if (selectedAccount == null) {
            error = "请先选择入账账户"
            return
        }
        val amount = ExpressionEvaluator.evaluate(expression)
        if (amount == null || !amount.isFinite()) {
            error = "请输入有效金额"
            return
        }
        if (amount == 0.0) {
            error = "金额不能为 0"
            return
        }
        val cleanDate = date.trim()
        if (!isValidDate(cleanDate)) {
            error = "日期格式应为 YYYY-MM-DD"
            return
        }
        val isTransfer = txType == TxType.TRANSFER
        val base = editingExisting
        val nowMillis = System.currentTimeMillis()
        val tx = LedgerTransaction(
            id = base?.id ?: 0L,
            uuid = base?.uuid ?: UUID.randomUUID().toString(),
            txType = txType,
            accountId = selectedAccount.id,
            toAccountId = if (isTransfer) base?.toAccountId else null,
            categoryId = if (isTransfer) null else categoryId,
            amount = amount,
            currency = currency.trim().uppercase(Locale.ROOT),
            toAmount = if (isTransfer) base?.toAmount else null,
            toCurrency = if (isTransfer) base?.toCurrency else null,
            date = cleanDate,
            timestampMillis = if (base != null && base.date == cleanDate) base.timestampMillis else timestampForDate(cleanDate, nowMillis),
            note = note.trim(),
            tags = base?.tags ?: emptyList(),
            linkedAssetKey = if (isTransfer) null else base?.linkedAssetKey,
            updatedAt = nowMillis,
            deletedAt = null,
            subcategory = if (isTransfer) null else subcategory?.trim()?.ifEmpty { null },
        )
        error = null
        saving = true
        onSave(tx) { success ->
            saving = false
            if (success) {
                if (continuous) {
                    editingExisting = null
                    expression = ""
                    note = ""
                    subcategory = null
                } else {
                    onDismiss()
                }
            }
        }
    }

    fun submitExpression() {
        if (hasOperator) {
            val value = ExpressionEvaluator.evaluate(expression)
            if (value == null || !value.isFinite()) {
                error = "表达式无法计算"
                return
            }
            if (value == 0.0) {
                error = "金额不能为 0"
                return
            }
            expression = plainNumber(value)
            error = null
            return
        }
        saveEntry()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = theme.pageBg, contentColor = theme.inkPrimary) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 14.dp),
            ) {
                // ---- 顶栏：× | 分类名 | 删除 + 近期流水 ----
                Row(
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭", tint = theme.inkPrimary)
                    }
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(enabled = txType != TxType.TRANSFER) { showCategoryPicker = true },
                            shape = RoundedCornerShape(50),
                            color = theme.surface,
                            border = BorderStroke(1.dp, theme.hairline),
                            shadowElevation = 0.dp,
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 6.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (category != null && txType != TxType.TRANSFER) {
                                    CategoryIcon(
                                        iconKey = category.iconKey,
                                        categoryName = category.name,
                                        accentColor = accent,
                                        size = 24.dp,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                } else {
                                    Spacer(Modifier.width(4.dp))
                                }
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = theme.inkPrimary,
                                    maxLines = 1,
                                )
                                if (txType != TxType.TRANSFER) {
                                    Spacer(Modifier.width(2.dp))
                                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "切换分类", tint = theme.textMuted, modifier = Modifier.size(17.dp))
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (editingExisting != null) {
                            IconButton(onClick = { confirmDelete = true }) {
                                Icon(Icons.Filled.Delete, contentDescription = "删除流水", tint = theme.expense)
                            }
                        }
                        CircleIconButton(onClick = { showRecent = true }, size = 36.dp) {
                            Icon(Icons.Filled.List, contentDescription = "近期流水", tint = theme.primary, modifier = Modifier.size(19.dp))
                        }
                    }
                }

                // ---- 金额表达式显示区 ----
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = if (expression.startsWith("-")) {
                            "-" + currencyPrefix(currency) + expression.removePrefix("-")
                        } else {
                            currencyPrefix(currency) + expression.ifEmpty { "0" }
                        },
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Bold,
                        color = theme.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                    )
                    if (hasOperator && previewValue != null && previewValue.isFinite()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "= ${formatTrimMoney(previewValue, currency)}",
                            style = MaterialTheme.typography.titleMedium,
                            color = theme.textMuted,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    if (note.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Surface(shape = RoundedCornerShape(50), color = theme.barBg) {
                            Text(
                                text = "备注：$note",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = theme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (error != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = error ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = theme.expense,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                // ---- 二级子分类胶囊 ----
                val subcategories = DefaultCatalog.subcategoriesFor(category?.name ?: "")
                if (subcategories.isNotEmpty() && txType != TxType.TRANSFER) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        subcategories.forEach { sub ->
                            QuickChip(
                                label = sub,
                                selected = subcategory == sub,
                                onClick = { subcategory = if (subcategory == sub) null else sub },
                            )
                        }
                    }
                }

                // ---- 主题奶黄快捷操作条 ----
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = theme.keyBg,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        QuickActionCell(label = "备注", modifier = Modifier.weight(1f)) { showNoteDialog = true }
                        CreamDivider()
                        QuickActionCell(
                            label = account?.name?.let { if (it.length > 4) it.take(4) + "…" else it } ?: "账户",
                            modifier = Modifier.weight(1f),
                        ) { showAccountPicker = true }
                        CreamDivider()
                        QuickActionCell(
                            label = if (date == state.todayDate) "今天" else formatMonthDay(date),
                            modifier = Modifier.weight(1f),
                        ) { showDatePicker = true }
                        CreamDivider()
                        QuickActionCell(
                            label = "连续记账",
                            active = continuous,
                            modifier = Modifier.weight(1f),
                        ) { continuous = !continuous }
                    }
                }

                // ---- 4×4 定制计算器键盘 ----
                Column(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CalcKeyRow {
                        NumberKey("7", Modifier.weight(1f)) { appendKey("7") }
                        NumberKey("8", Modifier.weight(1f)) { appendKey("8") }
                        NumberKey("9", Modifier.weight(1f)) { appendKey("9") }
                        CalcFunctionKey(Modifier.weight(1f), onClick = { appendKey("⌫") }) {
                            BackspaceGlyph(theme.textMuted, size = 24.dp)
                        }
                    }
                    CalcKeyRow {
                        NumberKey("4", Modifier.weight(1f)) { appendKey("4") }
                        NumberKey("5", Modifier.weight(1f)) { appendKey("5") }
                        NumberKey("6", Modifier.weight(1f)) { appendKey("6") }
                        DualOperatorKey(left = "+", right = "×", modifier = Modifier.weight(1f), onLeft = { appendKey("+") }, onRight = { appendKey("×") })
                    }
                    CalcKeyRow {
                        NumberKey("1", Modifier.weight(1f)) { appendKey("1") }
                        NumberKey("2", Modifier.weight(1f)) { appendKey("2") }
                        NumberKey("3", Modifier.weight(1f)) { appendKey("3") }
                        DualOperatorKey(left = "-", right = "÷", modifier = Modifier.weight(1f), onLeft = { appendKey("-") }, onRight = { appendKey("÷") })
                    }
                    CalcKeyRow {
                        CalcFunctionKey(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val codes = DefaultCatalog.currencies.map { it.code }
                                val index = codes.indexOf(currency.uppercase(Locale.ROOT))
                                currency = codes[(index + 1).mod(codes.size)]
                            },
                        ) {
                            Text(
                                text = "${currencyPrefix(currency).trim()} ${currency.uppercase(Locale.ROOT)}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = theme.primary,
                            )
                        }
                        NumberKey("0", Modifier.weight(1f)) { appendKey("0") }
                        NumberKey(".", Modifier.weight(1f)) { appendKey(".") }
                        CalcEqualsKey(
                            label = if (hasOperator) "=" else "完成",
                            modifier = Modifier.weight(1f),
                            onClick = { submitExpression() },
                        )
                    }
                }
            }
        }
    }

    // ---- 备注编辑 ----
    if (showNoteDialog) {
        var draft by remember { mutableStateOf(note) }
        AppDialog(
            title = "备注",
            onDismiss = { showNoteDialog = false },
            confirmText = "确定",
            onConfirm = {
                note = draft.trim()
                showNoteDialog = false
            },
        ) {
            LedgerTextField(
                value = draft,
                onValueChange = { draft = it },
                label = "这笔流水的备注",
                placeholder = "例如：朋友聚餐",
                singleLine = false,
                minLines = 2,
            )
        }
    }

    // ---- 账户选择 ----
    if (showAccountPicker) {
        AppDialog(
            title = "选择账户",
            onDismiss = { showAccountPicker = false },
            onConfirm = null,
            dismissText = "关闭",
        ) {
            if (accounts.isEmpty()) {
                EmptyHint("还没有账户，请先到「账户」页新建。")
            }
            accounts.forEach { item ->
                val selected = item.id == accountId
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            accountId = item.id
                            currency = item.currency.uppercase(Locale.ROOT)
                            showAccountPicker = false
                        },
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) theme.barBg else theme.trackGray.copy(alpha = 0.6f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AccountIcon(account = item, size = 34.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.name, fontWeight = FontWeight.SemiBold, color = theme.inkPrimary, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${accountTypeLabel(item.type)} · ${item.currency}${if (item.cardTail.isNotBlank()) " · ${item.cardTail}" else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.textMuted,
                            )
                        }
                        if (selected) Text("当前", style = MaterialTheme.typography.labelSmall, color = theme.primary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    // ---- 日期选择 ----
    if (showDatePicker) {
        var draft by remember { mutableStateOf(date) }
        AppDialog(
            title = "选择日期",
            onDismiss = { showDatePicker = false },
            confirmText = "确定",
            confirmEnabled = isValidDate(draft),
            onConfirm = {
                date = draft.trim()
                showDatePicker = false
                error = null
            },
        ) {
            QuickDateField(value = draft, onValueChange = { draft = it }, label = "入账日期")
        }
    }

    // ---- 分类选择（含支出/收入切换） ----
    if (showCategoryPicker) {
        var pickerType by remember { mutableStateOf(if (txType == TxType.INCOME) TxType.INCOME else TxType.EXPENSE) }
        val options = categories.filter { it.txType == pickerType }
        AppDialog(
            title = "选择分类",
            onDismiss = { showCategoryPicker = false },
            onConfirm = null,
            dismissText = "关闭",
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickChip(label = "支出", selected = pickerType == TxType.EXPENSE) { pickerType = TxType.EXPENSE }
                QuickChip(label = "收入", selected = pickerType == TxType.INCOME) { pickerType = TxType.INCOME }
            }
            options.chunked(3).forEach { rowItems ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowItems.forEach { option ->
                        val selected = option.id == categoryId && pickerType == txType
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    txType = pickerType
                                    categoryId = option.id
                                    subcategory = null
                                    showCategoryPicker = false
                                },
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) theme.barBg else theme.trackGray.copy(alpha = 0.65f),
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                CategoryIcon(
                                    iconKey = option.iconKey,
                                    categoryName = option.name,
                                    accentColor = parseColorOrDefault(option.colorHex, theme.primary),
                                    size = 34.dp,
                                )
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    text = option.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) theme.primary else theme.inkPrimary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }

    // ---- 该分类近期流水 ----
    if (showRecent) {
        val recent = remember(categoryId, state.snapshot.transactions, state.selectedYearMonth) {
            state.snapshot.transactions
                .filter { it.deletedAt == null && (categoryId == null || it.categoryId == categoryId) }
                .sortedWith(compareByDescending<LedgerTransaction> { it.date }.thenByDescending { it.timestampMillis })
                .take(30)
        }
        AppDialog(
            title = "近期流水 · $title",
            subtitle = "点击任意一笔载入上方编辑。",
            onDismiss = { showRecent = false },
            onConfirm = null,
            dismissText = "关闭",
            maxHeight = 620.dp,
        ) {
            if (recent.isEmpty()) {
                EmptyHint("该分类还没有流水。")
            }
            recent.forEach { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            loadForEdit(item)
                            showRecent = false
                        }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = buildString {
                                append(formatMonthDay(item.date))
                                if (item.subcategory != null) append(" · ${item.subcategory}")
                                if (item.note.isNotBlank()) append(" · ${item.note}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = theme.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = accountNameOf(accounts, item.accountId),
                            style = MaterialTheme.typography.labelSmall,
                            color = theme.textMuted,
                        )
                    }
                    Text(
                        text = formatSignedMoney(
                            if (item.txType == TxType.EXPENSE) -item.amount else item.amount,
                            item.currency,
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (item.txType == TxType.EXPENSE) theme.expense else theme.income,
                    )
                }
            }
        }
    }

    if (confirmDelete && editingExisting != null) {
        ConfirmDialog(
            title = "删除这笔流水？",
            message = "删除后该流水不再计入账户余额与月度统计，且无法在界面中恢复。",
            onConfirm = {
                confirmDelete = false
                editingExisting?.let(onDelete)
                onDismiss()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

private fun parseColorOrDefault(hex: String?, fallback: Color): Color = parseHexColor(hex, fallback)

private fun accountNameOf(accounts: List<io.portfoliomanager.android.domain.Account>, accountId: Long): String =
    accounts.firstOrNull { it.id == accountId }?.name ?: "未知账户"

@Composable
private fun CreamDivider() {
    val theme = LocalLedgerTheme.current
    Box(modifier = Modifier.width(1.dp).height(18.dp).background(theme.primary.copy(alpha = 0.16f)))
}

@Composable
private fun QuickActionCell(
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    Box(
        modifier = modifier.fillMaxSize().clickable(onClick = onClick).padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) theme.primary else theme.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CalcKeyRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(54.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun NumberKey(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = theme.surface,
        contentColor = theme.inkPrimary,
        border = BorderStroke(1.dp, theme.hairline.copy(alpha = 0.85f)),
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(text = label, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = theme.inkPrimary)
        }
    }
}

@Composable
private fun CalcFunctionKey(modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = theme.keyBg,
        contentColor = theme.primary,
        border = BorderStroke(1.dp, theme.hairline.copy(alpha = 0.65f)),
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
private fun DualOperatorKey(
    left: String,
    right: String,
    modifier: Modifier = Modifier,
    onLeft: () -> Unit,
    onRight: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = modifier.fillMaxSize(),
        shape = RoundedCornerShape(14.dp),
        color = theme.keyBg,
        contentColor = theme.primary,
        border = BorderStroke(1.dp, theme.hairline.copy(alpha = 0.65f)),
        shadowElevation = 0.dp,
    ) {
        Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.weight(1f).fillMaxSize().clickable(onClick = onLeft),
                contentAlignment = Alignment.Center,
            ) {
                Text(left, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = theme.primary)
            }
            Box(modifier = Modifier.width(1.dp).height(20.dp).background(theme.primary.copy(alpha = 0.18f)))
            Box(
                modifier = Modifier.weight(1f).fillMaxSize().clickable(onClick = onRight),
                contentAlignment = Alignment.Center,
            ) {
                Text(right, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = theme.primary)
            }
        }
    }
}

@Composable
private fun CalcEqualsKey(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = theme.accent,
        contentColor = theme.accentInk,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = if (label == "完成") 17.sp else 24.sp,
                fontWeight = FontWeight.Bold,
                color = theme.accentInk,
            )
        }
    }
}
