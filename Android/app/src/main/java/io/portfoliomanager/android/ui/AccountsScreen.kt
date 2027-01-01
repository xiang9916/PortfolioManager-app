@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.portfoliomanager.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.portfoliomanager.android.data.market.AssetLookupResult
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.AssetMarket
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.PositionValuation
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.domain.StrategyGroup
import io.portfoliomanager.android.ui.theme.LedgerDimens
import io.portfoliomanager.android.ui.theme.LocalLedgerSpacing
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme

private data class AccountEditorTarget(
    val account: Account?,
    val defaultType: AccountType = AccountType.CASH,
)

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

/** 账户页：极简顶栏 + 深靛紫渐变净资产主卡 + 模块化投资/资金/信用/往来分组卡片 + 悬浮转账球。 */
@Composable
fun AccountsScreen(
    state: MainUiState,
    listState: LazyListState = rememberLazyListState(),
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
    onReorderAccounts: (List<Long>) -> Unit = {},
    onReorderAssets: (List<String>) -> Unit = {},
    onSaveStrategyGroup: (StrategyGroup) -> Unit = {},
    onDeleteStrategyGroup: (String) -> Unit = {},
    onReorderStrategyGroups: (List<String>) -> Unit = {},
    onAssignAssetsToStrategyGroup: (List<String>, String) -> Unit = { _, _ -> },
    onOpenDailyNavHistory: () -> Unit = {},
    onMoveAssetToStrategyGroup: (String, String, List<String>) -> Unit = { _, _, _ -> },
    onDeleteTransaction: (Long) -> Unit = {},
    onEditTransaction: (LedgerTransaction) -> Unit = {},
) {
    val theme = LocalLedgerTheme.current
    val spacing = LocalLedgerSpacing.current
    var showCurrencyPicker by remember { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }
    var accountEditor by remember { mutableStateOf<AccountEditorTarget?>(null) }
    var holdingEditor by remember { mutableStateOf<HoldingEditorTarget?>(null) }
    var quoteEditor by remember { mutableStateOf<QuoteEditorTarget?>(null) }
    var showFxDialog by remember { mutableStateOf(false) }
    var showTransfer by remember { mutableStateOf(false) }
    var editingTransfer by remember { mutableStateOf<LedgerTransaction?>(null) }
    var showTransferHistory by remember { mutableStateOf(false) }
    var historyAccountId by remember { mutableStateOf<Long?>(null) }
    var showGroupManager by remember { mutableStateOf(false) }
    var showStrategyAssign by remember { mutableStateOf(false) }
    var showCreateStrategyGroup by remember { mutableStateOf(false) }

    var investExpanded by rememberSaveable { mutableStateOf(true) }
    var fundsExpanded by rememberSaveable { mutableStateOf(true) }
    var creditExpanded by rememberSaveable { mutableStateOf(false) }
    var receivableExpanded by rememberSaveable { mutableStateOf(false) }
    var payableExpanded by rememberSaveable { mutableStateOf(false) }
    var investViewModeName by rememberSaveable { mutableStateOf(InvestViewMode.BY_STRATEGY.name) }
    val investViewMode = InvestViewMode.entries.firstOrNull { it.name == investViewModeName } ?: InvestViewMode.BY_STRATEGY
    var marketFilterName by rememberSaveable { mutableStateOf<String?>(null) }
    val marketFilter: AssetMarket? = marketFilterName?.let { name -> AssetMarket.entries.firstOrNull { it.name == name } }
    val collapsedStrategyGroups = remember { mutableStateMapOf<String, Boolean>() }

    val valuation = state.portfolioValuation
    val activeAccounts = state.activeAccounts
    val fundingAccounts = remember(activeAccounts) {
        activeAccounts.filter {
            it.type != AccountType.CREDIT && it.type != AccountType.RECEIVABLE && it.type != AccountType.PAYABLE
        }
    }
    val creditAccounts = remember(activeAccounts) { activeAccounts.filter { it.type == AccountType.CREDIT } }
    val receivableAccounts = remember(activeAccounts) { activeAccounts.filter { it.type == AccountType.RECEIVABLE } }
    val payableAccounts = remember(activeAccounts) { activeAccounts.filter { it.type == AccountType.PAYABLE } }
    val balancesById = remember(state.accountBalances) {
        state.accountBalances.accounts.associateBy { it.account.id }
    }
    val fundingTotalCny = remember(fundingAccounts, balancesById) {
        fundingAccounts.sumOf { balancesById[it.id]?.balanceCny ?: 0.0 }
    }
    val creditDebtCny = remember(creditAccounts, balancesById) {
        creditAccounts.sumOf { balancesById[it.id]?.outstandingDebtCny ?: 0.0 }
    }
    val receivableTotalCny = remember(receivableAccounts, balancesById) {
        receivableAccounts.sumOf { balancesById[it.id]?.balanceCny ?: 0.0 }
    }
    val payableDebtCny = remember(payableAccounts, balancesById) {
        payableAccounts.sumOf { balancesById[it.id]?.outstandingDebtCny ?: 0.0 }
    }
    val nextSortOrder = remember(state.snapshot.accounts) { (state.snapshot.accounts.maxOfOrNull { it.sortOrder } ?: 0) + 1 }
    val masked = state.privacyMasked

    val strategyGroups = remember(state.strategyGroups) {
        if (state.strategyGroups.isEmpty()) {
            listOf(StrategyGroup.defaultGroup())
        } else {
            state.strategyGroups.sortedWith(compareBy<StrategyGroup> { it.isDefault }.thenBy { it.sortOrder }.thenBy { it.name })
        }
    }
    val sortedPositions = remember(valuation.positions) {
        valuation.positions.sortedWith(compareBy<PositionValuation> { it.sortOrder }.thenByDescending { it.marketValueCny })
    }
    val assetCountByGroup = remember(sortedPositions) {
        sortedPositions.groupingBy { it.strategyGroupId.ifBlank { StrategyGroup.DEFAULT_ID } }.eachCount()
    }
    val filteredPositions = remember(sortedPositions, marketFilter) {
        sortedPositions.filter { marketFilter == null || it.market == marketFilter }
    }

    fun persistModuleAccountOrder(moduleIds: List<Long>, moduleTypePredicate: (Account) -> Boolean) {
        val reordered = buildList {
            var inserted = false
            activeAccounts.forEach { acc ->
                if (moduleTypePredicate(acc)) {
                    if (!inserted) {
                        addAll(moduleIds)
                        inserted = true
                    }
                } else {
                    add(acc.id)
                }
            }
            if (!inserted) addAll(moduleIds)
        }
        if (reordered.isNotEmpty() && moduleIds.isNotEmpty()) {
            onReorderAccounts(reordered)
        }
    }

    fun persistGroupAssetOrder(groupKeys: List<String>) {
        val movedSet = groupKeys.toSet()
        val merged = buildList {
            var inserted = false
            sortedPositions.forEach { pos ->
                if (pos.assetKey in movedSet) {
                    if (!inserted) {
                        addAll(groupKeys)
                        inserted = true
                    }
                } else {
                    add(pos.assetKey)
                }
            }
            if (!inserted) addAll(groupKeys)
        }
        if (merged.isNotEmpty()) onReorderAssets(merged)
    }

    Box(modifier = Modifier.fillMaxSize().background(theme.pageBg)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = spacing.screenHorizontal,
                end = spacing.screenHorizontal,
                bottom = LedgerDimens.AccountsScrollBottomClearance,
            ),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
        ) {
            item(key = "accounts-top") {
                Column(modifier = Modifier.statusBarsPadding()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "账户",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = theme.inkPrimary,
                            )
                            CurrencyBadgePill(
                                currencyCode = state.displayCurrency,
                                onClick = { showCurrencyPicker = true },
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { showTransfer = true }
                                    .semantics {
                                        role = Role.Button
                                        contentDescription = "新建转账"
                                    },
                                shape = RoundedCornerShape(50),
                                color = theme.surface,
                                border = BorderStroke(1.dp, theme.hairline),
                                shadowElevation = 0.dp,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    SwapArrowsGlyph(tint = theme.primary, size = 15.dp)
                                    Text(
                                        text = "转账",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = theme.inkPrimary,
                                        maxLines = 1,
                                    )
                                }
                            }
                            CircleIconButton(
                                onClick = { showAddMenu = true },
                                size = spacing.minTouchTarget,
                                containerColor = theme.primary,
                                contentColor = theme.heroOnSurface,
                                contentDescription = "添加账户或持仓",
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = "添加账户或持仓",
                                    tint = theme.heroOnSurface,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "networth") {
                NetWorthHeroCard(
                    state = state,
                    masked = masked,
                    onTogglePrivacy = onTogglePrivacy,
                    onOpenDailyNavHistory = onOpenDailyNavHistory,
                )
            }

            item(key = "transfer-history-entry") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { showTransferHistory = true },
                    shape = RoundedCornerShape(16.dp),
                    color = theme.surface,
                    border = BorderStroke(1.dp, theme.hairline),
                    shadowElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(theme.barBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            SwapArrowsGlyph(tint = theme.primary, size = 18.dp)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "转账记录",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = theme.inkPrimary,
                            )
                            Text(
                                text = "共 ${state.globalTransfers.size} 笔全局账户间转账 · 点击查看/编辑",
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "${state.globalTransfers.size} 笔",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = theme.primary,
                        )
                    }
                }
            }

            if (state.missingFxCurrencies.isNotEmpty()) {
                item(key = "accounts-fx-warning") {
                    InfoBanner(
                        text = "缺少汇率：${state.missingFxCurrencies.sorted().joinToString("、")}（按 1:1 估算，点此更新汇率）",
                        color = theme.expense,
                        onClick = { showFxDialog = true },
                    )
                }
            }

            item(key = "invest-group") {
                AccountsInvestCard(
                    state = state,
                    masked = masked,
                    expanded = investExpanded,
                    onToggleExpanded = { investExpanded = !investExpanded },
                    investViewMode = investViewMode,
                    onChangeViewMode = { investViewModeName = it.name },
                    marketFilter = marketFilter,
                    onChangeMarketFilter = { marketFilterName = it?.name },
                    strategyGroups = strategyGroups,
                    sortedPositions = sortedPositions,
                    filteredPositions = filteredPositions,
                    assetCountByGroup = assetCountByGroup,
                    collapsedStrategyGroups = collapsedStrategyGroups,
                    onOpenGroupManager = { showGroupManager = true },
                    onOpenStrategyAssign = { showStrategyAssign = true },
                    onOpenCreateStrategyGroup = { showCreateStrategyGroup = true },
                    onRefreshMarket = onRefreshMarket,
                    onAddHolding = { holdingEditor = HoldingEditorTarget(null, null, null) },
                    onClickPosition = { position ->
                        holdingEditor = HoldingEditorTarget(
                            existing = position,
                            asset = state.assetsByKey[position.assetKey],
                            holding = state.holdingsByKey[position.assetKey],
                        )
                    },
                    onReorderGroupPositions = { keys -> persistGroupAssetOrder(keys) },
                    onReorderAllPositions = onReorderAssets,
                    onMoveAssetToStrategyGroup = onMoveAssetToStrategyGroup,
                )
            }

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
                        ReorderableAccountList(
                            accounts = fundingAccounts,
                            balancesById = balancesById,
                            masked = masked,
                            isLiability = false,
                            onClickAccount = { account -> historyAccountId = account.id },
                            onReorder = { ids ->
                                persistModuleAccountOrder(ids) {
                                    it.type != AccountType.CREDIT && it.type != AccountType.RECEIVABLE && it.type != AccountType.PAYABLE
                                }
                            },
                        )
                    }
                }
            }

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
                        ReorderableAccountList(
                            accounts = creditAccounts,
                            balancesById = balancesById,
                            masked = masked,
                            isLiability = true,
                            onClickAccount = { account -> historyAccountId = account.id },
                            onReorder = { ids ->
                                persistModuleAccountOrder(ids) { it.type == AccountType.CREDIT }
                            },
                        )
                    }
                }
            }

            item(key = "receivable-group") {
                CollapsibleAccountGroupCard(
                    title = "应收",
                    summaryPrefix = "应收 ",
                    summaryAmount = if (masked) "****" else state.displayMoney(receivableTotalCny),
                    summaryColor = theme.inkPrimary,
                    expanded = receivableExpanded,
                    onToggle = { receivableExpanded = !receivableExpanded },
                ) {
                    if (receivableAccounts.isEmpty()) {
                        EmptyHint("还没有应收账户，点击右上角 + 新建应收（如借出/报销）。")
                    } else {
                        ReorderableAccountList(
                            accounts = receivableAccounts,
                            balancesById = balancesById,
                            masked = masked,
                            isLiability = false,
                            onClickAccount = { account -> historyAccountId = account.id },
                            onReorder = { ids ->
                                persistModuleAccountOrder(ids) { it.type == AccountType.RECEIVABLE }
                            },
                        )
                    }
                }
            }

            item(key = "payable-group") {
                CollapsibleAccountGroupCard(
                    title = "应付",
                    summaryPrefix = "应付 ",
                    summaryAmount = if (masked) "****" else state.displayMoney(payableDebtCny),
                    summaryColor = theme.expense,
                    expanded = payableExpanded,
                    onToggle = { payableExpanded = !payableExpanded },
                ) {
                    if (payableAccounts.isEmpty()) {
                        EmptyHint("还没有应付账户，点击右上角 + 新建应付（如借款/待付款）。")
                    } else {
                        ReorderableAccountList(
                            accounts = payableAccounts,
                            balancesById = balancesById,
                            masked = masked,
                            isLiability = true,
                            onClickAccount = { account -> historyAccountId = account.id },
                            onReorder = { ids ->
                                persistModuleAccountOrder(ids) { it.type == AccountType.PAYABLE }
                            },
                        )
                    }
                }
            }

            item(key = "accounts-disclaimer") {
                Text(
                    text = "长按列表条目可拖动排序 · 数据仅供参考，不作投资使用",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = theme.textMuted.copy(alpha = 0.78f),
                    textAlign = TextAlign.Center,
                )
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
            onManageFxRates = {
                showCurrencyPicker = false
                showFxDialog = true
            },
        )
    }

    if (showAddMenu) {
        AppDialog(
            title = "添加",
            subtitle = "选择新建资金/信用/应收/应付账户，或录入一只证券持仓。",
            onDismiss = { showAddMenu = false },
            onConfirm = null,
            dismissText = "关闭",
        ) {
            AddMenuRow(
                title = "新增证券持仓",
                subtitle = "支持 US / HK / CN / JP / SG 五市场，复用 Mac 端行情自动更新",
                accent = theme.income,
                glyph = CategoryGlyph.TREND_UP,
            ) {
                showAddMenu = false
                holdingEditor = HoldingEditorTarget(null, null, null)
            }
            AddMenuRow(
                title = "新建资金 / 信用账户",
                subtitle = "微信钱包、支付宝、现金、储蓄卡、券商现金或信用卡",
                accent = theme.primary,
                glyph = CategoryGlyph.BANK_CARD,
            ) {
                showAddMenu = false
                accountEditor = AccountEditorTarget(null, AccountType.CASH)
            }
            AddMenuRow(
                title = "新建应收账户",
                subtitle = "借出款项、待报销费用等（默认计入总资产）",
                accent = theme.income,
                glyph = CategoryGlyph.MONEY_BAG,
            ) {
                showAddMenu = false
                accountEditor = AccountEditorTarget(null, AccountType.RECEIVABLE)
            }
            AddMenuRow(
                title = "新建应付账户",
                subtitle = "朋友借款、待付账款等（默认计入总负债）",
                accent = theme.expense,
                glyph = CategoryGlyph.CREDIT_CARD,
            ) {
                showAddMenu = false
                accountEditor = AccountEditorTarget(null, AccountType.PAYABLE)
            }
        }
    }

    accountEditor?.let { target ->
        AccountEditorDialog(
            existing = target.account,
            nextSortOrder = nextSortOrder,
            defaultType = target.defaultType,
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
            strategyGroups = strategyGroups,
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

    editingTransfer?.let { tx ->
        TransferSheet(
            state = state,
            existing = tx,
            onDismiss = { editingTransfer = null },
            onSave = onTransfer,
            onDelete = { target ->
                onDeleteTransaction(target.id)
                editingTransfer = null
            },
        )
    }

    if (showTransferHistory) {
        TransferHistorySheet(
            state = state,
            onDismiss = { showTransferHistory = false },
            onEditTransfer = { tx ->
                showTransferHistory = false
                editingTransfer = tx
            },
            onDeleteTransfer = { tx -> onDeleteTransaction(tx.id) },
        )
    }

    historyAccountId?.let { accountId ->
        val account = state.activeAccounts.firstOrNull { it.id == accountId }
            ?: state.snapshot.accounts.firstOrNull { it.id == accountId }
        if (account != null) {
            AccountFlowHistorySheet(
                state = state,
                account = account,
                onDismiss = { historyAccountId = null },
                onEditAccount = {
                    historyAccountId = null
                    accountEditor = AccountEditorTarget(account)
                },
                onEditTransaction = { tx ->
                    historyAccountId = null
                    onEditTransaction(tx)
                },
                onEditTransfer = { tx ->
                    historyAccountId = null
                    editingTransfer = tx
                },
            )
        }
    }

    if (showGroupManager) {
        StrategyGroupManagerDialog(
            groups = strategyGroups,
            assetCountByGroup = assetCountByGroup,
            onDismiss = { showGroupManager = false },
            onSaveGroup = onSaveStrategyGroup,
            onDeleteGroup = onDeleteStrategyGroup,
            onReorderGroups = onReorderStrategyGroups,
        )
    }

    if (showStrategyAssign) {
        StrategyAssignDialog(
            positions = sortedPositions,
            groups = strategyGroups,
            onDismiss = { showStrategyAssign = false },
            onApply = { changesByGroup ->
                changesByGroup.forEach { (groupId, keys) ->
                    onAssignAssetsToStrategyGroup(keys, groupId)
                }
                showStrategyAssign = false
            },
        )
    }

    if (showCreateStrategyGroup) {
        val nextGroupOrder = (strategyGroups.filter { !it.isDefault }.maxOfOrNull { it.sortOrder } ?: -1.0) + 1.0
        StrategyGroupEditorDialog(
            existing = null,
            nextSortOrder = nextGroupOrder,
            onDismiss = { showCreateStrategyGroup = false },
            onSave = { grp ->
                onSaveStrategyGroup(grp)
                showCreateStrategyGroup = false
            },
        )
    }
}
