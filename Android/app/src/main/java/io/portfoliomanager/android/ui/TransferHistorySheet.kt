package io.portfoliomanager.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.domain.ValuationEngine
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import io.portfoliomanager.android.ui.theme.parseHexColor
import java.util.Locale

/** 全局账户间转账记录：跨账本共享、不归属任何账本；支持点击编辑与删除。 */
@Composable
fun TransferHistorySheet(
    state: MainUiState,
    onDismiss: () -> Unit,
    onEditTransfer: (LedgerTransaction) -> Unit,
    onDeleteTransfer: (LedgerTransaction) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val transfers = state.globalTransfers
    var deleteTarget by remember { mutableStateOf<LedgerTransaction?>(null) }

    AppDialog(
        title = "转账记录",
        subtitle = "全局资金账户间转账，不归属于任何账本；点击任意记录可编辑。",
        onDismiss = onDismiss,
        onConfirm = null,
        dismissText = "关闭",
        maxHeight = 700.dp,
    ) {
        if (transfers.isEmpty()) {
            EmptyHint("还没有账户间转账记录。")
        }
        transfers.forEach { tx ->
            val from = state.accountsById[tx.accountId]
            val to = tx.toAccountId?.let { state.accountsById[it] }
            val fromName = from?.name ?: "未知账户"
            val toName = to?.name ?: "未知账户"
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = theme.trackGray.copy(alpha = 0.40f),
                border = BorderStroke(0.75.dp, theme.hairline),
            ) {
                Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onEditTransfer(tx) },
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
                        Spacer(Modifier.width(9.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "$fromName → $toName",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = theme.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = buildString {
                                    append(tx.date)
                                    if (tx.note.isNotBlank()) append(" · ${tx.note}")
                                    if (!tx.toCurrency.isNullOrBlank() &&
                                        tx.toCurrency.uppercase(Locale.ROOT) != tx.currency.uppercase(Locale.ROOT)
                                    ) {
                                        append(" · 到账 ${formatTrimMoney(tx.toAmount ?: tx.amount, tx.toCurrency)}")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.textMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = formatTrimMoney(tx.amount, tx.currency),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = theme.primary,
                            maxLines = 1,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Text(
                            text = "删除",
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { deleteTarget = tx }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = theme.expense,
                        )
                    }
                }
            }
        }
    }

    deleteTarget?.let { tx ->
        ConfirmDialog(
            title = "删除这笔转账？",
            message = "删除后两个资金账户的余额将按转账前状态重新计算，且无法在界面中恢复。",
            onConfirm = {
                deleteTarget = null
                onDeleteTransfer(tx)
            },
            onDismiss = { deleteTarget = null },
        )
    }
}

/** 单个资金账户流水：全部跨账本收支（含所属账本与账户实际扣/入额）及全局转账，均支持点击编辑。 */
@Composable
fun AccountFlowHistorySheet(
    state: MainUiState,
    account: Account,
    onDismiss: () -> Unit,
    onEditAccount: () -> Unit,
    onEditTransaction: (LedgerTransaction) -> Unit,
    onEditTransfer: (LedgerTransaction) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val entries = remember(state.snapshot.transactions, account.id) {
        state.snapshot.transactions
            .filter { tx ->
                tx.deletedAt == null && (
                    tx.accountId == account.id ||
                        (tx.txType == TxType.TRANSFER && tx.toAccountId == account.id)
                    )
            }
            .sortedWith(compareByDescending<LedgerTransaction> { it.date }.thenByDescending { it.timestampMillis })
    }

    AppDialog(
        title = "${account.name} · 账户流水",
        subtitle = "账户币种 ${account.currency.uppercase(Locale.ROOT)} · 完整展示该账户相关的跨账本收支与全局转账。",
        onDismiss = onDismiss,
        onConfirm = null,
        dismissText = "关闭",
        maxHeight = 700.dp,
    ) {
        SecondaryActionButton(
            text = "编辑账户信息",
            onClick = onEditAccount,
            modifier = Modifier.fillMaxWidth(),
        )
        if (entries.isEmpty()) {
            EmptyHint("该账户还没有任何流水。")
        }
        entries.forEach { tx ->
            if (tx.txType == TxType.TRANSFER) {
                val isOutgoing = tx.accountId == account.id
                val otherId = if (isOutgoing) tx.toAccountId else tx.accountId
                val otherName = otherId?.let { state.accountsById[it]?.name } ?: "未知账户"
                val amount = if (isOutgoing) {
                    "−${formatTrimMoney(tx.amount, tx.currency)}"
                } else {
                    "+${formatTrimMoney(tx.toAmount ?: tx.amount, tx.toCurrency ?: tx.currency)}"
                }
                AccountFlowRow(
                    title = if (isOutgoing) "转账转出至 $otherName" else "转账转入自 $otherName",
                    subtitle = buildString {
                        append(tx.date)
                        append(" · 全局转账")
                        if (tx.note.isNotBlank()) append(" · ${tx.note}")
                    },
                    amountText = amount,
                    amountColor = theme.primary,
                    icon = {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(theme.barBg),
                            contentAlignment = Alignment.Center,
                        ) { SwapArrowsGlyph(tint = theme.primary, size = 18.dp) }
                    },
                    onClick = { onEditTransfer(tx) },
                )
            } else {
                val category = tx.categoryId?.let { state.allCategoriesById[it] }
                val bookName = state.books.firstOrNull { it.id == tx.bookId }?.name ?: "未知账本"
                val sameCurrency = account.currency.uppercase(Locale.ROOT) == tx.currency.uppercase(Locale.ROOT)
                val actualAmount = if (sameCurrency) {
                    tx.amount
                } else {
                    tx.accountAmount ?: ValuationEngine.convert(
                        tx.amount,
                        tx.currency,
                        account.currency,
                        state.fxRates,
                    ).amount
                }
                val actionLabel = if (tx.txType == TxType.EXPENSE) "实扣" else "实入"
                val manualTag = if (!sameCurrency && tx.accountAmount != null) "（手动）" else ""
                val title = category?.name ?: "未分类"
                AccountFlowRow(
                    title = title,
                    subtitle = buildString {
                        append(tx.date)
                        append(" · 所属账本：$bookName")
                        if (!sameCurrency || tx.accountAmount != null) {
                            append(" · $actionLabel ${formatTrimMoney(actualAmount, account.currency)}$manualTag")
                        }
                        if (!tx.subcategory.isNullOrBlank()) append(" · ${tx.subcategory}")
                        if (tx.note.isNotBlank()) append(" · ${tx.note}")
                    },
                    amountText = if (tx.txType == TxType.EXPENSE) {
                        formatSignedMoney(-tx.amount, tx.currency)
                    } else {
                        formatSignedMoney(tx.amount, tx.currency)
                    },
                    amountColor = if (tx.txType == TxType.EXPENSE) theme.expense else theme.income,
                    icon = {
                        CategoryIcon(
                            iconKey = category?.iconKey ?: "more",
                            categoryName = title,
                            accentColor = parseHexColor(category?.colorHex, theme.primary),
                            size = 36.dp,
                        )
                    },
                    onClick = { onEditTransaction(tx) },
                )
            }
        }
    }
}

@Composable
private fun AccountFlowRow(
    title: String,
    subtitle: String,
    amountText: String,
    amountColor: androidx.compose.ui.graphics.Color,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = theme.trackGray.copy(alpha = 0.40f),
        border = BorderStroke(0.75.dp, theme.hairline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon()
            Spacer(Modifier.width(9.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = theme.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = amountText,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = amountColor,
                maxLines = 1,
            )
        }
    }
}
