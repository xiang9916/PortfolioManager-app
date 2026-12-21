@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.portfoliomanager.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.portfoliomanager.android.data.CsvImportReport
import io.portfoliomanager.android.data.XlsxImportReport
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme

/** SAF 文件动作：由 MainActivity 注入真实实现；默认空实现便于预览/测试。 */
class SafActions(
    val exportBackupJson: () -> Unit = {},
    val exportTransactionsCsv: () -> Unit = {},
    val exportHoldingsCsv: () -> Unit = {},
    val importBackupJson: (clearPortfolio: Boolean, clearLedger: Boolean) -> Unit = { _, _ -> },
    val importTransactionsCsv: (defaultAccountId: Long, onReport: (CsvImportReport) -> Unit) -> Unit = { _, _ -> },
    val importBudgetXlsx: (clearLedger: Boolean, onReport: (XlsxImportReport) -> Unit) -> Unit = { _, _ -> },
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
) {
    val state by viewModel.state.collectAsState()
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var calculatorRequest by remember { mutableStateOf<CalculatorEntryRequest?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    selectedTab = selectedTab.coerceIn(0, NAV_TABS.lastIndex)

    LaunchedEffect(state.snackbarMessage) {
        val message = state.snackbarMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearMessage()
        }
    }
    LaunchedEffect(state.errorMessage) {
        val error = state.errorMessage
        if (error != null) {
            snackbarHostState.showSnackbar(
                message = error,
                withDismissAction = true,
                duration = SnackbarDuration.Long,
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
                .padding(start = 16.dp, end = 16.dp, bottom = 74.dp),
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
}

/** 洁白底栏 + 顶部细分隔线；选中态暖黄圆角底 + 靛紫图标 + 深色粗体标签，未选中柔和灰。 */
@Composable
private fun LedgerBottomBar(selectedIndex: Int, onSelect: (Int) -> Unit) {
    val theme = LocalLedgerTheme.current
    Surface(color = theme.surface, shadowElevation = 0.dp) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(theme.hairline))
            Row(
                modifier = Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NAV_TABS.forEachIndexed { index, tab ->
                    val selected = index == selectedIndex
                    val tint = if (selected) theme.accentInk else theme.textMuted
                    val interaction = remember { MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clickable(interactionSource = interaction, indication = null) { onSelect(index) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) theme.accent else Color.Transparent),
                            contentAlignment = Alignment.Center,
                        ) {
                            when (index) {
                                0 -> HomeTabGlyph(tint)
                                1 -> WalletTabGlyph(tint)
                                2 -> ListTabGlyph(tint)
                                else -> GearTabGlyph(tint)
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = tab.label,
                            fontSize = 10.sp,
                            lineHeight = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) theme.inkPrimary else theme.textMuted,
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
