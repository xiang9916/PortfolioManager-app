@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.portfoliomanager.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.portfoliomanager.android.data.market.AssetLookupResult
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.AssetIdentity
import io.portfoliomanager.android.domain.AssetMarket
import io.portfoliomanager.android.domain.AssetTicker
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.DefaultCatalog
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.PositionValuation
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.domain.StrategyGroup
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import io.portfoliomanager.android.ui.theme.parseHexColor
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

/** 展示币种切换弹窗（主页、账户、明细共用；可选直达汇率管理）。 */
@Composable
fun CurrencyPickerDialog(
    state: MainUiState,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    onManageFxRates: (() -> Unit)? = null,
) {
    val theme = LocalLedgerTheme.current
    AppDialog(
        title = "切换展示币种",
        subtitle = "净资产、统计与图表按所选币种展示；所有换算使用本地汇率。",
        onDismiss = onDismiss,
        confirmText = if (onManageFxRates != null) "管理汇率" else "保存",
        onConfirm = onManageFxRates,
        dismissText = "关闭",
        maxHeight = 560.dp,
    ) {
        DefaultCatalog.currencies.forEach { info ->
            val selected = info.code == state.displayCurrency
            val shape = RoundedCornerShape(14.dp)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .clickable { onSelect(info.code) },
                shape = shape,
                color = if (selected) theme.barBg else theme.trackGray.copy(alpha = 0.45f),
                contentColor = if (selected) theme.primary else theme.inkPrimary,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selected) {
                        CategoryIcon("tag", size = 30.dp, accentColor = theme.accent, glyph = io.portfoliomanager.android.ui.CategoryGlyph.MORE)
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${info.code} · ${info.displayName}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "1 ${info.code} ≈ ${formatTrimMoney(state.fxRates[info.code] ?: info.defaultRateToCny, "CNY")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = theme.textMuted,
                        )
                    }
                    if (selected) {
                        Icon(imageVector = Icons.Filled.Check, contentDescription = "当前展示币种", tint = theme.primary)
                    }
                }
            }
        }
    }
}

private val ACCOUNT_SWATCHES = listOf(
    "#5553A6", "#5AA2F8", "#2CC990", "#F5B942", "#F65B6E", "#B688E8", "#38BDF8", "#94A3B8",
)

private fun sanitizeSignedDecimal(raw: String): String {
    val negative = raw.trimStart().startsWith("-")
    val body = sanitizeDecimalInput(raw.removePrefix("-"))
    return if (negative) "-$body" else body
}

