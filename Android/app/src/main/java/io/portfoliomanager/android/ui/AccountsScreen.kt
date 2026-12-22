@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.portfoliomanager.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.portfoliomanager.android.data.market.AssetLookupResult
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
import io.portfoliomanager.android.ui.theme.LedgerDimens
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

/** 账户页：极简顶栏 + 深靛紫渐变净资产主卡 + 一体化可折叠白底分组卡片 + 黄色悬浮转账球。 */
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
    onLookupAsset: (String, (Result<AssetLookupResult>) -> Unit) -> Unit = { _, cb ->
        cb(Result.failure(UnsupportedOperationException("当前环境未启用联网查询")))
    },
    onRefreshMarket: () -> Unit = {},
    onSaveFxRate: (String, Double, String) -> Unit,
    onRefreshFx: () -> Unit = {},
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
    var creditExpanded by rememberSaveable { mutableStateOf(false) }
    var investExpanded by rememberSaveable { mutableStateOf(false) }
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
            contentPadding = PaddingValues(
                start = LedgerDimens.ScreenHorizontalPadding,
                end = LedgerDimens.ScreenHorizontalPadding,
                bottom = LedgerDimens.AccountsScrollBottomClearance,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "accounts-top") {
                Column(modifier = Modifier.statusBarsPadding()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { showCurrencyPicker = true }
                                .padding(horizontal = 2.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "所有",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = theme.primary,
                            )
                            Spacer(Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = "切换展示币种",
                                tint = theme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            if (state.displayCurrency != "CNY") {
                                Spacer(Modifier.width(5.dp))
                                Pill(text = state.displayCurrency, color = theme.primary, background = theme.barBg)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        CircleIconButton(
                            onClick = { showAddMenu = true },
                            size = 34.dp,
                            containerColor = theme.barBg,
                            contentColor = theme.primary,
                            contentDescription = "添加账户或持仓",
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = "添加账户或持仓",
                                tint = theme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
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
                        text = "缺少汇率：${state.missingFxCurrencies.sorted().joinToString("、")}（按 1:1 估算，可点击主卡右上角更新汇率）",
                        color = theme.expense,
                    )
                }
            }

            // 1. 资金账户（折叠态紧凑单行白卡；展开态一体化白底大卡片 + 内缩极细分割线）
            item(key = "funding-group") {
                CollapsibleAccountGroupCard(
                    title = "资金账户",
                    summaryPrefix = "余额 ",
                    summaryAmount = if (masked) "****" else state.displayMoney(fundingTotalCny),
                    summaryColor = theme.inkPrimary,
                    expanded = fundsExpanded,
                    onToggle = { fundsExpanded = !fundsExpanded },
                ) {
                    if (fundingAccounts.isEmpty()) {
                        EmptyHint("还没有资金账户，点击右上角 + 新建。")
                    } else {
                        fundingAccounts.forEachIndexed { index, account ->
                            if (index > 0) InsetRowDivider()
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
            }

            // 2. 信用账户（欠款语义珊瑚红）
            item(key = "credit-group") {
                CollapsibleAccountGroupCard(
                    title = "信用账户",
                    summaryPrefix = "欠款 ",
                    summaryAmount = if (masked) "****" else state.displayMoney(creditDebtCny),
                    summaryColor = theme.expense,
                    expanded = creditExpanded,
                    onToggle = { creditExpanded = !creditExpanded },
                ) {
                    if (creditAccounts.isEmpty()) {
                        EmptyHint("还没有信用账户，点击右上角 + 新建信用卡。")
                    } else {
                        creditAccounts.forEachIndexed { index, account ->
                            if (index > 0) InsetRowDivider()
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
            }

            // 3. 投资（一体化白底大卡片：含联网刷新行情、总成本/未实现利得、市场过滤与持仓明细）
            item(key = "invest-group") {
                CollapsibleAccountGroupCard(
                    title = "投资",
                    summaryPrefix = "",
                    summaryAmount = if (masked) "****" else state.displayMoney(valuation.totalMarketValueCny),
                    summaryColor = theme.inkPrimary,
                    expanded = investExpanded,
                    onToggle = { investExpanded = !investExpanded },
                ) {
                    // 汇总指标与快捷操作区（紧贴顶部，高密度）
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("总成本", style = MaterialTheme.typography.labelSmall, color = theme.textMuted)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (masked) "****" else formatTrimMoney(costTotal, "CNY"),
                                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Bold,
                                    color = theme.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Column(modifier = Modifier.weight(1.25f), horizontalAlignment = Alignment.End) {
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
                                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Bold,
                                    color = pnlColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        val shareText = if (poolTotal > 0.0) {
                            "境内 ${formatPercent(domesticShare * 100.0, 0, signed = false)} · 境外 ${formatPercent((1.0 - domesticShare) * 100.0, 0, signed = false)}"
                        } else {
                            "境内 0% · 境外 0%"
                        }
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("资金池占比", style = MaterialTheme.typography.labelSmall, color = theme.textMuted, modifier = Modifier.weight(1f))
                            Text(shareText, style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = theme.textMuted)
                        }
                        Spacer(Modifier.height(5.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(theme.trackGray),
                        ) {
                            if (poolTotal > 0.0 && domesticShare > 0.0) {
                                Box(modifier = Modifier.fillMaxWidth(domesticShare.toFloat()).height(6.dp).background(theme.primary))
                            }
                            if (poolTotal > 0.0 && domesticShare < 1.0) {
                                Box(modifier = Modifier.fillMaxWidth(1f).height(6.dp).background(theme.accent))
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        // 市场筛选芯片单独成行：6 个选项在常见移动宽度下完整展示不截断
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CompactFilterChip(label = "全部", selected = marketFilter == null) { marketFilterName = null }
                            AssetMarket.entries.forEach { market ->
                                CompactFilterChip(
                                    label = market.name,
                                    selected = marketFilter == market,
                                ) { marketFilterName = market.name }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Spacer(Modifier.weight(1f))
                            RefreshMarketButton(
                                syncing = state.syncingMarket,
                                onClick = onRefreshMarket,
                            )
                            AddHoldingButton(onClick = { holdingEditor = HoldingEditorTarget(null, null, null) })
                        }
                    }

                    FullRowDivider()

                    if (filteredPositions.isEmpty()) {
                        EmptyHint(
                            if (marketFilter == null) "暂无证券持仓，点击「+ 持仓」录入并自动获取行情。" else "该市场暂无持仓。",
                        )
                    } else {
                        filteredPositions.forEachIndexed { index, position ->
                            if (index > 0) InsetRowDivider()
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

            item(key = "accounts-disclaimer") {
                Text(
                    text = "数据有延迟，且数据仅供参考，不作投资使用",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = theme.textMuted.copy(alpha = 0.78f),
                    textAlign = TextAlign.Center,
                )
            }
        }

        // 右下角黄色圆形转账悬浮球 ⇄：严格定位于悬浮毛玻璃底栏正上方，绝不重叠遮挡
        Surface(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 18.dp, bottom = LedgerDimens.TransferFabBottomOffset)
                .size(LedgerDimens.TransferFabSize)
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
                SwapArrowsGlyph(tint = theme.accentInk, size = 25.dp)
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
                subtitle = "支持 US / HK / CN / JP / SG 五市场，复用 Mac 端行情自动更新",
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
            onLookupAsset = onLookupAsset,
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
            syncingMarket = state.syncingMarket,
            onDismiss = { showFxDialog = false },
            onSaveFxRate = onSaveFxRate,
            onRefreshFx = onRefreshFx,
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

/** 深靛紫渐变净资产主卡：左显隐眼标 / 中净资产标题 / 右趋势标，居中大号白色金额，底栏总资产/总负债双列上下排布。 */
@Composable
private fun NetWorthHeroCard(
    state: MainUiState,
    masked: Boolean,
    onTogglePrivacy: () -> Unit,
    onOpenFx: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val summary = state.netWorthSummary
    val shape = RoundedCornerShape(LedgerDimens.HeroCardRadius)
    val assetsDisplay = state.convertFromCny(summary.totalAssetsCny)
    val debtDisplay = state.convertFromCny(summary.creditCardDebtCny)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(theme.netWorthHeroStops)),
    ) {
        // 极浅柔光层次：右上轻径向高光 + 底部微妙弧光，保持中央金额区域完全纯净
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.09f), Color.Transparent),
                    center = Offset(w * 0.90f, h * 0.14f),
                    radius = w * 0.62f,
                ),
            )
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.045f)),
                    startY = h * 0.62f,
                    endY = h,
                ),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircleIconButton(
                    onClick = onTogglePrivacy,
                    size = 32.dp,
                    containerColor = theme.heroBadgeBg,
                    contentColor = theme.heroOnSurface,
                    contentDescription = if (masked) "显示金额" else "隐藏金额",
                ) {
                    EyeGlyph(open = !masked, tint = theme.heroOnSurface, size = 17.dp)
                }
                Text(
                    text = "净资产",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = theme.heroOnSurface.copy(alpha = 0.92f),
                    textAlign = TextAlign.Center,
                )
                CircleIconButton(
                    onClick = onOpenFx,
                    size = 32.dp,
                    containerColor = theme.heroBadgeBg,
                    contentColor = theme.heroOnSurface,
                    contentDescription = "汇率与折算管理",
                ) {
                    TrendLineGlyph(tint = theme.heroOnSurface, size = 17.dp)
                }
            }
            Spacer(Modifier.height(6.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = if (masked) "****" else formatTrimMoney(summary.netWorthDisplay, state.displayCurrency),
                    fontSize = 33.sp,
                    lineHeight = 38.sp,
                    fontWeight = FontWeight.Bold,
                    color = theme.heroOnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = "tnum"),
                )
                if (state.displayCurrency != "CNY" && !masked) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "≈ ${formatTrimMoney(summary.netWorthCny, "CNY")}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = theme.heroOnSurfaceMuted,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeroBottomMetric(
                    label = "总资产",
                    value = if (masked) "****" else formatTrimMoney(assetsDisplay, state.displayCurrency),
                    modifier = Modifier.weight(1f),
                )
                HeroBottomMetric(
                    label = "总负债",
                    value = if (masked) "****" else formatTrimMoney(debtDisplay, state.displayCurrency),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun HeroBottomMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val theme = LocalLedgerTheme.current
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = theme.heroOnSurfaceMuted,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = theme.heroOnSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 一体化可折叠白底分组卡片：
 * - 折叠态：紧凑单行白卡（左靛紫标题，右语义色汇总金额与平滑旋转箭头）；
 * - 展开态：合并为一体化白底大卡片，内部由调用方填充高密度行与内缩极细分割线。
 */
@Composable
private fun CollapsibleAccountGroupCard(
    title: String,
    summaryPrefix: String,
    summaryAmount: String,
    summaryColor: Color,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "group_arrow_rotation",
    )
    val container = if (theme.isDark) theme.surfaceElevated else theme.surface
    val border = if (theme.isDark) {
        BorderStroke(1.dp, theme.hairline.copy(alpha = 0.78f))
    } else {
        BorderStroke(1.dp, theme.hairline)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LedgerDimens.CardRadius),
        color = container,
        contentColor = theme.inkPrimary,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = theme.primary,
                    maxLines = 1,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "$summaryPrefix$summaryAmount",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = summaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (expanded) "折叠" else "展开",
                    tint = theme.primary.copy(alpha = 0.72f),
                    modifier = Modifier
                        .size(19.dp)
                        .rotate(arrowRotation),
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(animationSpec = tween(200)) + fadeIn(animationSpec = tween(160)),
                exit = shrinkVertically(animationSpec = tween(180)) + fadeOut(animationSpec = tween(140)),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    FullRowDivider()
                    content()
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

@Composable
private fun FullRowDivider() {
    val theme = LocalLedgerTheme.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(LedgerDimens.DividerThickness)
            .background(theme.insetDivider),
    )
}

@Composable
private fun InsetRowDivider() {
    val theme = LocalLedgerTheme.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = LedgerDimens.RowDividerInset, end = 16.dp)
            .height(LedgerDimens.DividerThickness)
            .background(theme.insetDivider),
    )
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
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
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
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/** 轻量极简内联标签（用于「不计入总资产」等次要标识，降低视觉重量）。 */
@Composable
private fun SubtleInlineTag(text: String) {
    val theme = LocalLedgerTheme.current
    Surface(
        shape = RoundedCornerShape(50),
        color = theme.subtleTagBg,
        contentColor = theme.textMuted,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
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
        if (account.cardTail.isNotBlank()) {
            append(account.cardTail)
            append(" · ")
        }
        append(accountTypeLabel(account.type))
        if (account.currency.uppercase() != "CNY") {
            append(" · ")
            append(account.currency.uppercase())
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AccountIcon(account = account, size = LedgerDimens.RowIconSize)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = account.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!account.includeInAssets) {
                    Spacer(Modifier.width(6.dp))
                    SubtleInlineTag("不计入总资产")
                }
            }
            Spacer(Modifier.height(1.5.dp))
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
                Text(
                    text = "****",
                    style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.inkPrimary,
                    maxLines = 1,
                )
            } else if (isCredit) {
                Text(
                    text = if (debt > 0.0) "-${formatTrimMoney(debt, account.currency)}" else formatTrimMoney(0.0, account.currency),
                    style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (debt > 0.0) theme.expense else theme.inkPrimary,
                    maxLines = 1,
                )
            } else {
                Text(
                    text = formatTrimMoney(localBalance, account.currency),
                    style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.inkPrimary,
                    maxLines = 1,
                )
            }
            if (isCredit) {
                val limit = account.creditLimit
                Spacer(Modifier.height(1.5.dp))
                Text(
                    text = when {
                        masked -> "额度 ****"
                        limit != null && limit > 0.0 -> "额度 ${formatTrimMoney(limit, account.currency)}"
                        else -> "未设额度"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = theme.textMuted,
                    maxLines = 1,
                )
            } else if (account.currency.uppercase() != "CNY") {
                val cnyText = balance?.balanceCny ?: 0.0
                Spacer(Modifier.height(1.5.dp))
                Text(
                    text = if (masked) "≈ ****" else "≈ ${formatTrimMoney(cnyText, "CNY")}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = theme.textMuted,
                    maxLines = 1,
                )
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
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HoldingIcon(market = position.market, size = LedgerDimens.RowIconSize)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = position.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontSize = 15.sp,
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
                text = if (masked) "****" else formatTrimMoney(position.marketValueCny, "CNY"),
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                fontSize = 15.sp,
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
private fun AddMenuRow(
    title: String,
    subtitle: String,
    accent: Color,
    glyph: CategoryGlyph,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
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
