@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.portfoliomanager.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountBalance
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.AssetMarket
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.Pool
import io.portfoliomanager.android.domain.PositionValuation
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme

private data class AccountEditorTarget(val account: Account?)

private data class HoldingEditorTarget(
    val existing: PositionValuation?,
    val asset: Asset?,
    val holding: Holding?,
)

private data class QuoteEditorTarget(
    val assetKey: String,
    val name: String,
    val currency: String,
    val currentPrice: Double?,
    val currentDate: String?,
)

/** 账户页：主题渐变净资产卡 + 资金/信用/投资分组 + 多市场证券持仓 + 主题色悬浮转账按钮。 */
@Composable
fun AccountsScreen(
    state: MainUiState,
    onSetDisplayCurrency: (String) -> Unit,
    onTogglePrivacy: () -> Unit,
    onSaveAccount: (Account) -> Unit,
    onDeleteAccount: (Long) -> Unit,
    onSaveHolding: (Asset, Holding, Quote?) -> Unit,
    onDeleteHolding: (String) -> Unit,
    onUpdateQuote: (String, Double, String) -> Unit,
    onSaveFxRate: (String, Double, String) -> Unit,
    onTransfer: (LedgerTransaction, (Boolean) -> Unit) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    var showCurrencyPicker by remember { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }
    var accountEditor by remember { mutableStateOf<AccountEditorTarget?>(null) }
    var holdingEditor by remember { mutableStateOf<HoldingEditorTarget?>(null) }
    var quoteEditor by remember { mutableStateOf<QuoteEditorTarget?>(null) }
    var showFxDialog by remember { mutableStateOf(false) }
    var showTransfer by remember { mutableStateOf(false) }
    var fundsExpanded by rememberSaveable { mutableStateOf(true) }
    var creditExpanded by rememberSaveable { mutableStateOf(true) }
    var investExpanded by rememberSaveable { mutableStateOf(true) }
    var marketFilterName by rememberSaveable { mutableStateOf<String?>(null) }
    val marketFilter: AssetMarket? = marketFilterName?.let { name -> AssetMarket.entries.firstOrNull { it.name == name } }

    val valuation = state.portfolioValuation
    val activeAccounts = state.activeAccounts
    val fundingAccounts = remember(activeAccounts) { activeAccounts.filter { it.type != AccountType.CREDIT } }
    val creditAccounts = remember(activeAccounts) { activeAccounts.filter { it.type == AccountType.CREDIT } }
    val balancesById = remember(state.accountBalances) {
        state.accountBalances.accounts.associateBy { it.account.id }
    }
    val fundingTotalCny = remember(fundingAccounts, balancesById) {
        fundingAccounts.sumOf { balancesById[it.id]?.balanceCny ?: 0.0 }
    }
    val creditDebtCny = remember(creditAccounts, balancesById) {
        creditAccounts.sumOf { balancesById[it.id]?.outstandingDebtCny ?: 0.0 }
    }
    val nextSortOrder = remember(state.snapshot.accounts) { (state.snapshot.accounts.maxOfOrNull { it.sortOrder } ?: 0) + 1 }
    val masked = state.privacyMasked

    val domesticValue = valuation.byPool[Pool.DOMESTIC]?.marketValueCny ?: 0.0
    val overseasValue = valuation.byPool[Pool.OVERSEAS]?.marketValueCny ?: 0.0
    val poolTotal = domesticValue + overseasValue
    val domesticShare = if (poolTotal > 0.0) domesticValue / poolTotal else 0.0
    val pnl = valuation.unrealizedPnlCny
    val costTotal = valuation.totalCostCny
    val pnlRatio = if (costTotal > 0.0) pnl / costTotal * 100.0 else null
    val filteredPositions = remember(valuation.positions, marketFilter) {
        valuation.positions.filter { marketFilter == null || it.market == marketFilter }
            .sortedByDescending { it.marketValueCny }
    }

    Box(modifier = Modifier.fillMaxSize().background(theme.pageBg)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "accounts-top") {
                Column(modifier = Modifier.statusBarsPadding()) {
                    LedgerTopBar(
                        modifier = Modifier.padding(horizontal = 0.dp),
                        left = {
                            Row(
                                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { showCurrencyPicker = true },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("所有", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = theme.primary)
                                Spacer(Modifier.width(2.dp))
                                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "切换展示币种", tint = theme.primary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(4.dp))
                                Pill(text = state.displayCurrency, color = theme.primary, background = theme.barBg)
                            }
                        },
                        center = {},
                        right = {
                            CircleIconButton(onClick = { showAddMenu = true }, size = 36.dp) {
                                Icon(Icons.Filled.Add, contentDescription = "添加账户或持仓", tint = theme.primary, modifier = Modifier.size(22.dp))
                            }
                        },
                    )
                }
            }

            item(key = "networth") {
                NetWorthHeroCard(
                    state = state,
                    masked = masked,
                    onTogglePrivacy = onTogglePrivacy,
                    onOpenFx = { showFxDialog = true },
                )
            }

            if (state.missingFxCurrencies.isNotEmpty()) {
                item(key = "accounts-fx-warning") {
                    InfoBanner(
                        text = "缺少汇率：${state.missingFxCurrencies.sorted().joinToString("、")}（按 1:1 估算，可在右上角汇率管理中设置）",
                        color = theme.expense,
                    )
                }
            }

            item(key = "funding-group") {
                SectionCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                    GroupHeader(
                        title = "资金账户",
                        trailing = "余额 ${if (masked) "****" else state.displayMoney(fundingTotalCny)}",
                        trailingColor = theme.primary,
                        expanded = fundsExpanded,
                        onToggle = { fundsExpanded = !fundsExpanded },
                    )
                    if (fundsExpanded && fundingAccounts.isEmpty()) {
                        EmptyHint("还没有资金账户，点击右上角 + 新建。")
                    }
                }
            }
            if (fundsExpanded && fundingAccounts.isNotEmpty()) {
                items(
                    items = fundingAccounts,
                    key = { account -> "funding-account-${account.id}" },
                    contentType = { "funding-account" },
                ) { account ->
                    SectionCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                        AccountRow(
                            account = account,
                            balance = balancesById[account.id],
                            masked = masked,
                            isCredit = false,
                            onClick = { accountEditor = AccountEditorTarget(account) },
                        )
                    }
                }
            }

            item(key = "credit-group") {
                SectionCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                    GroupHeader(
                        title = "信用账户",
                        trailing = "欠款 ${if (masked) "****" else state.displayMoney(creditDebtCny)}",
                        trailingColor = theme.expense,
                        expanded = creditExpanded,
                        onToggle = { creditExpanded = !creditExpanded },
                    )
                    if (creditExpanded && creditAccounts.isEmpty()) {
                        EmptyHint("还没有信用账户，点击右上角 + 新建信用卡。")
                    }
                }
            }
            if (creditExpanded && creditAccounts.isNotEmpty()) {
                items(
                    items = creditAccounts,
                    key = { account -> "credit-account-${account.id}" },
                    contentType = { "credit-account" },
                ) { account ->
                    SectionCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                        AccountRow(
                            account = account,
                            balance = balancesById[account.id],
                            masked = masked,
                            isCredit = true,
                            onClick = { accountEditor = AccountEditorTarget(account) },
                        )
                    }
                }
            }

            item(key = "invest-group") {
                SectionCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                    GroupHeader(
                        title = "投资",
                        trailing = if (masked) "****" else formatTrimMoney(valuation.totalMarketValueCny, "CNY"),
                        trailingColor = theme.primary,
                        expanded = investExpanded,
                        onToggle = { investExpanded = !investExpanded },
                        titleAccessory = {
                            AddHoldingButton(onClick = { holdingEditor = HoldingEditorTarget(null, null, null) })
                        },
                    )
                }
            }
            if (investExpanded) {
                item(key = "invest-summary") {
                    SectionCard {
                        // 汇总条：总成本 / 未实现资本利得（金额 + 百分比）
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("总成本", style = MaterialTheme.typography.labelSmall, color = theme.textMuted)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (masked) "****" else formatTrimMoney(costTotal, "CNY"),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = theme.inkPrimary,
                                )
                            }
                            Column(modifier = Modifier.weight(1.2f), horizontalAlignment = Alignment.End) {
                                Text("未实现资本利得", style = MaterialTheme.typography.labelSmall, color = theme.textMuted)
                                Spacer(Modifier.height(2.dp))
                                val pnlColor = if (pnl >= 0.0) theme.income else theme.expense
                                Text(
                                    text = if (masked) {
                                        "****"
                                    } else {
                                        buildString {
                                            append(formatTrimSignedMoney(pnl, "CNY"))
                                            if (pnlRatio != null) append("（${formatPercent(pnlRatio)}）")
                                        }
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = pnlColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        // 境内/境外资金池占比条
                        val shareText = if (poolTotal > 0.0) {
                            "境内 ${formatPercent(domesticShare * 100.0, 0, signed = false)} · 境外 ${formatPercent((1.0 - domesticShare) * 100.0, 0, signed = false)}"
                        } else {
                            "境内 0% · 境外 0%"
                        }
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("资金池占比", style = MaterialTheme.typography.labelSmall, color = theme.textMuted, modifier = Modifier.weight(1f))
                            Text(shareText, style = MaterialTheme.typography.labelSmall, color = theme.textMuted)
                        }
                        Spacer(Modifier.height(5.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(theme.trackGray),
                        ) {
                            if (poolTotal > 0.0 && domesticShare > 0.0) {
                                Box(modifier = Modifier.fillMaxWidth(domesticShare.toFloat()).height(8.dp).background(theme.primary))
                            }
                            if (poolTotal > 0.0 && domesticShare < 1.0) {
                                Box(modifier = Modifier.fillMaxWidth(1f).height(8.dp).background(theme.accent))
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            QuickChip(label = "全部", selected = marketFilter == null, onClick = { marketFilterName = null })
                            AssetMarket.entries.forEach { market ->
                                QuickChip(
                                    label = market.name,
                                    selected = marketFilter == market,
                                    onClick = { marketFilterName = market.name },
                                )
                            }
                        }
                    }
                }
                if (filteredPositions.isEmpty()) {
                    item(key = "invest-empty") {
                        SectionCard {
                            EmptyHint(if (marketFilter == null) "暂无证券持仓，点击「+ 持仓」录入。" else "该市场暂无持仓。")
                        }
                    }
                } else {
                    items(
                        items = filteredPositions,
                        key = { position -> "holding-${position.assetKey}" },
                        contentType = { "holding" },
                    ) { position ->
                        SectionCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                            HoldingRow(
                                position = position,
                                missingAsset = position.assetKey in valuation.missingAssetKeys,
                                masked = masked,
                                onClick = {
                                    holdingEditor = HoldingEditorTarget(
                                        existing = position,
                                        asset = state.assetsByKey[position.assetKey],
                                        holding = state.holdingsByKey[position.assetKey],
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        // 右下角主题强调色圆形悬浮转账按钮 ⇄
        Surface(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 18.dp, bottom = 18.dp)
                .size(58.dp)
                .clip(CircleShape)
                .clickable { showTransfer = true }
                .semantics {
                    role = Role.Button
                    contentDescription = "新建转账"
                },
            shape = CircleShape,
            color = theme.accent,
            contentColor = theme.accentInk,
            shadowElevation = 6.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                SwapArrowsGlyph(tint = theme.accentInk, size = 27.dp)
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

    if (showAddMenu) {
        AppDialog(
            title = "添加",
            subtitle = "选择新建资金/信用账户，或录入一只证券持仓。",
            onDismiss = { showAddMenu = false },
            onConfirm = null,
            dismissText = "关闭",
        ) {
            AddMenuRow(
                title = "新建资金 / 信用账户",
                subtitle = "微信钱包、支付宝、现金、储蓄卡、券商现金或信用卡",
                accent = theme.primary,
                glyph = CategoryGlyph.BANK_CARD,
            ) {
                showAddMenu = false
                accountEditor = AccountEditorTarget(null)
            }
            AddMenuRow(
                title = "新增证券持仓",
                subtitle = "支持 US / HK / CN / JP / SG 五市场，自动识别市场与资金池",
                accent = theme.income,
                glyph = CategoryGlyph.TREND_UP,
            ) {
                showAddMenu = false
                holdingEditor = HoldingEditorTarget(null, null, null)
            }
        }
    }

    accountEditor?.let { target ->
        AccountEditorDialog(
            existing = target.account,
            nextSortOrder = nextSortOrder,
            onDismiss = { accountEditor = null },
            onSave = { account ->
                onSaveAccount(account)
                accountEditor = null
            },
            onDelete = { account ->
                onDeleteAccount(account.id)
                accountEditor = null
            },
        )
    }

    holdingEditor?.let { target ->
        HoldingEditorDialog(
            existing = target.existing,
            asset = target.asset,
            holding = target.holding,
            onDismiss = { holdingEditor = null },
            onSave = { asset, holding, quote ->
                onSaveHolding(asset, holding, quote)
                holdingEditor = null
            },
            onDelete = { assetKey ->
                onDeleteHolding(assetKey)
                holdingEditor = null
            },
            onQuickUpdateQuote = {
                val position = target.existing
                if (position != null) {
                    holdingEditor = null
                    quoteEditor = QuoteEditorTarget(
                        assetKey = position.assetKey,
                        name = position.name,
                        currency = position.currency,
                        currentPrice = position.quotePrice,
                        currentDate = position.quoteDate,
                    )
                }
            },
        )
    }

    quoteEditor?.let { target ->
        QuoteEditorDialog(
            assetKey = target.assetKey,
            name = target.name,
            currency = target.currency,
            currentPrice = target.currentPrice,
            currentDate = target.currentDate,
            onDismiss = { quoteEditor = null },
            onSave = { price, date ->
                onUpdateQuote(target.assetKey, price, date)
                quoteEditor = null
            },
        )
    }

    if (showFxDialog) {
        FxRatesDialog(
            state = state,
            onDismiss = { showFxDialog = false },
            onSaveFxRate = onSaveFxRate,
        )
    }

    if (showTransfer) {
        TransferSheet(
            state = state,
            onDismiss = { showTransfer = false },
            onSave = onTransfer,
        )
    }
}

@Composable
private fun NetWorthHeroCard(
    state: MainUiState,
    masked: Boolean,
    onTogglePrivacy: () -> Unit,
    onOpenFx: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val summary = state.netWorthSummary
    val shape = RoundedCornerShape(22.dp)
    val assetsDisplay = state.convertFromCny(summary.totalAssetsCny)
    val debtDisplay = state.convertFromCny(summary.creditCardDebtCny)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(theme.heroStops))
            .border(1.dp, theme.hairline, shape),
    ) {
        // 底部 Canvas 半透明波浪装饰层
        androidx.compose.foundation.Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val wave1 = Path().apply {
                moveTo(0f, h * 0.66f)
                cubicTo(w * 0.18f, h * 0.56f, w * 0.30f, h * 0.78f, w * 0.50f, h * 0.72f)
                cubicTo(w * 0.68f, h * 0.66f, w * 0.80f, h * 0.52f, w, h * 0.64f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(wave1, theme.primary.copy(alpha = 0.08f))
            val wave2 = Path().apply {
                moveTo(0f, h * 0.80f)
                cubicTo(w * 0.22f, h * 0.70f, w * 0.36f, h * 0.90f, w * 0.58f, h * 0.82f)
                cubicTo(w * 0.74f, h * 0.76f, w * 0.86f, h * 0.70f, w, h * 0.78f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(wave2, theme.primary.copy(alpha = 0.06f))
        }
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CircleIconButton(
                    onClick = onTogglePrivacy,
                    size = 34.dp,
                    containerColor = theme.barBg,
                    contentColor = theme.primary,
                    contentDescription = if (masked) "显示金额" else "隐藏金额",
                ) {
                    EyeGlyph(open = !masked, tint = theme.primary, size = 18.dp)
                }
                Spacer(Modifier.weight(1f))
                Pill(text = state.displayCurrency, color = theme.primary, background = theme.barBg)
                Spacer(Modifier.weight(1f))
                CircleIconButton(
                    onClick = onOpenFx,
                    size = 34.dp,
                    containerColor = theme.barBg,
                    contentColor = theme.primary,
                    contentDescription = "汇率管理",
                ) {
                    SwapArrowsGlyph(tint = theme.primary, size = 18.dp)
                }
            }
            Spacer(Modifier.height(4.dp))
            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("净资产", style = MaterialTheme.typography.labelMedium, color = theme.textSecondary)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (masked) "****" else formatTrimMoney(summary.netWorthDisplay, state.displayCurrency),
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    color = theme.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = "tnum"),
                )
                if (state.displayCurrency != "CNY" && !masked) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "≈ ${formatTrimMoney(summary.netWorthCny, "CNY")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = theme.textMuted,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text("总资产", style = MaterialTheme.typography.labelSmall, color = theme.textSecondary)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (masked) "****" else formatTrimMoney(assetsDisplay, state.displayCurrency),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = theme.inkPrimary,
                    )
                }
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                    Text("总负债", style = MaterialTheme.typography.labelSmall, color = theme.textSecondary)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (masked) "****" else formatTrimMoney(debtDisplay, state.displayCurrency),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = theme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun AddHoldingButton(onClick: () -> Unit) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = theme.barBg,
        contentColor = theme.primary,
    ) {
        Text(
            text = "+ 持仓",
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun GroupHeader(
    title: String,
    trailing: String,
    trailingColor: Color,
    expanded: Boolean,
    onToggle: () -> Unit,
    titleAccessory: (@Composable () -> Unit)? = null,
) {
    val theme = LocalLedgerTheme.current
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = theme.inkPrimary,
        )
        if (titleAccessory != null) {
            Spacer(Modifier.width(8.dp))
            titleAccessory()
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = trailing,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = trailingColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
        )
        Spacer(Modifier.width(2.dp))
        Icon(
            imageVector = Icons.Filled.KeyboardArrowDown,
            contentDescription = if (expanded) "折叠" else "展开",
            tint = theme.textMuted,
            modifier = Modifier.size(20.dp).rotate(if (expanded) 180f else 0f),
        )
    }
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun AccountRow(
    account: Account,
    balance: AccountBalance?,
    masked: Boolean,
    isCredit: Boolean,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val localBalance = balance?.balance ?: account.initialBalance
    val debt = balance?.outstandingDebt ?: maxOf(0.0, -localBalance)
    val subtitle = buildString {
        append(accountTypeLabel(account.type))
        append(" · ")
        append(account.currency.uppercase())
        if (account.cardTail.isNotBlank()) append(" · ${account.cardTail}")
    }
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AccountIcon(account = account, size = 38.dp)
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = account.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!account.includeInAssets) {
                    Spacer(Modifier.width(6.dp))
                    Pill(text = "不计入总资产", color = theme.textMuted, background = theme.trackGray.copy(alpha = 0.6f))
                }
            }
            Spacer(Modifier.height(2.dp))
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
            if (masked) {
                Text("****", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = theme.inkPrimary)
            } else if (isCredit) {
                Text(
                    text = if (debt > 0.0) "-${formatTrimMoney(debt, account.currency)}" else formatTrimMoney(0.0, account.currency),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (debt > 0.0) theme.expense else theme.inkPrimary,
                    maxLines = 1,
                )
            } else {
                Text(
                    text = formatTrimMoney(localBalance, account.currency),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = theme.inkPrimary,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(2.dp))
            if (isCredit) {
                val limit = account.creditLimit
                Text(
                    text = when {
                        masked -> "额度 ****"
                        limit != null && limit > 0.0 -> "额度 ${formatTrimMoney(limit, account.currency)}"
                        else -> "未设额度"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = theme.textMuted,
                    maxLines = 1,
                )
            } else {
                val cnyText = balance?.balanceCny ?: 0.0
                if (account.currency.uppercase() != "CNY") {
                    Text(
                        text = "≈ ${formatTrimMoney(cnyText, "CNY")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = theme.textMuted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun HoldingRow(
    position: PositionValuation,
    missingAsset: Boolean,
    masked: Boolean,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val hasQuote = position.quotePrice != null
    val pnlRatio = if (position.costCny > 0.0) position.unrealizedPnlCny / position.costCny * 100.0 else null
    val pnlColor = if (position.unrealizedPnlCny >= 0.0) theme.income else theme.expense
    val marketTag = position.market?.name ?: "未识别"
    val poolTag = if (position.pool == Pool.DOMESTIC) "境内" else "境外"
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HoldingIcon(market = position.market, size = 40.dp)
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = position.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = theme.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = position.assetKey,
                    style = MaterialTheme.typography.labelSmall,
                    color = theme.primary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Pill(text = marketTag, color = theme.primary, background = theme.barBg)
                Pill(text = poolTag, color = theme.textMuted, background = theme.trackGray)
                if (missingAsset) Pill(text = "缺档案", color = theme.expense)
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = if (masked) "****" else formatTrimMoney(position.marketValueCny, "CNY"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = theme.inkPrimary,
                maxLines = 1,
            )
            Spacer(Modifier.height(2.dp))
            if (!hasQuote) {
                Text("缺行情", style = MaterialTheme.typography.labelSmall, color = theme.expense, fontWeight = FontWeight.SemiBold)
            } else if (masked) {
                Text("****", style = MaterialTheme.typography.labelSmall, color = theme.textMuted)
            } else {
                Text(
                    text = pnlRatio?.let { formatPercent(it) } ?: "--",
                    style = MaterialTheme.typography.labelSmall,
                    color = pnlColor,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun AddMenuRow(
    title: String,
    subtitle: String,
    accent: Color,
    glyph: CategoryGlyph,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = theme.trackGray.copy(alpha = 0.65f),
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CategoryIcon(iconKey = glyph.name, accentColor = accent, size = 40.dp, glyph = glyph)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = theme.inkPrimary)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = theme.textMuted)
            }
        }
    }
}
