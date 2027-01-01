@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.portfoliomanager.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.portfoliomanager.android.data.CsvImportReport
import io.portfoliomanager.android.data.ImportFileKind
import io.portfoliomanager.android.data.IncomingImportFile
import io.portfoliomanager.android.data.XlsxImportReport
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.ui.theme.LedgerDimens
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import java.util.Locale

/** SAF 文件动作：由 MainActivity 注入真实实现；默认空实现便于预览/测试。 */
class SafActions(
    val exportBackupJson: () -> Unit = {},
    val exportTransactionsCsv: () -> Unit = {},
    val exportHoldingsCsv: () -> Unit = {},
    val importBackupJson: (clearPortfolio: Boolean, clearLedger: Boolean) -> Unit = { _, _ -> },
    val importTransactionsCsv: (defaultAccountId: Long, onReport: (CsvImportReport) -> Unit) -> Unit = { _, _ -> },
    val importBudgetXlsx: (clearLedger: Boolean, onReport: (XlsxImportReport) -> Unit) -> Unit = { _, _ -> },
    val hasFileAccessPermission: Boolean = false,
    val requestFileAccessPermission: () -> Unit = {},
    val openWithSystemPicker: () -> Unit = {},
)

private data class NavTab(val label: String)

private val NAV_TABS = listOf(
    NavTab("主页"),
    NavTab("账户"),
    NavTab("明细"),
    NavTab("设置"),
)

