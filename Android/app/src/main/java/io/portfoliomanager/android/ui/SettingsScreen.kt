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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.portfoliomanager.android.data.CsvFormat
import io.portfoliomanager.android.data.CsvImportReport
import io.portfoliomanager.android.data.XlsxImportReport
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.DefaultCatalog
import io.portfoliomanager.android.domain.UiDensity
import io.portfoliomanager.android.ui.theme.LedgerDimens
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import io.portfoliomanager.android.BuildConfig
import io.portfoliomanager.android.ui.theme.LedgerThemePreset
import io.portfoliomanager.android.ui.theme.LocalLedgerSpacing
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import io.portfoliomanager.android.ui.theme.ledgerThemeTokens

/** 设置页：现代 iOS 分组列表架构（本地安全概览、外观与密度、同步与迁移、多币种汇率与文件权限）。 */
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
    onCheckUpdate: () -> Unit = {},
) {
    val context = LocalContext.current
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
        modifier = Modifier
            .fillMaxSize()
            .background(theme.pageBg)
            .navigationBarsPadding(),
        contentPadding = PaddingValues(
            start = spacing.screenHorizontal,
            end = spacing.screenHorizontal,
            bottom = LedgerDimens.ScrollBottomClearance,
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
    ) {
        item(key = "settings-title") {
            Column(modifier = Modifier.statusBarsPadding().padding(top = 10.dp, bottom = 2.dp)) {
                Text(
                    text = "设置",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = theme.inkPrimary,
                )
                Text(
                    text = "本机离线优先 · 按需拉取公开行情与汇率",
                    style = MaterialTheme.typography.bodySmall,
                    color = theme.textMuted,
                )
            }
        }

        // ---- 安全与数据概览卡 ----
        item(key = "settings-security") {
            SectionCard(containerColor = theme.securityCardBg, contentPadding = PaddingValues(15.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(theme.securityCardAccent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Lock,
                            contentDescription = null,
                            tint = theme.securityCardAccent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(11.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "本机 SQLite 存储 · 持仓绝不上传",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = theme.securityCardAccent,
                        )
                        Text(
                            text = "联网仅用于按需拉取 Yahoo / 天天基金公开行情与汇率",
                            style = MaterialTheme.typography.labelSmall,
                            color = theme.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(
                        label = "账户",
                        value = accounts.size.toString(),
                        modifier = Modifier.weight(1f),
                        containerColor = theme.securityTileBg,
                        labelColor = theme.textSecondary,
                        valueColor = theme.inkPrimary,
                        valueStyle = MaterialTheme.typography.titleLarge,
                    )
                    StatTile(
                        label = "流水",
                        value = state.activeTransactions.size.toString(),
                        modifier = Modifier.weight(1f),
                        containerColor = theme.securityTileBg,
                        labelColor = theme.textSecondary,
                        valueColor = theme.inkPrimary,
                        valueStyle = MaterialTheme.typography.titleLarge,
                    )
                    StatTile(
                        label = "持仓",
                        value = state.snapshot.holdings.size.toString(),
                        modifier = Modifier.weight(1f),
                        containerColor = theme.securityTileBg,
                        labelColor = theme.textSecondary,
                        valueColor = theme.inkPrimary,
                        valueStyle = MaterialTheme.typography.titleLarge,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(theme.securityTileBg)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("设备 ID", style = MaterialTheme.typography.labelSmall, color = theme.textSecondary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = state.snapshot.syncMeta.deviceId.ifBlank { "—" },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = theme.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // ---- 外观与显示密度 ----
        item(key = "settings-theme") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GroupSectionLabel("外观与体验")
                SectionCard(contentPadding = PaddingValues(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LedgerThemePreset.entries.toList().chunked(2).forEach { rowPresets ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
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
                    val currentDensity = UiDensity.fromId(state.snapshot.syncMeta.uiDensity)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "显示密度",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = theme.inkPrimary,
                            )
                            Text(
                                text = currentDensity.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.textMuted,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        LedgerSegmentedControl(
                            options = UiDensity.entries,
                            selected = currentDensity,
                            labelOf = { it.label },
                            onSelect = { onSelectUiDensity(it.id) },
                            modifier = Modifier.width(136.dp),
                        )
                    }
                }
            }
        }

        // ---- 数据同步与迁移（现代分组列表，告别全宽大按钮墙） ----
        item(key = "settings-sync-and-migration") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GroupSectionLabel("数据同步与备份")
                SectionCard(contentPadding = PaddingValues(0.dp)) {
                    SettingsListRow(
                        title = "局域网扫码同步",
                        subtitle = "与 Mac 端同 Wi-Fi 互传投资持仓、策略分组与行情",
                        iconTint = theme.primary,
                        leading = {
                            Icon(Icons.Filled.Refresh, contentDescription = null, tint = theme.primary, modifier = Modifier.size(18.dp))
                        },
                        trailing = {
                            Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = theme.textMuted, modifier = Modifier.size(19.dp))
                        },
                        onClick = onOpenLanSync,
                    )
                    InsetRowDivider()
                    SettingsListRow(
                        title = "导入 iOS 记账本（Budget.xlsx）",
                        subtitle = "支持多账本、转账、退款与手续费无损迁移",
                        iconTint = theme.income,
                        leading = {
                            Icon(Icons.Filled.List, contentDescription = null, tint = theme.income, modifier = Modifier.size(18.dp))
                        },
                        trailing = {
                            Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = theme.textMuted, modifier = Modifier.size(19.dp))
                        },
                        onClick = { showXlsxImportOptions = true },
                    )
                    InsetRowDivider()
                    SettingsListRow(
                        title = "完整备份 JSON（Schema v12）",
                        subtitle = "导出或恢复全部证券资产、每日净值快照、策略分组与账本流水",
                        iconTint = theme.primary,
                        leading = {
                            Icon(Icons.Filled.Share, contentDescription = null, tint = theme.primary, modifier = Modifier.size(18.dp))
                        },
                        trailing = {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                SettingsActionChip("导出", onClick = safActions.exportBackupJson)
                                SettingsActionChip("导入", primary = true, onClick = { showImportJsonOptions = true })
                            }
                        },
                    )
                    InsetRowDivider()
                    SettingsListRow(
                        title = "账单与持仓 CSV",
                        subtitle = "兼容微信、支付宝与 Excel（UTF-8 BOM）",
                        iconTint = theme.warning,
                        leading = {
                            Icon(Icons.Filled.Build, contentDescription = null, tint = theme.warning, modifier = Modifier.size(18.dp))
                        },
                        trailing = {
                            SettingsActionChip("导入", primary = true, onClick = { showCsvAccountPicker = true })
                        },
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 60.dp, end = 14.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SettingsActionChip("导出流水 CSV", onClick = safActions.exportTransactionsCsv)
                        SettingsActionChip("导出持仓 CSV", onClick = safActions.exportHoldingsCsv)
                    }
                }
                if (accounts.isEmpty()) {
                    InfoBanner(text = "当前没有可用账户：请先在「账户」页新建账户，再进行 CSV 账单导入。", color = theme.expense)
                }
            }
        }

        // ---- 多币种与汇率 ----
        item(key = "settings-currency") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GroupSectionLabel("多币种与汇率")
                SectionCard(contentPadding = PaddingValues(14.dp)) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        DefaultCatalog.currencies.forEach { info ->
                            QuickChip(
                                label = "${info.code} ${info.displayName}",
                                selected = info.code == state.displayCurrency,
                                onClick = { onSetDisplayCurrency(info.code) },
                            )
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = theme.hairline)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "汇率管理",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = theme.inkPrimary,
                            )
                            Text(
                                text = "已保存 ${state.snapshot.fxRates.size} 条兑 CNY 汇率",
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.textMuted,
                            )
                        }
                        SettingsActionChip(
                            label = if (state.syncingMarket) "更新中" else "联网更新",
                            onClick = { if (!state.syncingMarket) onRefreshFx() },
                        )
                        SettingsActionChip(
                            label = "编辑",
                            primary = true,
                            onClick = { showFxDialog = true },
                        )
                    }
                    if (state.missingFxCurrencies.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        InfoBanner(
                            text = "缺少汇率：${state.missingFxCurrencies.sorted().joinToString("、")}，按 1:1 估算",
                            color = theme.warning,
                        )
                    }
                }
            }
        }

        // ---- 文件权限与外部导入 ----
        item(key = "settings-file-access") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GroupSectionLabel("文件权限与导入")
                SectionCard(contentPadding = PaddingValues(0.dp)) {
                    SettingsListRow(
                        title = "本机文件读取权限",
                        subtitle = if (safActions.hasFileAccessPermission) {
                            "已授权 · 支持国产机 file:// 分享直导"
                        } else {
                            "未授权 · 微信/QQ 分享直导与系统选择器仍可用"
                        },
                        trailing = {
                            if (safActions.hasFileAccessPermission) {
                                Pill(text = "已授权", color = theme.income)
                            } else {
                                SettingsActionChip("去授权", primary = true, onClick = safActions.requestFileAccessPermission)
                            }
                        },
                    )
                    InsetRowDivider()
                    SettingsListRow(
                        title = "系统文件选择器（备选）",
                        subtitle = "直接挑选 JSON / Budget.xlsx / 账单 CSV 导入",
                        trailing = {
                            Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = theme.textMuted, modifier = Modifier.size(19.dp))
                        },
                        onClick = safActions.openWithSystemPicker,
                    )
                }
            }
        }

        // ---- 关于与更新 ----
        item(key = "settings-about-update") {
            val upd = state.updateState
            val subtitle = when {
                upd.checking -> "正在检查新版本…"
                upd.available && upd.latestTag != null -> "发现新版本 ${upd.latestTag}（点按前往下载页）"
                upd.errorMessage != null -> "检查失败：${upd.errorMessage}（点按重试）"
                upd.latestTag != null -> "已是最新版本（当前 v${BuildConfig.VERSION_NAME}）"
                else -> "当前版本 v${BuildConfig.VERSION_NAME} · 点按检查更新"
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GroupSectionLabel("关于与更新")
                SectionCard(contentPadding = PaddingValues(0.dp)) {
                    SettingsListRow(
                        title = "检查应用更新",
                        subtitle = subtitle,
                        iconTint = if (upd.available) theme.expense else theme.primary,
                        leading = {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = null,
                                tint = if (upd.available) theme.expense else theme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        trailing = {
                            if (upd.available && upd.latestTag != null) {
                                Pill(text = upd.latestTag, color = theme.expense)
                            } else {
                                Icon(
                                    Icons.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = theme.textMuted,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        },
                        onClick = {
                            val url = upd.releaseUrl
                            if (upd.available && !url.isNullOrBlank()) {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }
                            } else if (!upd.checking) {
                                onCheckUpdate()
                            }
                        },
                    )
                }
            }
        }

        item(key = "settings-footnote") {
            Text(
                text = "所有数据仅存本机，建议定期导出 JSON 备份。",
                style = MaterialTheme.typography.labelSmall,
                color = theme.textMuted,
                modifier = Modifier.padding(horizontal = 6.dp),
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

/** 设置页行尾紧凑操作胶囊：主操作实心高亮，次操作浅色描边。 */
@Composable
private fun SettingsActionChip(
    label: String,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = if (primary) theme.primary else theme.barBg,
        border = if (primary) null else BorderStroke(1.dp, theme.hairline),
        shadowElevation = 0.dp,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (primary) MaterialTheme.colorScheme.onPrimary else theme.primary,
            maxLines = 1,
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
