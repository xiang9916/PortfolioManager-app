@file:OptIn(ExperimentalMaterial3Api::class)

package io.portfoliomanager.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Conversion
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.domain.ValuationEngine
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

private enum class TransferPickerSlot { FROM, TO }

/** 现代双账户卡片式转账弹窗：转出 ⇄ 转入一键互换 + 弹窗选账户，首屏直达金额与汇率。 */
@Composable
fun TransferSheet(
    state: MainUiState,
    onDismiss: () -> Unit,
    onSave: (LedgerTransaction, (Boolean) -> Unit) -> Unit,
    existing: LedgerTransaction? = null,
    onDelete: ((LedgerTransaction) -> Unit)? = null,
) {
    val theme = LocalLedgerTheme.current
    val accounts = state.snapshot.accounts.filter { it.deletedAt == null }
    var fromId by remember(existing?.id) {
        mutableStateOf(
            existing?.accountId
                ?: accounts.firstOrNull { it.type != AccountType.CREDIT }?.id
                ?: accounts.firstOrNull()?.id,
        )
    }
    var toId by remember(existing?.id) {
        mutableStateOf(existing?.toAccountId ?: accounts.firstOrNull { it.id != fromId }?.id)
    }
    var pickingSlot by remember { mutableStateOf<TransferPickerSlot?>(null) }
    var amountText by remember(existing?.id) {
        mutableStateOf(existing?.amount?.let(::plainNumber) ?: "")
    }
    var toAmountText by remember(existing?.id) {
        mutableStateOf(existing?.toAmount?.let(::plainNumber) ?: "")
    }
    var dateText by remember(existing?.id) {
        mutableStateOf(existing?.date ?: state.todayDate.ifBlank { LocalDate.now().toString() })
    }
    var note by remember(existing?.id) { mutableStateOf(existing?.note ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val fromAccount = accounts.firstOrNull { it.id == fromId }
    val toAccount = accounts.firstOrNull { it.id == toId }
    val parsedAmount = parseAmount(amountText)
    val crossCurrency = fromAccount != null && toAccount != null &&
        !fromAccount.currency.equals(toAccount.currency, ignoreCase = true)
    val impliedConversion: Conversion? = if (crossCurrency && parsedAmount != null && parsedAmount > 0.0) {
        ValuationEngine.convert(parsedAmount, fromAccount!!.currency, toAccount!!.currency, state.fxRates)
    } else {
        null
    }
    val impliedAmount = impliedConversion?.amount
    val typedToAmount = parseAmount(toAmountText)
    val effectiveToAmount = typedToAmount ?: impliedAmount
    val effectiveRate = if (parsedAmount != null && parsedAmount > 0.0 && effectiveToAmount != null) {
        effectiveToAmount / parsedAmount
    } else {
        null
    }

    fun submitTransfer() {
        val from = fromAccount
        val to = toAccount
        if (from == null) {
            error = "请选择转出账户"
            return
        }
        if (to == null) {
            error = "请选择转入账户"
            return
        }
        if (from.id == to.id) {
            error = "转入账户不能与转出账户相同"
            return
        }
        val amount = parseAmount(amountText)
        if (amount == null || amount <= 0.0) {
            error = "请输入大于 0 的转账金额"
            return
        }
        val date = dateText.trim()
        if (!isValidDate(date)) {
            error = "日期格式应为 YYYY-MM-DD"
            return
        }
        var toAmount: Double? = null
        var toCurrency: String? = null
        if (!from.currency.equals(to.currency, ignoreCase = true)) {
            if (toAmountText.isNotBlank() && (typedToAmount == null || typedToAmount <= 0.0)) {
                error = "转入金额必须大于 0"
                return
            }
            val converted = typedToAmount ?: impliedAmount
            if (converted == null || !converted.isFinite() || converted <= 0.0) {
                error = "无法估算转入金额，请手动填写"
                return
            }
            toAmount = converted
            toCurrency = to.currency.trim().uppercase(Locale.ROOT)
        }
        val nowMillis = System.currentTimeMillis()
        val base = existing
        val tx = LedgerTransaction(
            id = base?.id ?: 0L,
            uuid = base?.uuid?.ifBlank { null } ?: UUID.randomUUID().toString(),
            txType = TxType.TRANSFER,
            accountId = from.id,
            toAccountId = to.id,
            categoryId = null,
            amount = amount,
            currency = from.currency.trim().uppercase(Locale.ROOT),
            toAmount = toAmount,
            toCurrency = toCurrency,
            date = date,
            timestampMillis = if (base != null && base.date == date) {
                base.timestampMillis
            } else {
                timestampForDate(date, nowMillis)
            },
            note = note.trim(),
            tags = base?.tags ?: emptyList(),
            updatedAt = nowMillis,
            bookId = null,
            accountAmount = null,
        )
        error = null
        saving = true
        onSave(tx) { success ->
            saving = false
            if (success) onDismiss()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 680.dp),
                shape = RoundedCornerShape(24.dp),
                color = theme.surface,
                contentColor = theme.inkPrimary,
                tonalElevation = 0.dp,
                shadowElevation = 10.dp,
                border = BorderStroke(1.dp, theme.hairline),
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (existing == null) "账户转账" else "编辑转账",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = theme.inkPrimary,
                            )
                            Text(
                                text = "账户间资金划转，不计入日常收支统计",
                                style = MaterialTheme.typography.bodySmall,
                                color = theme.textMuted,
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Filled.Close, contentDescription = "关闭", tint = theme.textMuted)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (accounts.size < 2) {
                            InfoBanner(text = "至少需要两个可用账户才能转账，请先在「账户」页新建。", color = theme.expense)
                        }
                        // 转出 ⇄ 转入 一体化选择卡
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TransferSlotCard(
                                label = "转出",
                                account = fromAccount,
                                modifier = Modifier.weight(1f),
                                onClick = { if (accounts.isNotEmpty()) pickingSlot = TransferPickerSlot.FROM },
                            )
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(theme.barBg)
                                    .clickable(enabled = fromId != null && toId != null) {
                                        val prevFrom = fromId
                                        fromId = toId
                                        toId = prevFrom
                                        toAmountText = ""
                                        error = null
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                SwapArrowsGlyph(tint = theme.primary, size = 18.dp)
                            }
                            TransferSlotCard(
                                label = "转入",
                                account = toAccount,
                                modifier = Modifier.weight(1f),
                                onClick = { if (accounts.isNotEmpty()) pickingSlot = TransferPickerSlot.TO },
                            )
                        }

                        LedgerTextField(
                            value = amountText,
                            onValueChange = { amountText = sanitizeDecimalInput(it); error = null },
                            label = "转账金额（${fromAccount?.currency ?: "CNY"}）",
                            placeholder = "0.00",
                            keyboardType = KeyboardType.Decimal,
                        )

                        if (crossCurrency) {
                            LedgerTextField(
                                value = toAmountText,
                                onValueChange = { toAmountText = sanitizeDecimalInput(it); error = null },
                                label = "到账金额（${toAccount?.currency}，留空按汇率估算）",
                                placeholder = impliedAmount?.let { plainNumber(it) } ?: "0.00",
                                keyboardType = KeyboardType.Decimal,
                            )
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = theme.barBg,
                            ) {
                                Text(
                                    text = buildString {
                                        val fromCode = fromAccount?.currency?.uppercase(Locale.ROOT) ?: ""
                                        val toCode = toAccount?.currency?.uppercase(Locale.ROOT) ?: ""
                                        append("隐含汇率：1 $fromCode ≈ ${effectiveRate?.let { formatRate(it, 6) } ?: "--"} $toCode")
                                        if (toAmountText.isBlank() && impliedConversion?.hasMissingFx == true) {
                                            append("（缺汇率按 1:1 估算）")
                                        }
                                        if (toAmountText.isNotBlank()) {
                                            append(" · 到账 ${formatTrimMoney(effectiveToAmount ?: 0.0, toCode)}")
                                        }
                                    },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = theme.primary,
                                )
                            }
                        }

                        QuickDateField(
                            value = dateText,
                            onValueChange = { dateText = it; error = null },
                            label = "转账日期",
                        )
                        LedgerTextField(
                            value = note,
                            onValueChange = { note = it },
                            label = "备注（可选）",
                            placeholder = "例如：信用卡还款、证券入金",
                        )
                        error?.let { message -> InfoBanner(text = message, color = theme.expense) }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (existing != null && onDelete != null) {
                            SecondaryActionButton(
                                text = "删除",
                                onClick = { confirmDelete = true },
                                contentColor = theme.expense,
                            )
                        }
                        SecondaryActionButton(
                            text = "取消",
                            onClick = onDismiss,
                            contentColor = theme.textMuted,
                            containerColor = theme.trackGray,
                        )
                        Spacer(Modifier.weight(1f))
                        PrimaryActionButton(
                            text = if (saving) "保存中…" else "确认转账",
                            onClick = { submitTransfer() },
                            enabled = !saving && accounts.size >= 2,
                        )
                    }
                }
            }
        }
    }

    if (confirmDelete && existing != null) {
        ConfirmDialog(
            title = "删除这笔转账？",
            message = "删除后两个资金账户的余额将按转账前状态重新计算，且无法在界面中恢复。",
            onConfirm = {
                confirmDelete = false
                onDelete?.invoke(existing)
                onDismiss()
            },
            onDismiss = { confirmDelete = false },
        )
    }

    pickingSlot?.let { slot ->
        val candidates = if (slot == TransferPickerSlot.TO) {
            accounts.filter { it.id != fromId }
        } else {
            accounts
        }
        val currentSelectedId = if (slot == TransferPickerSlot.FROM) fromId else toId
        AppDialog(
            title = if (slot == TransferPickerSlot.FROM) "选择转出账户" else "选择转入账户",
            onDismiss = { pickingSlot = null },
            onConfirm = null,
            dismissText = "关闭",
            maxHeight = 520.dp,
        ) {
            if (candidates.isEmpty()) {
                EmptyHint("暂无可选账户")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    candidates.forEach { item ->
                        val selected = item.id == currentSelectedId
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (slot == TransferPickerSlot.FROM) {
                                        fromId = item.id
                                        if (toId == item.id) {
                                            toId = accounts.firstOrNull { it.id != item.id }?.id
                                        }
                                    } else {
                                        toId = item.id
                                    }
                                    toAmountText = ""
                                    error = null
                                    pickingSlot = null
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) theme.barBg else theme.trackGray.copy(alpha = 0.55f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AccountIcon(account = item, size = 32.dp)
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (selected) theme.primary else theme.inkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${accountTypeLabel(item.type)} · ${item.currency}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = theme.textMuted,
                                    )
                                }
                                if (selected) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = "已选",
                                        tint = theme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferSlotCard(
    label: String,
    account: Account?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = theme.trackGray.copy(alpha = if (theme.isDark) 0.55f else 0.65f),
        border = BorderStroke(1.dp, theme.hairline),
    ) {
        Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = theme.textMuted,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    contentDescription = "切换账户",
                    tint = theme.textMuted,
                    modifier = Modifier.size(15.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (account != null) {
                    AccountIcon(account = account, size = 24.dp)
                    Spacer(Modifier.width(7.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = account?.name ?: "请选择",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = theme.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = account?.currency ?: "--",
                        style = MaterialTheme.typography.labelSmall,
                        color = theme.textMuted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