/** 根导航：全屏穿透内容层 + 悬浮全圆角毛玻璃胶囊底栏（主页/账户/明细/设置）+ 全局计算器记账页。 */
@Composable
fun AppNavigation(
    viewModel: MainViewModel,
    safActions: SafActions = SafActions(),
    incomingImportFile: IncomingImportFile? = null,
    onIncomingImportConsumed: () -> Unit = {},
) {
    val state by viewModel.state.collectAsState()
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var calculatorRequest by remember { mutableStateOf<CalculatorEntryRequest?>(null) }
    var showLanSync by remember { mutableStateOf(false) }
    var showDailyNavHistory by remember { mutableStateOf(false) }
    var showGlobalTransfer by remember { mutableStateOf(false) }
    var csvReport by remember { mutableStateOf<CsvImportReport?>(null) }
    var xlsxReport by remember { mutableStateOf<XlsxImportReport?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val homeListState = rememberLazyListState()
    val accountsListState = rememberLazyListState()
    val detailsRecordsListState = rememberLazyListState()
    val detailsChartsListState = rememberLazyListState()
    val settingsListState = rememberLazyListState()
    selectedTab = selectedTab.coerceIn(0, NAV_TABS.lastIndex)

    LaunchedEffect(state.snackbarMessage) {
        val message = state.snackbarMessage
        if (message != null) {
            snackbarHostState.showSnackbar(LedgerSnackbarVisuals(message = message))
            viewModel.clearMessage()
        }
    }
    LaunchedEffect(state.errorMessage) {
        val error = state.errorMessage
        if (error != null) {
            snackbarHostState.showSnackbar(
                LedgerSnackbarVisuals(
                    message = error,
                    isError = true,
                    withDismissAction = true,
                    duration = SnackbarDuration.Long,
                ),
            )
            viewModel.clearError()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // 内容层铺满全屏，滚动列表可穿透至悬浮毛玻璃底栏下方
        Crossfade(
            targetState = selectedTab,
            animationSpec = tween(durationMillis = 160),
            label = "nav_tab_crossfade",
            modifier = Modifier.fillMaxSize(),
        ) { tabIndex ->
            when (tabIndex) {
                0 -> HomeScreen(
                    state = state,
                    listState = homeListState,
                    onCyclePeriod = { viewModel.cycleHomePeriod() },
                    onShiftAnchor = { delta -> viewModel.shiftHomeAnchor(delta) },
                    onOpenEntry = { request -> calculatorRequest = request },
                    onOpenDailyNavHistory = { showDailyNavHistory = true },
                    onSelectBook = { bookId -> viewModel.selectBook(bookId) },
                    onCreateBook = { name, currency, copyFrom ->
                        viewModel.createBook(name, currency, copyFrom)
                    },
                    onRenameBook = { bookId, name -> viewModel.renameBook(bookId, name) },
                    onReorderBooks = { ids -> viewModel.reorderBooks(ids) },
                    onDeleteBook = { bookId -> viewModel.deleteBook(bookId) },
                    onSaveCategory = { category, pendingSubs ->
                        viewModel.saveCategory(category, pendingSubs)
                    },
                    onReorderCategories = { txType, ids -> viewModel.reorderCategories(txType, ids) },
                    onDeleteCategory = { categoryId -> viewModel.deleteCategory(categoryId) },
                    onRestoreDefaultCategories = { txType ->
                        viewModel.restoreDefaultCategories(txType)
                    },
                    onSaveSubcategory = { categoryId, name, existingId ->
                        viewModel.saveSubcategory(categoryId, name, existingId)
                    },
                    onReorderSubcategories = { categoryId, ids ->
                        viewModel.reorderSubcategories(categoryId, ids)
                    },
                    onDeleteSubcategory = { subcategoryId ->
                        viewModel.deleteSubcategory(subcategoryId)
                    },
                )
                1 -> AccountsScreen(
                    state = state,
                    listState = accountsListState,
                    onSetDisplayCurrency = { code -> viewModel.setDisplayCurrency(code) },
                    onTogglePrivacy = { viewModel.togglePrivacyMasked() },
                    onSaveAccount = { account -> viewModel.saveAccount(account) },
                    onDeleteAccount = { accountId -> viewModel.deleteAccount(accountId) },
                    onSaveHolding = { asset, holding, quote ->
                        viewModel.saveSecurityHolding(asset, holding, quote, autoFetchQuote = true)
                    },
                    onDeleteHolding = { assetKey -> viewModel.deleteSecurityHolding(assetKey) },
                    onUpdateQuote = { assetKey, price, date ->
                        viewModel.updateQuote(assetKey, price, date)
                    },
                    onLookupAsset = { rawCode, onResult ->
                        viewModel.lookupAssetOnline(rawCode, onResult)
                    },
                    onRefreshMarket = { viewModel.refreshAllMarketData() },
                    onSaveFxRate = { currency, rate, date ->
                        viewModel.saveFxRate(currency, rate, date)
                    },
                    onRefreshFx = { viewModel.refreshFxRatesOnline() },
                    onTransfer = { transaction, onDone ->
                        viewModel.saveTransaction(transaction) { result -> onDone(result.isSuccess) }
                    },
                    onReorderAccounts = { ids -> viewModel.reorderAccounts(ids) },
                    onReorderAssets = { keys -> viewModel.reorderAssets(keys) },
                    onSaveStrategyGroup = { group -> viewModel.saveStrategyGroup(group) },
                    onDeleteStrategyGroup = { id -> viewModel.deleteStrategyGroup(id) },
                    onReorderStrategyGroups = { ids -> viewModel.reorderStrategyGroups(ids) },
                    onAssignAssetsToStrategyGroup = { keys, groupId ->
                        viewModel.assignAssetsToStrategyGroup(keys, groupId)
                    },
                    onOpenDailyNavHistory = { showDailyNavHistory = true },
                    onMoveAssetToStrategyGroup = { assetKey, targetGroupId, orderedKeys ->
                        viewModel.moveAssetToStrategyGroup(assetKey, targetGroupId, orderedKeys)
                    },
                    onDeleteTransaction = { id -> viewModel.deleteTransaction(id) },
                    onEditTransaction = { transaction ->
                        calculatorRequest = CalculatorEntryRequest(existing = transaction)
                    },
                )
                2 -> DetailsScreen(
                    state = state,
                    recordsListState = detailsRecordsListState,
                    chartsListState = detailsChartsListState,
                    onShiftMonth = { delta -> viewModel.shiftMonth(delta) },
                    onSelectDate = { date -> viewModel.selectCalendarDate(date) },
                    onSetSearchQuery = { query -> viewModel.setSearchQuery(query) },
                    onSetSubTab = { tab -> viewModel.setDetailsSubTab(tab) },
                    onEditTransaction = { transaction ->
                        calculatorRequest = CalculatorEntryRequest(existing = transaction)
                    },
                    onSelectBook = { bookId -> viewModel.selectBook(bookId) },
                    onCreateBook = { name, currency, copyFrom ->
                        viewModel.createBook(name, currency, copyFrom)
                    },
                    onRenameBook = { bookId, name -> viewModel.renameBook(bookId, name) },
                    onReorderBooks = { ids -> viewModel.reorderBooks(ids) },
                    onDeleteBook = { bookId -> viewModel.deleteBook(bookId) },
                )
                else -> SettingsScreen(
                    state = state,
                    listState = settingsListState,
                    safActions = safActions,
                    onSetDisplayCurrency = { code -> viewModel.setDisplayCurrency(code) },
                    onSaveFxRate = { currency, rate, date ->
                        viewModel.saveFxRate(currency, rate, date)
                    },
                    onRefreshFx = { viewModel.refreshFxRatesOnline() },
                    onSelectTheme = { themeId -> viewModel.setThemePreset(themeId) },
                    onSelectUiDensity = { densityId -> viewModel.setUiDensity(densityId) },
                    onOpenLanSync = { showLanSync = true },
                    onCheckUpdate = { viewModel.checkForUpdates(manual = true) },
                )
            }
        }

        // 底部渐隐遮罩：让滚动到底栏后方的文字自然淡出，彻底消除半透明重影干扰
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(104.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            MaterialTheme.colorScheme.background.copy(alpha = 0.82f),
                            MaterialTheme.colorScheme.background,
                        ),
                    ),
                ),
        )

        // 悬浮全圆角毛玻璃胶囊底栏
        LedgerBottomBar(
            selectedIndex = selectedTab,
            onSelect = { index -> selectedTab = index },
            hasUpdateBadge = state.updateState.available,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    start = LedgerDimens.FloatingBarHorizontalMargin,
                    end = LedgerDimens.FloatingBarHorizontalMargin,
                    bottom = LedgerDimens.FloatingBarBottomMargin,
                ),
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 84.dp),
            snackbar = { data -> LedgerSnackbar(data) },
        )

        // 全屏计算器记账层：直接挂载在 Activity 根容器内，共享真实 edge-to-edge 窗口与系统栏 insets，彻底杜绝底行裁切与顶栏灰条
        AnimatedVisibility(
            visible = calculatorRequest != null,
            enter = slideInVertically(animationSpec = tween(220)) { it / 5 } + fadeIn(animationSpec = tween(180)),
            exit = slideOutVertically(animationSpec = tween(180)) { it / 5 } + fadeOut(animationSpec = tween(150)),
            modifier = Modifier.fillMaxSize(),
        ) {
            calculatorRequest?.let { request ->
                CalculatorEntrySheet(
                    state = state,
                    request = request,
                    onDismiss = { calculatorRequest = null },
                    onSave = { transaction, onDone ->
                        viewModel.saveTransaction(transaction) { result -> onDone(result.isSuccess) }
                    },
                    onDelete = { transaction: LedgerTransaction ->
                        viewModel.deleteTransaction(transaction.id)
                        calculatorRequest = null
                    },
                    onSaveSubcategory = { categoryId, name, existingId ->
                        viewModel.saveSubcategory(categoryId, name, existingId)
                    },
                    onOpenTransfer = {
                        calculatorRequest = null
                        showGlobalTransfer = true
                    },
                )
            }
        }
    }

    if (showLanSync) {
        LanSyncDialog(
            state = state,
            onParseQr = { raw -> viewModel.parseLanSyncQr(raw) },
            onFetchPreview = { payload, cb -> viewModel.fetchLanSyncPreview(payload, cb) },
            onConfirmOverwrite = { cb -> viewModel.confirmLanSyncOverwriteFromMac(cb) },
            onPushToMac = { payload, cb -> viewModel.pushLanSyncToMac(payload, cb) },
            onDismiss = { showLanSync = false },
        )
    }

    if (showDailyNavHistory) {
        DailyNavHistoryDialog(
            state = state,
            onDismiss = { showDailyNavHistory = false },
        )
    }

    if (showGlobalTransfer) {
        TransferSheet(
            state = state,
            onDismiss = { showGlobalTransfer = false },
            onSave = { transaction, onDone ->
                viewModel.saveTransaction(transaction) { result -> onDone(result.isSuccess) }
            },
        )
    }

    incomingImportFile?.let { file ->
        IncomingImportConfirmDialog(
            file = file,
            accounts = state.allActiveAccounts,
            onDismiss = onIncomingImportConsumed,
            onConfirmJson = { clearPortfolio, clearLedger ->
                onIncomingImportConsumed()
                viewModel.importBackupJson(
                    jsonText = file.bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"),
                    clearPortfolio = clearPortfolio,
                    clearLedger = clearLedger,
                )
            },
            onConfirmCsv = { accountId ->
                onIncomingImportConsumed()
                viewModel.importCsvBytes(file.bytes, accountId) { result ->
                    result.onSuccess { report -> csvReport = report }
                }
            },
            onConfirmXlsx = { clearLedger ->
                onIncomingImportConsumed()
                viewModel.importBudgetXlsxBytes(file.bytes, clearLedger = clearLedger) { result ->
                    result.onSuccess { report -> xlsxReport = report }
                }
            },
        )
    }
    csvReport?.let { report ->
        CsvImportReportDialog(report = report, onDismiss = { csvReport = null })
    }
    xlsxReport?.let { report ->
        XlsxImportReportDialog(report = report, onDismiss = { xlsxReport = null })
    }
}

