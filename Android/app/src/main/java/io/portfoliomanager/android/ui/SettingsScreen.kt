@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.portfoliomanager.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.portfoliomanager.android.data.CsvFormat
import io.portfoliomanager.android.data.CsvImportReport
import io.portfoliomanager.android.data.XlsxImportReport
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.DefaultCatalog
import io.portfoliomanager.android.domain.UiDensity
import io.portfoliomanager.android.ui.theme.LedgerDimens
import io.portfoliomanager.android.ui.theme.LedgerThemePreset
import io.portfoliomanager.android.ui.theme.LocalLedgerSpacing
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import io.portfoliomanager.android.ui.theme.ledgerThemeTokens

/** 设置页：绿色安全卡、外观主题选择、iOS 记账本 xlsx 迁移、PortfolioManager JSON 互通、手机账单 CSV 与多币种汇率。 */
@Composable
fun SettingsScreen(
    state: MainUiState,
    listState: LazyListState = rememberLazyListState(),
    safActions: SafActions,
    onSetDisplayCurrency: (String) -> Unit,
    onSaveFxRate: (String, Double, String) -> Unit,
    onRefreshFx: () -> Unit = {},
    onSelectTheme: (String) -> Unit,
    onSelectUiDensity: (String) -> Unit = {},
    onOpenLanSync: () -> Unit = {},
) {
    val theme = LocalLedgerTheme.current
    val spacing = LocalLedgerSpacing.current
    val accounts = state.allActiveAccounts
    var showImportJsonOptions by remember { mutableStateOf(false) }
    var showXlsxImportOptions by remember { mutableStateOf(false) }
    var showCsvAccountPicker by remember { mutableStateOf(false) }
    var showFxDialog by remember { mutableStateOf(false) }
    var csvReport by remember { mutableStateOf<CsvImportReport?>(null) }
    var xlsxReport by remember { mutableStateOf<XlsxImportReport?>(null) }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(theme.pageBg).navigationBarsPadding(),
        contentPadding = PaddingValues(start = spacing.screenHorizontal, end = spacing.screenHorizontal, bottom = LedgerDimens.ScrollBottomClearance),
        verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
    ) {
        item(key = "settings-title") {
            Column(modifier = Modifier.statusBarsPadding().padding(top = 10.dp, bottom = 2.dp)) {
                Text("设置", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = theme.inkPrimary)
                Text("本地账本存储 · 按需拉取公开行情与汇率", style = MaterialTheme.typography.bodySmall, color = theme.textMuted)
            }
        }

        item(key = "settings-security") {
            SectionCard(containerColor = theme.securityCardBg, contentPadding = PaddingValues(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(theme.securityCardAccent.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Lock, contentDescription = null, tint = theme.securityCardAccent, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("本机 SQLite 存储 · 持仓绝不上传", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = theme.securityCardAccent)
                        Text("账本与持仓 100% 存于本机；联网仅用于按需从 Yahoo Finance / 天天基金拉取公开行情与汇率（与 Mac 端同源）。", style = MaterialTheme.typography.bodySmall, color = theme.textSecondary)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = theme.securityTileBg) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("设备 ID", style = MaterialTheme.typography.labelMedium, color = theme.textSecondary, modifier = Modifier.weight(1f))
                            Pill(text = "仅存本机", color = theme.primary, background = theme.barBg)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = state.snapshot.syncMeta.deviceId.ifBlank { "—" },
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 16.sp,
                            color = theme.inkPrimary,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(label = "账户数", value = accounts.size.toString(), modifier = Modifier.weight(1f), containerColor = theme.securityTileBg, labelColor = theme.textSecondary, valueColor = theme.inkPrimary, valueStyle = MaterialTheme.typography.titleLarge)
                    StatTile(label = "流水数", value = state.activeTransactions.size.toString(), modifier = Modifier.weight(1f), containerColor = theme.securityTileBg, labelColor = theme.textSecondary, valueColor = theme.inkPrimary, valueStyle = MaterialTheme.typography.titleLarge)
                    StatTile(label = "证券持仓数", value = state.snapshot.holdings.size.toString(), modifier = Modifier.weight(1f), containerColor = theme.securityTileBg, labelColor = theme.textSecondary, valueColor = theme.inkPrimary, valueStyle = MaterialTheme.typography.titleLarge)
                }
            }
        }

        item(key = "settings-file-access") {
            SectionCard(
                title = "文件读取权限与分享导入指南",
                subtitle = "系统分享直导无需额外权限；国产机可选授权本机文件读取",
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "本机文件读取权限",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = theme.inkPrimary,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (safActions.hasFileAccessPermission) {
                                "已授权 · 可直接读取 file:// 分享的本机文件"
                            } else {
                                "未授权 · 可选（系统选择器与分享导入仍可正常使用）"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (safActions.hasFileAccessPermission) theme.income else theme.textMuted,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Pill(
                        text = if (safActions.hasFileAccessPermission) "已授权" else "未授权 · 可选",
                        color = if (safActions.hasFileAccessPermission) theme.income else theme.textMuted,
                    )
                }
                Spacer(Modifier.height(10.dp))
                PrimaryActionButton(
                    text = "授权本机文件访问（小米 / OPPO / vivo 推荐）",
                    onClick = safActions.requestFileAccessPermission,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !safActions.hasFileAccessPermission,
                )
                Spacer(Modifier.height(8.dp))
                InfoBanner(
                    text = "也可以在微信、QQ 或手机文件管理中选择文件 →「分享 / 用其他应用打开」→「投资组合管家」一键导入，无需额外权限。",
                    color = theme.primary,
                )
                Spacer(Modifier.height(8.dp))
                SecondaryActionButton(
                    text = "系统文件选择器（备选）",
                    onClick = safActions.openWithSystemPicker,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "本机文件读取权限仅用于兼容部分国产机通过 file:// 传入的文件；不授予时仍可通过系统选择器与分享导入。",
                    style = MaterialTheme.typography.labelSmall,
                    color = theme.textMuted,
                    lineHeight = 16.sp,
                )
            }
        }

        item(key = "settings-theme") {
            SectionCard(
                title = "外观主题",
                subtitle = "四套 Budget.app 配色 · 亮 / 暗色自动适配",
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LedgerThemePreset.entries.toList().chunked(2).forEach { rowPresets ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            rowPresets.forEach { preset ->
                                val preview = ledgerThemeTokens(preset, theme.isDark)
                                ThemePresetCard(
                                    preset = preset,
                                    accent = preview.accent,
                                    primary = preview.primary,
                                    selected = preset.id == state.snapshot.syncMeta.themeId,
                                    onClick = { onSelectTheme(preset.id) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (rowPresets.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = theme.hairline)
                Text(
                    text = "显示密度",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.inkPrimary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "通过间距与字号 Token 控制紧凑度，同时保持所有图标热区 ≥40dp",
                    style = MaterialTheme.typography.bodySmall,
                    color = theme.textMuted,
                )
                Spacer(Modifier.height(8.dp))
                val currentDensity = UiDensity.fromId(state.snapshot.syncMeta.uiDensity)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    UiDensity.entries.forEach { density ->
                        val selected = density == currentDensity
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) theme.primary else theme.hairline,
                                    shape = RoundedCornerShape(14.dp),
                                )
                                .clickable { onSelectUiDensity(density.id) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) theme.barBg.copy(alpha = 0.7f) else theme.trackGray.copy(alpha = 0.45f),
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = density.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) theme.primary else theme.inkPrimary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    RadioButton(
                                        selected = selected,
                                        onClick = { onSelectUiDensity(density.id) },
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = density.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = theme.textMuted,
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "settings-budget-xlsx") {
            SectionCard(
                title = "iOS 记账本（Budget.xlsx）数据迁移",
                subtitle = "原生解析 iOS 记账本导出的 .xlsx（com.budget.portable-xlsx）；无需联网与额外依赖",
            ) {
                ActionRow(
                    title = "导入 Budget.xlsx",
                    description = "支持多账本、账户是否计入总资产、退款/报销负金额、互相转账、单边转账、余额调整与手续费；完成后弹窗展示迁移报告",
                    buttonLabel = "导入 Budget.xlsx",
                    onClick = { showXlsxImportOptions = true },
                )
            }
        }

        item(key = "settings-lan-sync") {
            SectionCard(
                title = "局域网扫码同步（Mac ↔ Android）",
                subtitle = "同一 Wi-Fi 下扫描 Mac 端二维码，支持双向全量覆盖投资资产数据",
            ) {
                ActionRow(
                    title = "扫码同步投资资产",
                    description = "仅覆盖标的、持仓、策略分组、行情、汇率与股息；覆盖前先摘要确认并自动备份，保留本机资金/信用/应收/应付账户与记账流水",
                    buttonLabel = "扫码同步",
                    onClick = onOpenLanSync,
                )
            }
        }

        item(key = "settings-json") {
            SectionCard(
                title = "PortfolioManager Schema v11 互通",
                subtitle = "10 张资产与策略分组表 + ledger_extension 账本扩展（账户、分类、流水）",
            ) {
                ActionRow(
                    title = "导出 PortfolioManager 兼容 JSON",
                    description = "含 assets、holdings、snapshots、income_periods、quarterly_reports、fx_rates、quotes 与 ledger_extension",
                    buttonLabel = "导出 JSON",
                    onClick = safActions.exportBackupJson,
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = theme.hairline)
                ActionRow(
                    title = "导入 PortfolioManager / 完整 JSON",
                    description = "先选择合并或清空方式，再通过系统文件选择器挑选 JSON；解析成功后才开启写入事务",
                    buttonLabel = "导入 JSON",
                    onClick = { showImportJsonOptions = true },
                )
            }
        }

        item(key = "settings-csv") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionCard(
                    title = "手机账单 · CSV 导出与导入",
                    subtitle = "UTF-8 BOM，Excel 兼容；支持微信支付、支付宝与本应用格式",
                ) {
                    ActionRow(
                        title = "导出收支流水 CSV",
                        description = "列：日期、类型、分类、账户、转入账户、金额、币种、转入金额、转入币种、关联证券、标签、备注、UUID、二级子分类",
                        buttonLabel = "导出流水",
                        onClick = safActions.exportTransactionsCsv,
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = theme.hairline)
                    ActionRow(
                        title = "导出证券持仓 CSV",
                        description = "列：代码、名称、市场、资金池、币种、持仓数量、总成本、最新价、市值(原币)、市值(折CNY)、未实现利得(折CNY)、更新日期",
                        buttonLabel = "导出持仓",
                        onClick = safActions.exportHoldingsCsv,
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = theme.hairline)
                    ActionRow(
                        title = "导入账单 CSV（微信 / 支付宝 / 本应用）",
                        description = "自动识别账单格式与 UTF-8 / GB18030 编码；按 UUID 或等价字段去重，完成后弹窗展示结果",
                        buttonLabel = "导入 CSV",
                        onClick = { showCsvAccountPicker = true },
                    )
                }
                if (accounts.isEmpty()) {
                    InfoBanner(text = "当前没有可用账户：请先在「账户」页新建账户，再进行 CSV 账单导入。", color = theme.expense)
                }
            }
        }

        item(key = "settings-currency") {
            SectionCard(
                title = "多币种与汇率",
                subtitle = "当前展示币种 ${state.displayCurrency} · 内置离线参考汇率，可在汇率管理中覆盖",
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DefaultCatalog.currencies.forEach { info ->
                        QuickChip(
                            label = "${info.code} ${info.displayName}",
                            selected = info.code == state.displayCurrency,
                            onClick = { onSetDisplayCurrency(info.code) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("汇率管理", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = theme.inkPrimary)
                        Text("1 单位外币 = ? CNY；已保存 ${state.snapshot.fxRates.size} 条汇率", style = MaterialTheme.typography.labelSmall, color = theme.textMuted)
                    }
                    SecondaryActionButton(
                        text = if (state.syncingMarket) "更新中" else "联网更新",
                        onClick = { if (!state.syncingMarket) onRefreshFx() },
                    )
                    SecondaryActionButton(text = "管理", onClick = { showFxDialog = true })
                }
                if (state.missingFxCurrencies.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    InfoBanner(text = "缺少汇率：${state.missingFxCurrencies.sorted().joinToString("、")}，按 1:1 估算", color = theme.warning)
                }
            }
        }

        item(key = "settings-footnote") {
            Text(
                text = "账本与持仓文件仅在本机处理；联网权限仅用于按需从公开数据源获取证券最新价与汇率。导入前建议保留一份完整备份。",
                style = MaterialTheme.typography.labelSmall,
                color = theme.textMuted,
            )
        }
    }

    if (showImportJsonOptions) {
        ImportJsonOptionsDialog(
            onDismiss = { showImportJsonOptions = false },
            onConfirm = { clearPortfolio, clearLedger ->
                showImportJsonOptions = false
                safActions.importBackupJson(clearPortfolio, clearLedger)
            },
        )
    }
    if (showXlsxImportOptions) {
        ImportBudgetXlsxOptionsDialog(
            onDismiss = { showXlsxImportOptions = false },
            onConfirm = { clearLedger ->
                showXlsxImportOptions = false
                safActions.importBudgetXlsx(clearLedger) { report -> xlsxReport = report }
            },
        )
    }
    if (showCsvAccountPicker) {
        CsvImportAccountDialog(
            accounts = accounts,
            onDismiss = { showCsvAccountPicker = false },
            onConfirm = { accountId ->
                showCsvAccountPicker = false
                safActions.importTransactionsCsv(accountId) { report -> csvReport = report }
            },
        )
    }
    csvReport?.let { report ->
        CsvImportReportDialog(report = report, onDismiss = { csvReport = null })
    }
    xlsxReport?.let { report ->
        XlsxImportReportDialog(report = report, onDismiss = { xlsxReport = null })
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
}

/** 可选外观主题卡片：双色圆点色样（accent + primary）+ 名称 + 副标题 + 选中描边。 */
@Composable
private fun ThemePresetCard(
    preset: LedgerThemePreset,
    accent: Color,
    primary: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) theme.barBg else theme.trackGray.copy(alpha = 0.55f),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) theme.primary else theme.hairline),
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(24.dp).clip(CircleShape).background(accent))
                Box(modifier = Modifier.size(24.dp).clip(CircleShape).background(primary))
            }
            Spacer(Modifier.height(9.dp))
            Text(
                text = preset.label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (selected) theme.primary else theme.inkPrimary,
                maxLines = 1,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = preset.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = theme.textMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ImportBudgetXlsxOptionsDialog(
    onDismiss: () -> Unit,
    onConfirm: (clearLedger: Boolean) -> Unit,
) {
    var clearLedger by remember { mutableStateOf(false) }
    AppDialog(
        title = "导入 Budget.xlsx",
        subtitle = "先选择合并或清空方式，再通过系统文件选择器挑选 iOS 记账本导出的 .xlsx 文件。",
        onDismiss = onDismiss,
        confirmText = "选择 .xlsx 文件",
        onConfirm = { onConfirm(clearLedger) },
    ) {
        BudgetXlsxImportOptions(clearLedger = clearLedger, onClearLedgerChange = { clearLedger = it })
    }
}

/** Budget.xlsx 导入方式选项：设置页对话框与外部文件确认弹窗共用。 */
@Composable
internal fun BudgetXlsxImportOptions(
    clearLedger: Boolean,
    onClearLedgerChange: (Boolean) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val mergeMode = !clearLedger
    OptionRadioRow(
        selected = mergeMode,
        title = "合并导入（推荐）",
        description = "保留本地已有数据；按 UUID 合并账户、分类与流水，已存在的流水自动跳过。",
        onSelect = { onClearLedgerChange(false) },
    )
    OptionRadioRow(
        selected = clearLedger,
        title = "清空本地账本后导入",
        description = "先清空本地账户、分类与流水，再写入 Budget.xlsx 的数据；不可撤销，请确认已有备份。",
        onSelect = { onClearLedgerChange(true) },
    )
    InfoBanner(
        text = if (mergeMode) {
            "当前方式：合并导入，不会删除本地已有数据。"
        } else {
            "当前方式：清空本地账本后导入，证券数据不受影响。"
        },
        color = if (mergeMode) theme.primary else theme.expense,
    )
    Text(
        text = "完整 .xlsx 会先在内存中解析校验，再在单个数据库事务中写入；解析失败不会改动本地数据。",
        style = MaterialTheme.typography.labelSmall,
        color = theme.textMuted,
    )
}

@Composable
fun XlsxImportReportDialog(report: XlsxImportReport, onDismiss: () -> Unit) {
    val theme = LocalLedgerTheme.current
    AppDialog(
        title = "Budget.xlsx 导入结果",
        subtitle = "解析完成并已写入本地账本",
        onDismiss = onDismiss,
        confirmText = "知道了",
        onConfirm = onDismiss,
        dismissText = "关闭",
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(label = "账户", value = report.accountsImported.toString(), modifier = Modifier.weight(1f), valueColor = theme.primary, containerColor = theme.barBg, valueStyle = MaterialTheme.typography.titleLarge)
            StatTile(label = "分类", value = report.categoriesImported.toString(), modifier = Modifier.weight(1f), valueColor = theme.primary, valueStyle = MaterialTheme.typography.titleLarge)
            StatTile(label = "普通流水", value = report.recordsImported.toString(), modifier = Modifier.weight(1f), valueColor = theme.income, containerColor = theme.income.copy(alpha = 0.09f), valueStyle = MaterialTheme.typography.titleLarge)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(label = "转账", value = report.transfersImported.toString(), modifier = Modifier.weight(1f), valueColor = theme.primary, valueStyle = MaterialTheme.typography.titleLarge)
            StatTile(label = "余额调整", value = report.adjustmentsImported.toString(), modifier = Modifier.weight(1f), valueColor = theme.primary, valueStyle = MaterialTheme.typography.titleLarge)
            StatTile(label = "手续费", value = report.feesImported.toString(), modifier = Modifier.weight(1f), valueColor = theme.primary, valueStyle = MaterialTheme.typography.titleLarge)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(label = "去重跳过", value = report.duplicateSkipped.toString(), modifier = Modifier.weight(1f), valueColor = theme.primary, valueStyle = MaterialTheme.typography.titleLarge)
            StatTile(label = "无效跳过", value = report.invalidSkipped.toString(), modifier = Modifier.weight(1f), valueColor = theme.warning, containerColor = theme.warning.copy(alpha = 0.09f), valueStyle = MaterialTheme.typography.titleLarge)
        }
        Text("告警（${report.warnings.size}）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = theme.inkPrimary)
        if (report.warnings.isEmpty()) {
            Text("无告警，全部可识别数据已处理。", style = MaterialTheme.typography.bodySmall, color = theme.textMuted)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                report.warnings.forEach { warning ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text("•", style = MaterialTheme.typography.bodySmall, color = theme.warning)
                        Spacer(Modifier.width(6.dp))
                        Text(warning, style = MaterialTheme.typography.bodySmall, color = theme.textMuted, lineHeight = 17.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionRow(
    title: String,
    description: String,
    buttonLabel: String,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = theme.inkPrimary)
        Spacer(Modifier.height(3.dp))
        Text(description, style = MaterialTheme.typography.bodySmall, color = theme.textMuted, lineHeight = 17.sp)
        Spacer(Modifier.height(10.dp))
        SecondaryActionButton(
            text = buttonLabel,
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            containerColor = theme.barBg.copy(alpha = 0.72f),
        )
    }
}

@Composable
private fun ImportJsonOptionsDialog(
    onDismiss: () -> Unit,
    onConfirm: (clearPortfolio: Boolean, clearLedger: Boolean) -> Unit,
) {
    var clearPortfolio by remember { mutableStateOf(false) }
    var clearLedger by remember { mutableStateOf(false) }
    AppDialog(
        title = "导入完整 JSON",
        subtitle = "先选择导入方式（合并或清空），再通过系统文件选择器挑选 JSON 文件。",
        onDismiss = onDismiss,
        confirmText = "选择 JSON 文件",
        onConfirm = { onConfirm(clearPortfolio, clearLedger) },
    ) {
        JsonImportOptions(
            clearPortfolio = clearPortfolio,
            clearLedger = clearLedger,
            onChange = { portfolio, ledger ->
                clearPortfolio = portfolio
                clearLedger = ledger
            },
        )
    }
}

/** JSON 导入方式选项：设置页对话框与外部文件确认弹窗共用。 */
private enum class JsonImportMode(val clearPortfolio: Boolean, val clearLedger: Boolean) {
    MERGE(false, false),
    CLEAR_PORTFOLIO(true, false),
    CLEAR_LEDGER(false, true),
    CLEAR_ALL(true, true),
}

/** JSON 导入方式选项：互斥单选，覆盖合并 / 清空证券 / 清空账本 / 清空全部。 */
@Composable
internal fun JsonImportOptions(
    clearPortfolio: Boolean,
    clearLedger: Boolean,
    onChange: (clearPortfolio: Boolean, clearLedger: Boolean) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val selectedMode = JsonImportMode.entries.firstOrNull {
        it.clearPortfolio == clearPortfolio && it.clearLedger == clearLedger
    } ?: JsonImportMode.MERGE
    OptionRadioRow(
        selected = selectedMode == JsonImportMode.MERGE,
        title = "合并导入（推荐）",
        description = "保留本地已有数据，按主键 / 唯一键合并覆盖同项。",
        onSelect = { onChange(false, false) },
    )
    OptionRadioRow(
        selected = selectedMode == JsonImportMode.CLEAR_PORTFOLIO,
        title = "清空证券数据后导入",
        description = "先清空 assets、holdings、snapshots、income_periods、quarterly_reports、fx_rates、quotes、dividends、dividend_fetch_meta 九张表。",
        onSelect = { onChange(true, false) },
    )
    OptionRadioRow(
        selected = selectedMode == JsonImportMode.CLEAR_LEDGER,
        title = "清空账本数据后导入",
        description = "先清空本地账户、分类与流水，再写入 JSON 的 ledger_extension（若文件不含账本扩展，将只剩空账本）。",
        onSelect = { onChange(false, true) },
    )
    OptionRadioRow(
        selected = selectedMode == JsonImportMode.CLEAR_ALL,
        title = "清空全部数据后导入",
        description = "先清空证券九张表与本地账本，再整体写入 JSON；不可撤销，请先确认已有备份。",
        onSelect = { onChange(true, true) },
    )
    val summary = when (selectedMode) {
        JsonImportMode.MERGE -> "当前方式：合并导入，不会删除任何本地数据。"
        JsonImportMode.CLEAR_ALL -> "当前方式：清空证券数据与账本数据后导入，不可撤销，请确认已有备份。"
        JsonImportMode.CLEAR_PORTFOLIO -> "当前方式：清空证券数据后导入，账本数据保留并合并。"
        JsonImportMode.CLEAR_LEDGER -> "当前方式：清空账本数据后导入，证券数据保留并合并。"
    }
    InfoBanner(text = summary, color = if (selectedMode == JsonImportMode.MERGE) theme.primary else theme.expense)
    Text(
        text = "完整 JSON 会先整体解析校验，再在单个数据库事务中写入；解析失败不会改动本地数据。",
        style = MaterialTheme.typography.labelSmall,
        color = theme.textMuted,
    )
}

/** 互斥选项行：整行与单选按钮都可命中，不存在选中后无法切换的死区。 */
@Composable
internal fun OptionRadioRow(
    selected: Boolean,
    title: String,
    description: String,
    onSelect: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) theme.barBg else theme.trackGray.copy(alpha = 0.45f))
            .border(
                width = 1.dp,
                color = if (selected) theme.primary.copy(alpha = 0.38f) else Color.Transparent,
                shape = shape,
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Spacer(Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = theme.inkPrimary)
            Text(description, style = MaterialTheme.typography.labelSmall, color = theme.textMuted, lineHeight = 15.sp)
        }
    }
}

@Composable
private fun CsvImportAccountDialog(
    accounts: List<Account>,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit,
) {
    var selectedId by rememberSaveable {
        mutableStateOf(accounts.firstOrNull { !it.archived }?.id ?: accounts.firstOrNull()?.id ?: -1L)
    }
    val selected = accounts.firstOrNull { it.id == selectedId }
    AppDialog(
        title = "导入账单 CSV",
        subtitle = "先选择入账账户，再通过系统文件选择器挑选 CSV 文件。",
        onDismiss = onDismiss,
        confirmText = "选择 CSV 文件",
        confirmEnabled = selected != null,
        onConfirm = { selected?.let { onConfirm(it.id) } },
    ) {
        CsvImportAccountOptions(
            accounts = accounts,
            selectedId = selectedId,
            onSelect = { selectedId = it },
        )
    }
}

/** CSV 入账账户选择与说明：设置页对话框与外部文件确认弹窗共用。 */
@Composable
internal fun CsvImportAccountOptions(
    accounts: List<Account>,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val selected = accounts.firstOrNull { it.id == selectedId }
    if (accounts.isEmpty()) {
        InfoBanner(text = "当前没有可用账户，请先在「账户」页新建账户。", color = theme.expense)
    } else {
        PickerField(
            label = "入账账户（账单账户名匹配不到时使用）",
            options = accounts,
            selected = selected,
            optionLabel = { "${it.name} · ${it.currency} · ${accountTypeLabel(it.type)}${if (it.archived) " · 已归档" else ""}" },
            onSelect = { onSelect(it.id) },
        )
    }
    InfoBanner(
        text = "导入时优先匹配账单中的「账户」列；匹配不到则使用上方所选账户。支持微信支付账单、支付宝账单与本应用导出的收支流水 CSV；自动识别 UTF-8 / GB18030 编码，重复流水自动跳过。",
        color = theme.primary,
    )
    Text(
        text = "识别不出的账户、非法金额或缺失类别会写入告警；导入结果会在完成后弹窗展示。",
        style = MaterialTheme.typography.labelSmall,
        color = theme.textMuted,
    )
}

private fun csvFormatLabel(format: CsvFormat): String = when (format) {
    CsvFormat.CARD_LEDGER -> "本应用账本 CSV"
    CsvFormat.WECHAT_PAY -> "微信支付账单"
    CsvFormat.ALIPAY -> "支付宝账单"
    CsvFormat.GENERIC -> "通用表格 CSV"
}

@Composable
fun CsvImportReportDialog(report: CsvImportReport, onDismiss: () -> Unit) {
    val theme = LocalLedgerTheme.current
    AppDialog(
        title = "CSV 导入结果",
        subtitle = "解析完成并已写入本地账本",
        onDismiss = onDismiss,
        confirmText = "知道了",
        onConfirm = onDismiss,
        dismissText = "关闭",
    ) {
        InfoBanner(text = "识别格式：${csvFormatLabel(report.format)}（${report.format.name}）", color = theme.primary)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(label = "成功导入", value = report.importedCount.toString(), modifier = Modifier.weight(1f), valueColor = theme.income, containerColor = theme.income.copy(alpha = 0.09f), valueStyle = MaterialTheme.typography.titleLarge)
            StatTile(label = "去重跳过", value = report.duplicateSkipped.toString(), modifier = Modifier.weight(1f), valueColor = theme.primary, valueStyle = MaterialTheme.typography.titleLarge)
            StatTile(label = "无效跳过", value = report.invalidSkipped.toString(), modifier = Modifier.weight(1f), valueColor = theme.warning, containerColor = theme.warning.copy(alpha = 0.09f), valueStyle = MaterialTheme.typography.titleLarge)
        }
        Text("告警（${report.warnings.size}）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = theme.inkPrimary)
        if (report.warnings.isEmpty()) {
            Text("无告警，全部可识别流水已处理。", style = MaterialTheme.typography.bodySmall, color = theme.textMuted)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                report.warnings.forEach { warning ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text("•", style = MaterialTheme.typography.bodySmall, color = theme.warning)
                        Spacer(Modifier.width(6.dp))
                        Text(warning, style = MaterialTheme.typography.bodySmall, color = theme.textMuted, lineHeight = 17.sp)
                    }
                }
            }
        }
    }
}