/** 新建 / 编辑资金、信用、应收或应付账户弹窗。 */
@Composable
fun AccountEditorDialog(
    existing: Account?,
    nextSortOrder: Int,
    defaultType: AccountType = AccountType.CASH,
    onDismiss: () -> Unit,
    onSave: (Account) -> Unit,
    onDelete: (Account) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    var name by remember(existing, defaultType) { mutableStateOf(existing?.name ?: "") }
    var type by remember(existing, defaultType) { mutableStateOf(existing?.type ?: defaultType) }
    var currency by remember(existing) { mutableStateOf(existing?.currency ?: "CNY") }
    val initialDisplayAmount = remember(existing) {
        val raw = existing?.initialBalance
        if (raw == null) {
            "0"
        } else if (existing.type == AccountType.PAYABLE) {
            plainNumber(kotlin.math.abs(raw))
        } else {
            plainNumber(raw)
        }
    }
    var initialBalanceText by remember(existing) { mutableStateOf(initialDisplayAmount) }
    var creditLimitText by remember(existing) { mutableStateOf(existing?.creditLimit?.let(::plainNumber) ?: "") }
    var cardTail by remember(existing) { mutableStateOf(existing?.cardTail ?: "") }
    var note by remember(existing) { mutableStateOf(existing?.note ?: "") }
    var dueDate by remember(existing) { mutableStateOf(existing?.dueDate ?: "") }
    var colorHex by remember(existing) { mutableStateOf(existing?.colorHex ?: ACCOUNT_SWATCHES.first()) }
    var archived by remember(existing) { mutableStateOf(existing?.archived ?: false) }
    var includeInAssets by remember(existing) { mutableStateOf(existing?.includeInAssets ?: true) }
    var error by remember(existing) { mutableStateOf<String?>(null) }
    var confirmDelete by remember(existing) { mutableStateOf(false) }

    fun submitAccount() {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            error = "请填写账户名称"
            return
        }
        val parsedBalance = if (initialBalanceText.trim().isEmpty()) 0.0 else initialBalanceText.trim().toDoubleOrNull()
        if (parsedBalance == null || !parsedBalance.isFinite()) {
            error = "初始金额格式不正确"
            return
        }
        val storedBalance = if (type == AccountType.PAYABLE) {
            -kotlin.math.abs(parsedBalance)
        } else {
            parsedBalance
        }
        val limit: Double? = if (type == AccountType.CREDIT && creditLimitText.trim().isNotEmpty()) {
            creditLimitText.trim().toDoubleOrNull()
        } else {
            null
        }
        if (type == AccountType.CREDIT && creditLimitText.trim().isNotEmpty() && (limit == null || limit <= 0.0)) {
            error = "信用额度必须大于 0"
            return
        }
        val created = Account(
            id = existing?.id ?: 0L,
            uuid = existing?.uuid?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            name = trimmedName,
            type = type,
            currency = currency,
            initialBalance = storedBalance,
            creditLimit = limit,
            colorHex = colorHex,
            sortOrder = existing?.sortOrder ?: nextSortOrder,
            archived = archived,
            updatedAt = System.currentTimeMillis(),
            deletedAt = null,
            cardTail = cardTail.trim(),
            includeInAssets = includeInAssets,
            note = note.trim(),
            dueDate = dueDate.trim(),
        )
        error = null
        onSave(created)
    }

    AppDialog(
        title = if (existing == null) "新建账户" else "编辑账户",
        subtitle = "账户余额 = 初始余额 + 收入 − 支出 + 转入 − 转出。",
        onDismiss = onDismiss,
        confirmText = "保存",
        onConfirm = { submitAccount() },
    ) {
        LedgerTextField(
            value = name,
            onValueChange = { name = it },
            label = "账户名称",
            placeholder = "例如：日常储蓄卡",
        )
        PickerField(
            label = "账户类型",
            options = AccountType.entries,
            selected = type,
            optionLabel = { accountTypeLabel(it) },
            onSelect = { type = it },
        )
        PickerField(
            label = "币种",
            options = DefaultCatalog.currencies.map { it.code },
            selected = currency,
            optionLabel = { code ->
                val info = DefaultCatalog.currencies.firstOrNull { it.code == code }
                if (info == null) code else "$code · ${info.displayName}"
            },
            onSelect = { currency = it },
        )
        val balanceLabel = when (type) {
            AccountType.RECEIVABLE -> "初始应收金额（${currency}）"
            AccountType.PAYABLE -> "初始应付欠款（${currency}）"
            else -> "初始余额（${currency}）"
        }
        val balanceHint = when (type) {
            AccountType.RECEIVABLE -> "填写正数表示对方当前欠我的金额；转入增加、转出收回"
            AccountType.PAYABLE -> "填写正数表示我当前欠对方的金额；转入归还、转出或记支出增加欠款"
            AccountType.CREDIT -> "信用卡可填负数表示已欠款"
            else -> null
        }
        LedgerTextField(
            value = initialBalanceText,
            onValueChange = {
                initialBalanceText = if (type == AccountType.PAYABLE) sanitizeDecimalInput(it) else sanitizeSignedDecimal(it)
            },
            label = balanceLabel,
            placeholder = "0",
            keyboardType = KeyboardType.Decimal,
            supportingText = balanceHint,
        )
        if (type == AccountType.RECEIVABLE || type == AccountType.PAYABLE) {
            LedgerTextField(
                value = dueDate,
                onValueChange = { dueDate = it.take(16) },
                label = "约定日期 / 到期日（可选）",
                placeholder = "例如 2027-01-31",
            )
            LedgerTextField(
                value = note,
                onValueChange = { note = it.take(120) },
                label = "备注（可选）",
                placeholder = "例如：差旅报销、朋友借款等",
            )
        } else {
            LedgerTextField(
                value = cardTail,
                onValueChange = { cardTail = it.filter { ch -> ch.isLetterOrDigit() }.take(8) },
                label = "尾号 / 简标（可选）",
                placeholder = "例如 8888",
            )
        }
        if (type == AccountType.CREDIT) {
            LedgerTextField(
                value = creditLimitText,
                onValueChange = { creditLimitText = sanitizeDecimalInput(it) },
                label = "信用额度（${currency}）",
                placeholder = "例如 20000",
                keyboardType = KeyboardType.Decimal,
                supportingText = "留空表示暂不设置额度进度条",
            )
        }
        FieldLabel("卡片主题色")
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ACCOUNT_SWATCHES.forEach { hex ->
                val color = parseHexColor(hex, theme.primary)
                val selected = hex == colorHex
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(
                            width = if (selected) 3.dp else 1.dp,
                            color = if (selected) theme.inkPrimary else theme.surface.copy(alpha = 0.55f),
                            shape = CircleShape,
                        )
                        .clickable { colorHex = hex },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Icon(Icons.Filled.Check, contentDescription = "已选配色", tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("归档账户", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = theme.inkPrimary)
                Text(
                    text = "归档后不显示在账户分组，但仍参与余额计算。",
                    style = MaterialTheme.typography.labelSmall,
                    color = theme.textMuted,
                )
            }
            Switch(checked = archived, onCheckedChange = { archived = it })
        }
        val isLiability = type == AccountType.CREDIT || type == AccountType.PAYABLE
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (isLiability) "计入总负债" else "计入总资产",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = theme.inkPrimary,
                )
                Text(
                    text = if (isLiability) {
                        "关闭后仍单独计算该账户欠款，但不计入总负债与净资产。"
                    } else {
                        "关闭后仍单独计算该账户余额，但不计入总资产与净资产。"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = theme.textMuted,
                )
            }
            Switch(checked = includeInAssets, onCheckedChange = { includeInAssets = it })
        }
        error?.let { message -> InfoBanner(text = message, color = theme.expense) }
        if (existing != null) {
            DangerActionButton(text = "删除账户", onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth())
        }
    }

    if (confirmDelete && existing != null) {
        ConfirmDialog(
            title = "删除账户「${existing.name}」？",
            message = "账户会被软删除并立即从卡片网格与余额汇总中移除；其历史流水仍保留在本地。",
            onConfirm = {
                confirmDelete = false
                onDelete(existing)
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** 新建 / 编辑证券持仓弹窗：录入代码时用 AssetIdentity 实时展示识别的市场与资金池。 */
@Composable
fun HoldingEditorDialog(
    existing: PositionValuation?,
    asset: Asset?,
    holding: Holding?,
    strategyGroups: List<StrategyGroup> = emptyList(),
    onDismiss: () -> Unit,
    onSave: (Asset, Holding, Quote?) -> Unit,
    onDelete: (String) -> Unit,
    onLookupAsset: ((String, (Result<AssetLookupResult>) -> Unit) -> Unit)? = null,
    onQuickUpdateQuote: (() -> Unit)? = null,
) {
    val theme = LocalLedgerTheme.current
    val editing = existing != null
    var code by remember(existing) { mutableStateOf(existing?.assetKey ?: "") }
    var name by remember(existing) { mutableStateOf(asset?.name ?: "") }
    var marketOverride by remember(existing) { mutableStateOf(asset?.market?.name) }
    var strategyGroupId by remember(existing, asset) {
        mutableStateOf(asset?.strategyGroupId?.takeIf { it.isNotBlank() } ?: StrategyGroup.DEFAULT_ID)
    }
    var currencyTouched by remember(existing) { mutableStateOf(editing) }
    var currency by remember(existing) { mutableStateOf(holding?.currency ?: asset?.currency ?: "CNY") }
    var quantityText by remember(existing) { mutableStateOf(holding?.quantity?.let(::plainNumber) ?: "") }
    var costText by remember(existing) { mutableStateOf(holding?.costBasis?.let(::plainNumber) ?: "") }
    var priceText by remember(existing) { mutableStateOf("") }
    var quoteDate by remember(existing) { mutableStateOf(LocalDate.now().toString()) }
    var quoteSource by remember(existing) { mutableStateOf("manual") }
    var lookingUp by remember(existing) { mutableStateOf(false) }
    var lookupHint by remember(existing) { mutableStateOf<String?>(null) }
    var error by remember(existing) { mutableStateOf<String?>(null) }
    var confirmDelete by remember(existing) { mutableStateOf(false) }

    val trimmedCode = code.trim().uppercase(Locale.ROOT)
    val canonicalCode = remember(trimmedCode) {
        if (trimmedCode.isEmpty()) "" else AssetTicker.canonical(trimmedCode).ifEmpty { trimmedCode }
    }
    val identity = remember(trimmedCode, canonicalCode, marketOverride, currency) {
        if (trimmedCode.isEmpty()) {
            null
        } else {
            AssetIdentity(key = canonicalCode, ticker = trimmedCode, marketRaw = marketOverride, currency = currency)
        }
    }
    val marketOptions: List<String?> = remember { listOf<String?>(null) + AssetMarket.entries.map { it.name } }

    fun submitHolding() {
        val rawCode = code.trim()
        if (rawCode.isEmpty()) {
            error = "请填写证券代码"
            return
        }
        val quantity = parseAmount(quantityText)
        if (quantity == null || quantity <= 0.0) {
            error = "持仓份额必须大于 0"
            return
        }
        val cost = parseAmount(costText)
        if (cost == null || cost < 0.0) {
            error = "总成本必须为非负数字"
            return
        }
        val canonical = AssetTicker.canonical(rawCode).ifEmpty { rawCode.uppercase(Locale.ROOT) }
        val overrideMarket = marketOverride?.let { picked -> AssetMarket.entries.firstOrNull { it.name == picked } }
        val resolvedMarket = overrideMarket ?: AssetMarket.infer(rawCode)
        val pool = resolvedMarket?.pool ?: AssetMarket.pool(marketOverride, rawCode, currency)
        val preparedAsset = Asset(
            id = asset?.id,
            key = canonical,
            name = name.trim().ifEmpty { canonical },
            ticker = rawCode,
            market = resolvedMarket,
            assetClass = asset?.assetClass,
            pool = pool,
            currency = currency,
            source = asset?.source,
            feeRate = asset?.feeRate,
            sortOrder = asset?.sortOrder,
            strategyGroupId = strategyGroupId,
        )
        val preparedHolding = Holding(
            id = holding?.id,
            assetKey = canonical,
            quantity = quantity,
            costBasis = cost,
            currency = currency,
            asOfDate = holding?.asOfDate ?: LocalDate.now().toString(),
        )
        var preparedQuote: Quote? = null
        if (priceText.isNotBlank()) {
            val price = parseAmount(priceText)
            if (price == null || price <= 0.0) {
                error = "最新价必须大于 0"
                return
            }
            if (!isValidDate(quoteDate)) {
                error = "报价日期格式应为 YYYY-MM-DD"
                return
            }
            preparedQuote = Quote(
                symbol = canonical,
                price = price,
                currency = currency,
                date = quoteDate.trim(),
                source = quoteSource.ifBlank { "manual" },
            )
        }
        error = null
        onSave(preparedAsset, preparedHolding, preparedQuote)
    }

    AppDialog(
        title = if (editing) "编辑持仓" else "新增持仓",
        subtitle = "市场与资金池由代码自动识别，也可手动覆盖市场；份额与成本按持仓币种填写。",
        onDismiss = onDismiss,
        confirmText = "保存持仓",
        onConfirm = { submitHolding() },
    ) {
        LedgerTextField(
            value = code,
            onValueChange = { raw ->
                val upper = raw.uppercase(Locale.ROOT)
                code = upper
                error = null
                if (!currencyTouched && marketOverride == null) {
                    AssetMarket.infer(upper)?.let { inferred -> currency = inferred.defaultCurrency }
                }
            },
            enabled = !editing,
            label = "证券代码",
            placeholder = "例如 TESTUS / 9999.HK / 999001",
            supportingText = if (editing) "编辑时锁定代码；如需更换代码请删除后重新新增" else "输入即实时识别市场与资金池",
        )
        if (identity != null) {
            InfoBanner(
                text = "自动识别：代码 ${identity.canonicalTicker} · 市场 ${marketLabel(identity.market)} · 资金池 ${poolLabel(identity.pool)}",
                color = theme.primary,
            )
        }
        if (onLookupAsset != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SecondaryActionButton(
                    text = if (lookingUp) "正在联网拉取…" else "联网拉取名称与最新价",
                    onClick = {
                        val raw = code.trim()
                        if (raw.isEmpty()) {
                            error = "请先填写证券代码"
                            return@SecondaryActionButton
                        }
                        if (lookingUp) return@SecondaryActionButton
                        lookingUp = true
                        error = null
                        lookupHint = null
                        onLookupAsset(raw) { result ->
                            lookingUp = false
                            result.onSuccess { info ->
                                if (name.isBlank() || name.equals(code.trim(), ignoreCase = true)) {
                                    info.name?.takeIf { it.isNotBlank() }?.let { name = it }
                                }
                                if (DefaultCatalog.currencies.any { it.code == info.currency }) {
                                    currency = info.currency
                                    currencyTouched = true
                                }
                                priceText = plainNumber(info.price)
                                quoteDate = info.date
                                quoteSource = info.source
                                val sourceLabel = if (info.source == "eastmoney") "天天基金" else "Yahoo Finance"
                                lookupHint = "已从 $sourceLabel 拉取：${info.name ?: info.key} · ${formatTrimMoney(info.price, info.currency)}（${info.date}）"
                            }.onFailure { err ->
                                error = "拉取行情失败：${err.message ?: "请检查网络或代码"}"
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                if (lookingUp) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = theme.primary,
                    )
                }
            }
            lookupHint?.let { hint ->
                InfoBanner(text = hint, color = theme.income)
            }
        }
        LedgerTextField(
            value = name,
            onValueChange = { name = it },
            label = "名称",
            placeholder = "例如 测试指数ETF",
        )
        if (strategyGroups.isNotEmpty()) {
            PickerField(
                label = "所属策略分组",
                options = strategyGroups.map { it.id },
                selected = strategyGroupId,
                optionLabel = { id -> strategyGroups.firstOrNull { it.id == id }?.name ?: "默认分组" },
                onSelect = { strategyGroupId = it },
            )
        }
        PickerField(
            label = "市场（可选覆盖）",
            options = marketOptions,
            selected = marketOverride,
            optionLabel = { value ->
                if (value == null) "自动识别" else AssetMarket.entries.firstOrNull { it.name == value }?.displayLabel ?: value
            },
            onSelect = { picked ->
                marketOverride = picked
                error = null
                if (!currencyTouched) {
                    val pickedMarket = picked?.let { pickedName -> AssetMarket.entries.firstOrNull { it.name == pickedName } }
                    if (pickedMarket != null) {
                        currency = pickedMarket.defaultCurrency
                    } else {
                        AssetMarket.infer(trimmedCode)?.let { currency = it.defaultCurrency }
                    }
                }
            },
        )
        PickerField(
            label = "持仓币种",
            options = DefaultCatalog.currencies.map { it.code },
            selected = currency,
            optionLabel = { selectedCode ->
                val info = DefaultCatalog.currencies.firstOrNull { it.code == selectedCode }
                if (info == null) selectedCode else "$selectedCode · ${info.displayName}"
            },
            onSelect = { picked ->
                currency = picked
                currencyTouched = true
            },
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LedgerTextField(
                value = quantityText,
                onValueChange = { quantityText = sanitizeDecimalInput(it) },
                label = "持仓份额",
                placeholder = "例如 100",
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.weight(1f),
            )
            LedgerTextField(
                value = costText,
                onValueChange = { costText = sanitizeDecimalInput(it) },
                label = "总成本 (${currency})",
                placeholder = "例如 1000",
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.weight(1f),
            )
        }
        if (!editing) {
            LedgerTextField(
                value = priceText,
                onValueChange = {
                    priceText = sanitizeDecimalInput(it)
                    quoteSource = "manual"
                },
                label = "最新价（可选，${currency}）",
                placeholder = "留空保存后自动联网获取",
                keyboardType = KeyboardType.Decimal,
                supportingText = "留空保存后将自动从 Yahoo / 天天基金拉取最新价，也可手动填写",
            )
            if (priceText.isNotBlank()) {
                QuickDateField(value = quoteDate, onValueChange = { quoteDate = it }, label = "报价日期")
            }
        } else if (existing != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = theme.barBg.copy(alpha = 0.7f),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = if (priceText.isNotBlank()) {
                            "待保存最新价：${priceText} $currency（$quoteDate · ${if (quoteSource == "eastmoney") "天天基金" else if (quoteSource == "yahoo") "Yahoo" else "手动"}）"
                        } else if (existing.quotePrice != null) {
                            "当前最新价：${formatTrimMoney(existing.quotePrice!!, existing.currency)}（${existing.quoteDate ?: "--"}）"
                        } else {
                            "当前缺行情：点击上方「联网拉取」或下方手动录入最新价。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = theme.inkPrimary,
                        fontWeight = FontWeight.Medium,
                    )
                    if (onQuickUpdateQuote != null) {
                        Spacer(Modifier.height(8.dp))
                        SecondaryActionButton(text = "手动更新最新价", onClick = onQuickUpdateQuote)
                    }
                }
            }
        }
        error?.let { message -> InfoBanner(text = message, color = theme.expense) }
        if (editing && existing != null) {
            DangerActionButton(text = "删除持仓", onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth())
        }
    }

    if (confirmDelete && existing != null) {
        ConfirmDialog(
            title = "删除持仓「${existing.name}」？",
            message = "将同时删除该代码的持仓、行情与资产档案，历史关联流水仅保留代码文本。",
            onConfirm = {
                confirmDelete = false
                onDelete(existing.assetKey)
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** 快捷更新最新价弹窗。 */
@Composable
fun QuoteEditorDialog(
    assetKey: String,
    name: String,
    currency: String,
    currentPrice: Double?,
    currentDate: String?,
    onDismiss: () -> Unit,
    onSave: (Double, String) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    var priceText by remember(assetKey) { mutableStateOf("") }
    var dateText by remember(assetKey) { mutableStateOf(LocalDate.now().toString()) }
    var error by remember(assetKey) { mutableStateOf<String?>(null) }

    fun submitQuote() {
        val price = parseAmount(priceText)
        if (price == null || price <= 0.0) {
            error = "请输入大于 0 的最新价"
            return
        }
        val date = dateText.trim()
        if (!isValidDate(date)) {
            error = "报价日期格式应为 YYYY-MM-DD"
            return
        }
        error = null
        onSave(price, date)
    }

    AppDialog(
        title = "快捷更新最新价",
        subtitle = "$name · $assetKey · $currency",
        onDismiss = onDismiss,
        confirmText = "保存报价",
        onConfirm = { submitQuote() },
    ) {
        InfoBanner(
            text = if (currentPrice != null) {
                "当前最新价：${formatTrimMoney(currentPrice, currency)}${currentDate?.let { "（$it）" } ?: ""}"
            } else {
                "当前缺行情；保存后立即按「份额 × 最新价」计入市值。"
            },
            color = if (currentPrice == null) theme.warning else theme.primary,
        )
        LedgerTextField(
            value = priceText,
            onValueChange = { priceText = sanitizeDecimalInput(it); error = null },
            label = "最新价（$currency）",
            placeholder = "例如 12.5",
            keyboardType = KeyboardType.Decimal,
        )
        QuickDateField(value = dateText, onValueChange = { dateText = it; error = null }, label = "报价日期")
        error?.let { message -> InfoBanner(text = message, color = theme.expense) }
    }
}

private val FX_CODE_REGEX = Regex("^[A-Z]{3}$")

/** 汇率管理弹窗：编辑任意币种兑 CNY 的汇率（净资产卡右上角汇率图标入口）。 */
@Composable
fun FxRatesDialog(
    state: MainUiState,
    onDismiss: () -> Unit,
    onSaveFxRate: (String, Double, String) -> Unit,
    syncingMarket: Boolean = false,
    onRefreshFx: (() -> Unit)? = null,
) {
    val theme = LocalLedgerTheme.current
    var currencyInput by remember { mutableStateOf("USD") }
    var rateText by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf(LocalDate.now().toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    val code = currencyInput.trim().uppercase(Locale.ROOT)
    val currentRate = state.fxRates[code]
    val savedRates = remember(state.snapshot.fxRates) { state.snapshot.fxRates.sortedBy { it.currency.uppercase(Locale.ROOT) } }

    fun submitRate() {
        if (!FX_CODE_REGEX.matches(code)) {
            error = "币种代码应为 3 位字母，例如 USD"
            return
        }
        val rate = parseAmount(rateText)
        if (rate == null || rate <= 0.0) {
            error = "请输入大于 0 的兑 CNY 汇率"
            return
        }
        val date = dateText.trim()
        if (!isValidDate(date)) {
            error = "生效日期格式应为 YYYY-MM-DD"
            return
        }
        error = null
        onSaveFxRate(code, rate, date)
        onDismiss()
    }

    AppDialog(
        title = "管理汇率",
        subtitle = "支持一键联网更新（复用 Mac 端 Yahoo 数据源）或手动覆盖任意币种兑 CNY 汇率。",
        onDismiss = onDismiss,
        confirmText = "保存汇率",
        onConfirm = { submitRate() },
        maxHeight = 720.dp,
    ) {
        if (onRefreshFx != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SecondaryActionButton(
                    text = if (syncingMarket) "正在联网更新汇率…" else "联网更新全部汇率（Yahoo）",
                    onClick = { if (!syncingMarket) onRefreshFx() },
                    modifier = Modifier.weight(1f),
                )
                if (syncingMarket) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = theme.primary,
                    )
                }
            }
        }
        FieldLabel("常用币种快捷选择")
        ChipPicker(
            options = DefaultCatalog.currencies.map { it.code },
            selected = code,
            optionLabel = { option -> option },
            onSelect = { picked ->
                currencyInput = picked
                rateText = ""
                error = null
            },
        )
        LedgerTextField(
            value = currencyInput,
            onValueChange = { raw ->
                currencyInput = raw.uppercase(Locale.ROOT).filter { it in 'A'..'Z' }.take(6)
                error = null
            },
            label = "币种代码",
            placeholder = "例如 USD / HKD / JPY",
            supportingText = "任意 3 位字母代码均可保存",
        )
        InfoBanner(
            text = if (currentRate != null) {
                "当前生效：1 $code = ¥${formatRate(currentRate)}（内置参考或已保存值，保存后覆盖）"
            } else {
                "尚未设置 $code 的汇率，缺汇率时按 1:1 估算并提示。"
            },
            color = if (currentRate != null) theme.primary else theme.warning,
        )
        LedgerTextField(
            value = rateText,
            onValueChange = { rateText = sanitizeDecimalInput(it); error = null },
            label = "兑 CNY 汇率（1 $code = ? CNY）",
            placeholder = currentRate?.let { "当前 ${formatRate(it)}" } ?: "例如 7.2",
            keyboardType = KeyboardType.Decimal,
        )
        QuickDateField(value = dateText, onValueChange = { dateText = it; error = null }, label = "生效日期")
        error?.let { message -> InfoBanner(text = message, color = theme.expense) }
        Spacer(Modifier.height(2.dp))
        FieldLabel("已保存汇率（点击一行载入上方编辑）")
        if (savedRates.isEmpty()) {
            EmptyHint("尚未保存任何汇率，当前使用内置离线参考汇率。")
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                savedRates.forEach { rate ->
                    val shape = RoundedCornerShape(14.dp)
                    val rowCode = rate.currency.trim().uppercase(Locale.ROOT)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .clickable {
                                currencyInput = rowCode
                                rateText = plainNumber(rate.rateToCny)
                                dateText = rate.asOfDate
                                error = null
                            },
                        shape = shape,
                        color = if (rowCode == code) theme.barBg else theme.trackGray.copy(alpha = 0.42f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = rowCode,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = theme.primary,
                                modifier = Modifier.width(52.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "1 $rowCode = ¥${formatRate(rate.rateToCny)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = theme.inkPrimary,
                                )
                                Text(
                                    text = "${rate.asOfDate} · ${rate.source ?: "手动"}${if (rowCode == code) " · 正在编辑" else ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = theme.textMuted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