/** 顶层「收到外部文件 · 确认导入」弹窗：文件名、大小、自动类型 + 手动切换 + 内联导入选项。 */
@Composable
private fun IncomingImportConfirmDialog(
    file: IncomingImportFile,
    accounts: List<Account>,
    onDismiss: () -> Unit,
    onConfirmJson: (clearPortfolio: Boolean, clearLedger: Boolean) -> Unit,
    onConfirmCsv: (accountId: Long) -> Unit,
    onConfirmXlsx: (clearLedger: Boolean) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    var selectedKind by remember(file) { mutableStateOf(file.detectedKind) }
    var clearPortfolio by remember(file) { mutableStateOf(false) }
    var clearLedgerJson by remember(file) { mutableStateOf(false) }
    var clearLedgerXlsx by remember(file) { mutableStateOf(false) }
    var csvAccountId by remember(file, accounts) {
        mutableStateOf(accounts.firstOrNull { !it.archived }?.id ?: accounts.firstOrNull()?.id)
    }
    val csvAccount = accounts.firstOrNull { it.id == csvAccountId }
    val confirmEnabled = when (selectedKind) {
        null -> false
        ImportFileKind.CSV_LEDGER -> csvAccount != null
        ImportFileKind.JSON_BACKUP, ImportFileKind.BUDGET_XLSX -> true
    }
    AppDialog(
        title = "收到外部文件 · 确认导入",
        subtitle = "文件已读入本机内存，请确认类型与导入方式后写入本地账本。",
        onDismiss = onDismiss,
        confirmText = "确认导入",
        confirmEnabled = confirmEnabled,
        onConfirm = {
            when (selectedKind) {
                ImportFileKind.JSON_BACKUP -> onConfirmJson(clearPortfolio, clearLedgerJson)
                ImportFileKind.CSV_LEDGER -> csvAccount?.let { onConfirmCsv(it.id) }
                ImportFileKind.BUDGET_XLSX -> onConfirmXlsx(clearLedgerXlsx)
                null -> Unit
            }
        },
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = theme.barBg,
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    text = file.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.inkPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "文件大小：${formatIncomingFileSize(file.bytes.size)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = theme.textMuted,
                )
            }
        }
        val detected = file.detectedKind
        InfoBanner(
            text = if (detected != null) {
                "自动识别类型：${importKindLabel(detected)}"
            } else {
                "未能自动识别文件类型，请在下方手动选择「Budget.xlsx / PortfolioManager JSON / 账单 CSV」。"
            },
            color = if (detected != null) theme.primary else theme.warning,
        )
        PickerField(
            label = "文件类型（可手动切换）",
            options = ImportFileKind.entries,
            selected = selectedKind,
            optionLabel = { importKindLabel(it) },
            onSelect = { selectedKind = it },
            placeholder = "请选择文件类型",
        )
        when (selectedKind) {
            ImportFileKind.JSON_BACKUP -> JsonImportOptions(
                clearPortfolio = clearPortfolio,
                clearLedger = clearLedgerJson,
                onChange = { portfolio, ledger ->
                    clearPortfolio = portfolio
                    clearLedgerJson = ledger
                },
            )
            ImportFileKind.BUDGET_XLSX -> BudgetXlsxImportOptions(
                clearLedger = clearLedgerXlsx,
                onClearLedgerChange = { clearLedgerXlsx = it },
            )
            ImportFileKind.CSV_LEDGER -> CsvImportAccountOptions(
                accounts = accounts,
                selectedId = csvAccountId,
                onSelect = { csvAccountId = it },
            )
            null -> Unit
        }
    }
}

