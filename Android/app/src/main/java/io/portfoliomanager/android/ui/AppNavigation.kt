@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.portfoliomanager.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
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
import io.portfoliomanager.android.domain.TxType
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

/** 根导航：洁白底栏 + 顶部细分隔线，4 个 Tab（主页/账户/明细/设置）+ 全局全屏计算器记账页。 */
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
    var csvReport by remember { mutableStateOf<CsvImportReport?>(null) }
    var xlsxReport by remember { mutableStateOf<XlsxImportReport?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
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
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (selectedTab) {
                    0 -> HomeScreen(
                        state = state,
                        onSetDisplayCurrency = { code -> viewModel.setDisplayCurrency(code) },
                        onCyclePeriod = { viewModel.cycleHomePeriod() },
                        onShiftAnchor = { delta -> viewModel.shiftHomeAnchor(delta) },
                        onOpenEntry = { request -> calculatorRequest = request },
                    )
                    1 -> AccountsScreen(
                        state = state,
                        onSetDisplayCurrency = { code -> viewModel.setDisplayCurrency(code) },
                        onTogglePrivacy = { viewModel.togglePrivacyMasked() },
                        onSaveAccount = { account -> viewModel.saveAccount(account) },
                        onDeleteAccount = { accountId -> viewModel.deleteAccount(accountId) },
                        onSaveHolding = { asset, holding, quote ->
                            viewModel.saveSecurityHolding(asset, holding, quote)
                        },
                        onDeleteHolding = { assetKey -> viewModel.deleteSecurityHolding(assetKey) },
                        onUpdateQuote = { assetKey, price, date ->
                            viewModel.updateQuote(assetKey, price, date)
                        },
                        onSaveFxRate = { currency, rate, date ->
                            viewModel.saveFxRate(currency, rate, date)
                        },
                        onTransfer = { transaction, onDone ->
                            viewModel.saveTransaction(transaction) { result -> onDone(result.isSuccess) }
                        },
                    )
                    2 -> DetailsScreen(
                        state = state,
                        onSetDisplayCurrency = { code -> viewModel.setDisplayCurrency(code) },
                        onShiftMonth = { delta -> viewModel.shiftMonth(delta) },
                        onSelectDate = { date -> viewModel.selectCalendarDate(date) },
                        onSetSearchQuery = { query -> viewModel.setSearchQuery(query) },
                        onSetSubTab = { tab -> viewModel.setDetailsSubTab(tab) },
                        onEditTransaction = { transaction ->
                            calculatorRequest = CalculatorEntryRequest(existing = transaction)
                        },
                    )
                    else -> SettingsScreen(
                        state = state,
                        safActions = safActions,
                        onSetDisplayCurrency = { code -> viewModel.setDisplayCurrency(code) },
                        onSaveFxRate = { currency, rate, date ->
                            viewModel.saveFxRate(currency, rate, date)
                        },
                        onSelectTheme = { themeId -> viewModel.setThemePreset(themeId) },
                    )
                }
            }
            LedgerBottomBar(
                selectedIndex = selectedTab,
                onSelect = { index -> selectedTab = index },
            )
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 84.dp),
            snackbar = { data -> LedgerSnackbar(data) },
        )
    }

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

/** 现代底栏：52×30dp 药丸选中指示器 + 柔和颜色过渡 + 恢复水波纹与 Tab 无障碍语义。 */
@Composable
private fun LedgerBottomBar(selectedIndex: Int, onSelect: (Int) -> Unit) {
    val theme = LocalLedgerTheme.current
    Surface(color = theme.surface, shadowElevation = 0.dp) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(theme.hairline))
            Row(
                modifier = Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NAV_TABS.forEachIndexed { index, tab ->
                    val isSelected = index == selectedIndex
                    val tint = if (isSelected) theme.accentInk else theme.textMuted
                    val indicatorColor by animateColorAsState(
                        targetValue = if (isSelected) theme.accent else Color.Transparent,
                        animationSpec = tween(durationMillis = 180),
                        label = "bottom_tab_indicator",
                    )
                    val interaction = remember { MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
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
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 52.dp, height = 30.dp)
                                .clip(CircleShape)
                                .background(indicatorColor),
                            contentAlignment = Alignment.Center,
                        ) {
                            when (index) {
                                0 -> HomeTabGlyph(tint)
                                1 -> WalletTabGlyph(tint)
                                2 -> ListTabGlyph(tint)
                                else -> GearTabGlyph(tint)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = tab.label,
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) theme.inkPrimary else theme.textMuted,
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
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "关闭提示",
                            tint = theme.textMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeTabGlyph(tint: Color) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val s = size.minDimension
        val sw = s * 0.10f
        val path = Path().apply {
            moveTo(s * 0.12f, s * 0.50f)
            lineTo(s * 0.50f, s * 0.16f)
            lineTo(s * 0.88f, s * 0.50f)
            lineTo(s * 0.80f, s * 0.50f)
            lineTo(s * 0.80f, s * 0.84f)
            lineTo(s * 0.20f, s * 0.84f)
            lineTo(s * 0.20f, s * 0.50f)
        }
        drawPath(path, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawRoundRect(tint, topLeft = Offset(s * 0.42f, s * 0.58f), size = Size(s * 0.16f, s * 0.26f), cornerRadius = CornerRadius(sw * 0.5f, sw * 0.5f))
    }
}

@Composable
private fun WalletTabGlyph(tint: Color) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val s = size.minDimension
        val sw = s * 0.10f
        drawRoundRect(tint, topLeft = Offset(s * 0.10f, s * 0.24f), size = Size(s * 0.80f, s * 0.58f), cornerRadius = CornerRadius(s * 0.12f, s * 0.12f), style = Stroke(sw))
        drawLine(tint, Offset(s * 0.10f, s * 0.42f), Offset(s * 0.90f, s * 0.42f), strokeWidth = sw, cap = StrokeCap.Round)
        drawCircle(tint, radius = s * 0.07f, center = Offset(s * 0.68f, s * 0.60f))
    }
}

@Composable
private fun ListTabGlyph(tint: Color) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val s = size.minDimension
        val sw = s * 0.10f
        for (i in 0..2) {
            val y = s * (0.26f + i * 0.24f)
            drawCircle(tint, radius = s * 0.055f, center = Offset(s * 0.20f, y))
            drawLine(tint, Offset(s * 0.38f, y), Offset(s * 0.86f, y), strokeWidth = sw, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun GearTabGlyph(tint: Color) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val s = size.minDimension
        val sw = s * 0.10f
        val c = Offset(s / 2f, s / 2f)
        drawCircle(tint, radius = s * 0.22f, center = c, style = Stroke(sw))
        drawCircle(tint, radius = s * 0.07f, center = c)
        for (i in 0 until 8) {
            val rad = Math.toRadians((i * 45).toDouble())
            val dx = kotlin.math.cos(rad).toFloat()
            val dy = kotlin.math.sin(rad).toFloat()
            drawLine(tint, Offset(c.x + dx * s * 0.30f, c.y + dy * s * 0.30f), Offset(c.x + dx * s * 0.42f, c.y + dy * s * 0.42f), strokeWidth = sw * 1.15f, cap = StrokeCap.Round)
        }
    }
}
