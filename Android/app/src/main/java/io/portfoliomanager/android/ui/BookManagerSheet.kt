package io.portfoliomanager.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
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
import io.portfoliomanager.android.domain.DefaultCatalog
import io.portfoliomanager.android.domain.LedgerBook
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme

/** 首页/明细左上角当前账本切换胶囊：显示「账本名 · 主币种」。 */
@Composable
fun BookBadgePill(
    book: LedgerBook,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = theme.barBg,
        border = BorderStroke(0.5.dp, theme.primary.copy(alpha = 0.22f)),
    ) {
        Row(
            modifier = Modifier.padding(start = 9.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = "${book.name} · ${book.currency.uppercase()}",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = theme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = "切换或管理账本",
                tint = theme.primary.copy(alpha = 0.78f),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/** 独立币种账本管理弹窗：切换 / 新建 / 重命名 / 排序 / 删除。 */
@Composable
fun BookManagerSheet(
    state: MainUiState,
    onDismiss: () -> Unit,
    onSelectBook: (Long) -> Unit,
    onCreateBook: (String, String, Long?) -> Unit,
    onRenameBook: (Long, String) -> Unit,
    onReorderBooks: (List<Long>) -> Unit,
    onDeleteBook: (Long) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val books = state.books
    var showCreate by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newCurrency by remember { mutableStateOf(LedgerBook.DEFAULT_CURRENCY) }
    var copyFromBookId by remember { mutableStateOf<Long?>(null) }
    var renameTarget by remember { mutableStateOf<LedgerBook?>(null) }
    var deleteTarget by remember { mutableStateOf<LedgerBook?>(null) }
    var formError by remember { mutableStateOf<String?>(null) }

    AppDialog(
        title = "账本管理",
        subtitle = "每个账本拥有独立主币种与独立分类体系；资金账户与账户间转账全局共享。",
        onDismiss = onDismiss,
        onConfirm = null,
        dismissText = "关闭",
        maxHeight = 700.dp,
    ) {
        if (books.size <= 1) {
            InfoBanner(text = "至少保留一个账本；新建账本后可继续管理。", color = theme.textMuted)
        }
        SectionLabel("全部账本")
        books.forEachIndexed { index, book ->
            val selected = book.id == state.activeBook.id
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSelectBook(book.id) },
                shape = RoundedCornerShape(14.dp),
                color = if (selected) theme.barBg else theme.trackGray.copy(alpha = 0.45f),
                border = if (selected) BorderStroke(1.dp, theme.primary.copy(alpha = 0.35f)) else null,
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = book.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) theme.primary else theme.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "主币种 ${book.currency.uppercase()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.textMuted,
                            )
                        }
                        if (selected) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "当前账本",
                                    tint = theme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(3.dp))
                                Text("当前", style = MaterialTheme.typography.labelSmall, color = theme.primary, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(Modifier.height(7.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MiniActionChip("上移", enabled = index > 0) {
                            val ids = books.map { it.id }.toMutableList()
                            val moved = ids.removeAt(index)
                            ids.add(index - 1, moved)
                            onReorderBooks(ids)
                        }
                        MiniActionChip("下移", enabled = index < books.lastIndex) {
                            val ids = books.map { it.id }.toMutableList()
                            val moved = ids.removeAt(index)
                            ids.add(index + 1, moved)
                            onReorderBooks(ids)
                        }
                        MiniActionChip("重命名") { renameTarget = book }
                        Spacer(Modifier.weight(1f))
                        MiniActionChip("删除", enabled = books.size > 1, danger = true) {
                            deleteTarget = book
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        SecondaryActionButton(
            text = if (showCreate) "收起新建表单" else "+ 新建账本",
            onClick = { showCreate = !showCreate; formError = null },
            modifier = Modifier.fillMaxWidth(),
        )
        if (showCreate) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = theme.trackGray.copy(alpha = 0.45f),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LedgerTextField(
                        value = newName,
                        onValueChange = { newName = it; formError = null },
                        label = "账本名称",
                        placeholder = "例如：日常账本 / 旅行账本",
                    )
                    Text(
                        text = "主币种（创建后不可修改）",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.inkPrimary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DefaultCatalog.currencies.forEach { info ->
                            val selected = info.code == newCurrency
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(50))
                                    .clickable { newCurrency = info.code },
                                shape = RoundedCornerShape(50),
                                color = if (selected) theme.primary else theme.surface,
                                border = BorderStroke(1.dp, if (selected) theme.primary else theme.hairline),
                            ) {
                                Text(
                                    text = info.code,
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else theme.textSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Text(
                        text = "初始分类来源",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.inkPrimary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        QuickChip(label = "内置预设", selected = copyFromBookId == null) { copyFromBookId = null }
                        books.forEach { book ->
                            QuickChip(
                                label = "复制「${book.name}」",
                                selected = copyFromBookId == book.id,
                            ) { copyFromBookId = book.id }
                        }
                    }
                    formError?.let { InfoBanner(text = it, color = theme.expense) }
                    PrimaryActionButton(
                        text = "创建账本",
                        enabled = newName.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            if (newName.isBlank()) {
                                formError = "请填写账本名称"
                            } else {
                                onCreateBook(newName.trim(), newCurrency, copyFromBookId)
                                newName = ""
                                showCreate = false
                                formError = null
                            }
                        },
                    )
                }
            }
        }
    }

    renameTarget?.let { book ->
        var draft by remember(book.id) { mutableStateOf(book.name) }
        AppDialog(
            title = "重命名账本",
            subtitle = "主币种创建后不可修改：${book.currency.uppercase()}",
            onDismiss = { renameTarget = null },
            confirmText = "保存",
            confirmEnabled = draft.isNotBlank(),
            onConfirm = {
                onRenameBook(book.id, draft.trim())
                renameTarget = null
            },
        ) {
            LedgerTextField(
                value = draft,
                onValueChange = { draft = it },
                label = "账本名称",
            )
        }
    }

    deleteTarget?.let { book ->
        ConfirmDialog(
            title = "删除账本「${book.name}」？",
            message = "将连同删除该账本内的全部收支记录与专属分类，并重算共享资金账户余额，不会删除资金账户或账户间转账。",
            onConfirm = {
                onDeleteBook(book.id)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    val theme = LocalLedgerTheme.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = theme.textMuted,
    )
}

@Composable
private fun MiniActionChip(
    text: String,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val color = when {
        !enabled -> theme.textMuted.copy(alpha = 0.45f)
        danger -> theme.expense
        else -> theme.primary
    }
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(50),
        color = theme.surface,
        border = BorderStroke(0.75.dp, color.copy(alpha = 0.35f)),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = color,
            maxLines = 1,
        )
    }
}