private fun importKindLabel(kind: ImportFileKind): String = when (kind) {
    ImportFileKind.BUDGET_XLSX -> "Budget.xlsx"
    ImportFileKind.JSON_BACKUP -> "PortfolioManager JSON"
    ImportFileKind.CSV_LEDGER -> "账单 CSV"
}

private fun formatIncomingFileSize(size: Int): String = when {
    size < 1024 -> "${size} B"
    size < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", size / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", size / (1024.0 * 1024.0))
}

/**
 * 现代 iOS 悬浮毛玻璃胶囊底栏：
 * - 全圆角半透明毛玻璃胶囊 + 顶部高光渐变 + 柔和投影；
 * - 未选中态：浅灰实心图标配深色字；
 * - 选中态：浅灰椭圆胶囊同时包裹双色图标与靛紫文字。
 */
@Composable
private fun LedgerBottomBar(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    hasUpdateBadge: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val theme = LocalLedgerTheme.current
    val pillShape = RoundedCornerShape(LedgerDimens.FloatingBarRadius)
    val glassSheen = remember(theme.isDark) {
        Brush.verticalGradient(
            colors = if (theme.isDark) {
                listOf(Color.White.copy(alpha = 0.08f), Color.Transparent)
            } else {
                listOf(Color.White.copy(alpha = 0.52f), Color.White.copy(alpha = 0.06f))
            },
        )
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(LedgerDimens.FloatingBarHeight),
        shape = pillShape,
        color = theme.glassBarBg,
        tonalElevation = 0.dp,
        shadowElevation = if (theme.isDark) 8.dp else 10.dp,
        border = BorderStroke(1.dp, theme.glassBarBorder),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(glassSheen),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 5.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NAV_TABS.forEachIndexed { index, tab ->
                    val isSelected = index == selectedIndex
                    val pillColor by animateColorAsState(
                        targetValue = if (isSelected) theme.glassActivePillBg else Color.Transparent,
                        animationSpec = tween(durationMillis = 180),
                        label = "floating_tab_pill",
                    )
                    val labelColor by animateColorAsState(
                        targetValue = if (isSelected) theme.primary else theme.inkPrimary.copy(alpha = 0.80f),
                        animationSpec = tween(durationMillis = 180),
                        label = "floating_tab_label",
                    )
                    val interaction = remember { MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .background(pillColor)
                            .clickable(
                                interactionSource = interaction,
                                indication = LocalIndication.current,
                            ) { onSelect(index) }
                            .semantics {
                                role = Role.Tab
                                contentDescription = tab.label
                                this.selected = isSelected
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        val primaryTone = if (isSelected) theme.accent else theme.glassTabIconInactive
                        val secondaryTone = if (isSelected) theme.primary else if (theme.isDark) Color(0xFF2B2F47) else Color.White
                        when (index) {
                            0 -> HomeGlassGlyph(primaryTone, secondaryTone, isSelected)
                            1 -> AccountGlassGlyph(primaryTone, secondaryTone, isSelected)
                            2 -> DetailsGlassGlyph(primaryTone, secondaryTone, isSelected)
                            else -> Box {
                                SettingsGlassGlyph(primaryTone, secondaryTone, isSelected)
                                if (hasUpdateBadge) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(theme.expense),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = tab.label,
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = labelColor,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

private data class LedgerSnackbarVisuals(
    override val message: String,
    val isError: Boolean = false,
    override val actionLabel: String? = null,
    override val withDismissAction: Boolean = false,
    override val duration: SnackbarDuration =
        if (isError) SnackbarDuration.Long else SnackbarDuration.Short,
) : SnackbarVisuals

/** 16dp 圆角浮层 Snackbar：匹配主题表面，错误态带珊瑚红强调条与关闭按钮。 */
@Composable
private fun LedgerSnackbar(data: SnackbarData) {
    val theme = LocalLedgerTheme.current
    val visuals = data.visuals as? LedgerSnackbarVisuals
    val isError = visuals?.isError ?: data.visuals.withDismissAction
    val accent = if (isError) Color(0xFFFF7E86) else theme.primary
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = theme.surfaceElevated,
        contentColor = theme.inkPrimary,
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, theme.hairline.copy(alpha = 0.9f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(accent),
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(
                        start = 14.dp,
                        end = if (isError) 4.dp else 14.dp,
                        top = 12.dp,
                        bottom = 12.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = data.visuals.message,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = theme.inkPrimary,
                    lineHeight = 20.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isError) {
                    IconButton(
                        onClick = { data.dismiss() },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "关闭提示",
                            tint = theme.textMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 主页图标：双色账本票据（选中：黄底 + 靛紫符号；未选：浅灰实心）。 */
@Composable
private fun HomeGlassGlyph(bodyColor: Color, detailColor: Color, selected: Boolean) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val s = size.minDimension
        val r = CornerRadius(s * 0.20f, s * 0.20f)
        drawRoundRect(
            color = bodyColor,
            topLeft = Offset(s * 0.16f, s * 0.10f),
            size = Size(s * 0.68f, s * 0.80f),
            cornerRadius = r,
        )
        // 顶部小装饰条或货币线条
        val sw = s * 0.095f
        val lineColor = if (selected) detailColor else detailColor
        drawLine(lineColor, Offset(s * 0.50f, s * 0.28f), Offset(s * 0.50f, s * 0.72f), strokeWidth = sw, cap = StrokeCap.Round)
        drawArc(
            color = lineColor,
            startAngle = 140f,
            sweepAngle = 210f,
            useCenter = false,
            topLeft = Offset(s * 0.35f, s * 0.33f),
            size = Size(s * 0.30f, s * 0.18f),
            style = Stroke(sw, cap = StrokeCap.Round),
        )
        drawArc(
            color = lineColor,
            startAngle = -40f,
            sweepAngle = 210f,
            useCenter = false,
            topLeft = Offset(s * 0.35f, s * 0.50f),
            size = Size(s * 0.30f, s * 0.18f),
            style = Stroke(sw, cap = StrokeCap.Round),
        )
    }
}

/** 账户图标：双色金融卡片（选中：黄卡身 + 靛紫磁条；未选：浅灰卡身 + 柔白磁条）。 */
@Composable
private fun AccountGlassGlyph(bodyColor: Color, detailColor: Color, selected: Boolean) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val s = size.minDimension
        drawRoundRect(
            color = bodyColor,
            topLeft = Offset(s * 0.08f, s * 0.20f),
            size = Size(s * 0.84f, s * 0.62f),
            cornerRadius = CornerRadius(s * 0.18f, s * 0.18f),
        )
        drawRect(
            color = detailColor,
            topLeft = Offset(s * 0.08f, s * 0.34f),
            size = Size(s * 0.84f, s * 0.13f),
        )
        if (selected) {
            drawRoundRect(
                color = detailColor.copy(alpha = 0.35f),
                topLeft = Offset(s * 0.20f, s * 0.58f),
                size = Size(s * 0.22f, s * 0.11f),
                cornerRadius = CornerRadius(s * 0.04f, s * 0.04f),
            )
        }
    }
}

/** 明细图标：双色日历账单（选中：黄页身 + 靛紫顶栏与日期点；未选：浅灰）。 */
@Composable
private fun DetailsGlassGlyph(bodyColor: Color, detailColor: Color, selected: Boolean) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val s = size.minDimension
        val sw = s * 0.095f
        // 顶部日历环
        drawLine(
            color = if (selected) detailColor else bodyColor,
            start = Offset(s * 0.33f, s * 0.12f),
            end = Offset(s * 0.33f, s * 0.25f),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = if (selected) detailColor else bodyColor,
            start = Offset(s * 0.67f, s * 0.12f),
            end = Offset(s * 0.67f, s * 0.25f),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
        drawRoundRect(
            color = bodyColor,
            topLeft = Offset(s * 0.13f, s * 0.22f),
            size = Size(s * 0.74f, s * 0.66f),
            cornerRadius = CornerRadius(s * 0.18f, s * 0.18f),
        )
        drawRoundRect(
            color = detailColor,
            topLeft = Offset(s * 0.25f, s * 0.42f),
            size = Size(s * 0.50f, s * 0.09f),
            cornerRadius = CornerRadius(s * 0.04f, s * 0.04f),
        )
        drawCircle(color = detailColor, radius = s * 0.06f, center = Offset(s * 0.34f, s * 0.67f))
        drawCircle(color = detailColor, radius = s * 0.06f, center = Offset(s * 0.55f, s * 0.67f))
    }
}

/** 设置图标：双色圆角控制徽标（选中：黄底 + 靛紫控制点；未选：浅灰实心 + 柔白控制点）。 */
@Composable
private fun SettingsGlassGlyph(bodyColor: Color, detailColor: Color, selected: Boolean) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val s = size.minDimension
        drawRoundRect(
            color = bodyColor,
            topLeft = Offset(s * 0.14f, s * 0.16f),
            size = Size(s * 0.72f, s * 0.68f),
            cornerRadius = CornerRadius(s * 0.22f, s * 0.22f),
        )
        val pillWidth = s * 0.11f
        val pillHeight = s * 0.24f
        drawRoundRect(
            color = detailColor,
            topLeft = Offset(s * 0.35f, s * 0.38f),
            size = Size(pillWidth, pillHeight),
            cornerRadius = CornerRadius(pillWidth / 2f, pillWidth / 2f),
        )
        drawRoundRect(
            color = detailColor,
            topLeft = Offset(s * 0.54f, s * 0.38f),
            size = Size(pillWidth, pillHeight),
            cornerRadius = CornerRadius(pillWidth / 2f, pillWidth / 2f),
        )
    }
}
