@file:OptIn(ExperimentalMaterial3Api::class)

package io.portfoliomanager.android.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.portfoliomanager.android.domain.Conversion
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.domain.ValuationEngine
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

/** 卡片式转账弹窗：转出/转入账户、金额、跨币种到账金额与隐含汇率、日期与备注。 */
@Composable
fun TransferSheet(
    state: MainUiState,
    onDismiss: () -> Unit,
    onSave: (LedgerTransaction, (Boolean) -> Unit) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val accounts = state.activeAccounts
    var fromId by remember {
        mutableStateOf(accounts.firstOrNull { it.type != io.portfoliomanager.android.domain.AccountType.CREDIT }?.id ?: accounts.firstOrNull()?.id)
    }
    var toId by remember {
        mutableStateOf(accounts.firstOrNull { it.id != fromId }?.id)
    }
    var amountText by remember { mutableStateOf("") }
    var toAmountText by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf(state.todayDate.ifBlank { LocalDate.now().toString() }) }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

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
        val tx = LedgerTransaction(
            id = 0L,
            uuid = UUID.randomUUID().toString(),
            txType = TxType.TRANSFER,
            accountId = from.id,
            toAccountId = to.id,
            categoryId = null,
            amount = amount,
            currency = from.currency.trim().uppercase(Locale.ROOT),
            toAmount = toAmount,
            toCurrency = toCurrency,
            date = date,
            timestampMillis = timestampForDate(date, nowMillis),
            note = note.trim(),
            updatedAt = nowMillis,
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
                modifier = Modifier.fillMaxWidth().heightIn(max = 700.dp),
                shape = RoundedCornerShape(24.dp),
                color = theme.surface,
                contentColor = theme.inkPrimary,
                tonalElevation = 0.dp,
                shadowElevation = 10.dp,
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("转账", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = theme.inkPrimary)
                            Text("账户之间划转，不计入收支统计", style = MaterialTheme.typography.bodySmall, color = theme.textMuted)
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Filled.Close, contentDescription = "关闭", tint = theme.textMuted)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Column(
                        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (accounts.size < 2) {
                            InfoBanner(text = "至少需要两个可用账户才能转账，请先在「账户」页新建。", color = theme.expense)
                        }
                        FieldLabel("转出账户")
                        TransferAccountList(
                            accounts = accounts,
                            selectedId = fromId,
                            onSelect = { picked ->
                                fromId = picked.id
                                if (toId == picked.id) toId = accounts.firstOrNull { it.id != picked.id }?.id
                                error = null
                            },
                        )
                        FieldLabel("转入账户")
                        TransferAccountList(
                            accounts = accounts.filter { it.id != fromId },
                            selectedId = toId,
                            onSelect = { picked ->
                                toId = picked.id
                                error = null
                            },
                        )
                        LedgerTextField(
                            value = amountText,
                            onValueChange = { amountText = sanitizeDecimalInput(it); error = null },
                            label = "转账金额（${fromAccount?.currency ?: "CNY"}）",
                            placeholder = "0",
                            keyboardType = KeyboardType.Decimal,
                        )
                        if (crossCurrency) {
                            LedgerTextField(
                                value = toAmountText,
                                onValueChange = { toAmountText = sanitizeDecimalInput(it); error = null },
                                label = "转入金额（${toAccount?.currency}，留空按隐含汇率）",
                                placeholder = impliedAmount?.let { plainNumber(it) } ?: "0",
                                keyboardType = KeyboardType.Decimal,
                            )
                            Surface(shape = RoundedCornerShape(14.dp), color = theme.barBg) {
                                Text(
                                    text = buildString {
                                        val fromCode = fromAccount?.currency?.uppercase(Locale.ROOT) ?: ""
                                        val toCode = toAccount?.currency?.uppercase(Locale.ROOT) ?: ""
                                        append("隐含汇率：1 $fromCode ≈ ${effectiveRate?.let { formatRate(it, 6) } ?: "--"} $toCode")
                                        if (toAmountText.isBlank() && impliedConversion?.hasMissingFx == true) {
                                            append("（缺少汇率，按 1:1 估算）")
                                        }
                                        if (toAmountText.isNotBlank()) {
                                            append("；预计到账 ${formatTrimMoney(effectiveToAmount ?: 0.0, toCode)}")
                                        }
                                    },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = theme.primary,
                                )
                            }
                        }
                        QuickDateField(value = dateText, onValueChange = { dateText = it; error = null }, label = "转账日期")
                        LedgerTextField(
                            value = note,
                            onValueChange = { note = it },
                            label = "备注（可选）",
                            placeholder = "例如：信用卡还款",
                        )
                        error?.let { message -> InfoBanner(text = message, color = theme.expense) }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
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
}

@Composable
private fun TransferAccountList(
    accounts: List<io.portfoliomanager.android.domain.Account>,
    selectedId: Long?,
    onSelect: (io.portfoliomanager.android.domain.Account) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    if (accounts.isEmpty()) {
        EmptyHint("暂无可选账户")
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        accounts.forEach { item ->
            val selected = item.id == selectedId
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelect(item) },
                shape = RoundedCornerShape(12.dp),
                color = if (selected) theme.barBg else theme.trackGray.copy(alpha = 0.65f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AccountIcon(account = item, size = 30.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) theme.primary else theme.inkPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${accountTypeLabel(item.type)} · ${item.currency}",
                        style = MaterialTheme.typography.labelSmall,
                        color = theme.textMuted,
                    )
                }
            }
        }
    }
}
