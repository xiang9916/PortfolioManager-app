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
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.Subcategory
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import io.portfoliomanager.android.ui.theme.parseHexColor

private data class CategoryColorPair(val colorHex: String, val cardBgHex: String)

private val CATEGORY_PALETTE = listOf(
    CategoryColorPair("#FECC5A", "#FFF6E0"),
    CategoryColorPair("#5AA6FE", "#EAF4FF"),
    CategoryColorPair("#FE5A5A", "#FFECEC"),
    CategoryColorPair("#BC92E8", "#F4ECFF"),
    CategoryColorPair("#20DAB8", "#E6FAF5"),
    CategoryColorPair("#FE9F5A", "#FFF0E6"),
    CategoryColorPair("#FE81AB", "#FFEDF3"),
    CategoryColorPair("#7BA0E9", "#EDF3FF"),
    CategoryColorPair("#54C4AA", "#E6F7F3"),
    CategoryColorPair("#5BDAA4", "#E8FAF2"),
    CategoryColorPair("#B688E8", "#F3ECFF"),
    CategoryColorPair("#38BDF8", "#E8F6FF"),
)

/** 收支分类管理弹窗：当前账本名称 + 支出/收入切换 + 分类排序/编辑/删除/恢复默认。 */
@Composable
fun CategoryManagerSheet(
    state: MainUiState,
    onDismiss: () -> Unit,
    onSaveCategory: (Category, List<Subcategory>) -> Unit,
    onReorderCategories: (TxType, List<Long>) -> Unit,
    onDeleteCategory: (Long) -> Unit,
    onRestoreDefaultCategories: (TxType) -> Unit,
    onSaveSubcategory: (Long, String, Long?) -> Unit,
    onReorderSubcategories: (Long, List<Long>) -> Unit,
    onDeleteSubcategory: (Long) -> Unit,
    initialEditCategoryId: Long? = null,
) {
    val theme = LocalLedgerTheme.current
    val initialCategory = initialEditCategoryId?.let { state.allCategoriesById[it] }
    var txType by remember(initialCategory) {
        mutableStateOf(initialCategory?.txType ?: TxType.EXPENSE)
    }
    var showEditor by remember { mutableStateOf(initialCategory != null) }
    var editorCategory by remember { mutableStateOf(initialCategory) }
    var showRestoreConfirm by remember { mutableStateOf(false) }

    val categories = state.activeBookCategories.filter { it.txType == txType }
    val nextSortOrder = (categories.maxOfOrNull { it.sortOrder } ?: -1) + 1

    AppDialog(
        title = "管理分类",
        subtitle = "账本：${state.activeBook.name} · 主币种 ${state.activeBook.currency.uppercase()}",
        onDismiss = onDismiss,
        onConfirm = null,
        dismissText = "关闭",
        maxHeight = 700.dp,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickChip(label = "支出", selected = txType == TxType.EXPENSE) { txType = TxType.EXPENSE }
            QuickChip(label = "收入", selected = txType == TxType.INCOME) { txType = TxType.INCOME }
        }
        if (categories.isEmpty()) {
            EmptyHint("暂无分类，点击下方新建或恢复默认分类。")
        }
        categories.forEachIndexed { index, category ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = theme.trackGray.copy(alpha = 0.45f),
                border = BorderStroke(0.75.dp, theme.hairline),
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                editorCategory = category
                                showEditor = true
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CategoryIcon(
                            iconKey = category.iconKey,
                            categoryName = category.name,
                            accentColor = parseHexColor(category.colorHex, theme.primary),
                            size = 34.dp,
                        )
                        Spacer(Modifier.width(9.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = category.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = theme.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val subCount = state.subcategoriesByCategoryId[category.id]?.size ?: 0
                            Text(
                                text = buildString {
                                    append(if (category.isPreset) "预设分类" else "自定义分类")
                                    if (subCount > 0) append(" · $subCount 个二级分类")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.textMuted,
                            )
                        }
                        Text("编辑", style = MaterialTheme.typography.labelSmall, color = theme.primary, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ManagerChip("上移", enabled = index > 0) {
                            val ids = categories.map { it.id }.toMutableList()
                            val moved = ids.removeAt(index)
                            ids.add(index - 1, moved)
                            onReorderCategories(txType, ids)
                        }
                        ManagerChip("下移", enabled = index < categories.lastIndex) {
                            val ids = categories.map { it.id }.toMutableList()
                            val moved = ids.removeAt(index)
                            ids.add(index + 1, moved)
                            onReorderCategories(txType, ids)
                        }
                        Spacer(Modifier.weight(1f))
                        ManagerChip(
                            text = "删除",
                            enabled = categories.size > 1,
                            danger = true,
                        ) { onDeleteCategory(category.id) }
                    }
                }
            }
        }
        if (categories.size <= 1) {
            Text(
                text = "每种类型至少保留最后一个分类，无法删除。",
                style = MaterialTheme.typography.labelSmall,
                color = theme.textMuted,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SecondaryActionButton(
                text = "+ 新建分类",
                modifier = Modifier.weight(1f),
                onClick = {
                    editorCategory = null
                    showEditor = true
                },
            )
            SecondaryActionButton(
                text = "恢复默认分类",
                modifier = Modifier.weight(1f),
                onClick = { showRestoreConfirm = true },
            )
        }
        Text(
            text = "删除分类为软删除：历史流水仍会保留原分类名称与图标配色。",
            style = MaterialTheme.typography.labelSmall,
            color = theme.textMuted,
        )
    }

    if (showEditor) {
        CategoryEditorDialog(
            state = state,
            existing = editorCategory,
            txType = editorCategory?.txType ?: txType,
            nextSortOrder = nextSortOrder,
            onDismiss = { showEditor = false },
            onSave = { category, pending ->
                onSaveCategory(category, pending)
                showEditor = false
            },
            onSaveSubcategory = onSaveSubcategory,
            onReorderSubcategories = onReorderSubcategories,
            onDeleteSubcategory = onDeleteSubcategory,
        )
    }

    if (showRestoreConfirm) {
        ConfirmDialog(
            title = "恢复默认分类？",
            message = "将在当前账本中补全「${if (txType == TxType.EXPENSE) "支出" else "收入"}」的预设一级与二级分类，不会删除用户自定义分类。",
            confirmText = "恢复默认",
            onConfirm = {
                onRestoreDefaultCategories(txType)
                showRestoreConfirm = false
            },
            onDismiss = { showRestoreConfirm = false },
        )
    }
}

@Composable
private fun CategoryEditorDialog(
    state: MainUiState,
    existing: Category?,
    txType: TxType,
    nextSortOrder: Int,
    onDismiss: () -> Unit,
    onSave: (Category, List<Subcategory>) -> Unit,
    onSaveSubcategory: (Long, String, Long?) -> Unit,
    onReorderSubcategories: (Long, List<Long>) -> Unit,
    onDeleteSubcategory: (Long) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val editingId = existing?.id ?: 0L
    var name by remember(editingId) { mutableStateOf(existing?.name ?: "") }
    var iconKey by remember(editingId) { mutableStateOf(existing?.iconKey ?: CategoryIconCatalog.first().key) }
    var colorHex by remember(editingId) { mutableStateOf(existing?.colorHex ?: CATEGORY_PALETTE.first().colorHex) }
    var cardBgHex by remember(editingId) { mutableStateOf(existing?.cardBgHex ?: CATEGORY_PALETTE.first().cardBgHex) }
    var newSubName by remember { mutableStateOf("") }
    val pendingSubs = remember(editingId) { mutableStateListOf<Subcategory>() }
    var subRenameOpen by remember { mutableStateOf(false) }
    var subRenameTarget by remember { mutableStateOf<Subcategory?>(null) }
    var subRenameIndex by remember { mutableStateOf(-1) }
    var subRenameDraft by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }

    val existingSubs = if (existing != null && existing.id > 0) {
        state.subcategoriesByCategoryId[existing.id] ?: emptyList()
    } else {
        emptyList()
    }

    fun reorderExistingSubs(index: Int, delta: Int) {
        if (existing == null) return
        val ids = existingSubs.map { it.id }.toMutableList()
        if (index + delta !in ids.indices) return
        val moved = ids.removeAt(index)
        ids.add(index + delta, moved)
        onReorderSubcategories(existing.id, ids)
    }

    fun reorderPendingSubs(index: Int, delta: Int) {
        val target = index + delta
        if (target !in pendingSubs.indices) return
        val moved = pendingSubs.removeAt(index)
        pendingSubs.add(target, moved)
        for (i in pendingSubs.indices) pendingSubs[i] = pendingSubs[i].copy(sortOrder = i)
    }

    fun addSubcategory() {
        val trimmed = newSubName.trim()
        if (trimmed.isEmpty()) return
        if (existing != null && existing.id > 0) {
            onSaveSubcategory(existing.id, trimmed, null)
        } else {
            pendingSubs.add(
                Subcategory(
                    id = 0L,
                    uuid = "",
                    categoryId = 0L,
                    name = trimmed,
                    sortOrder = pendingSubs.size,
                    updatedAt = 0L,
                ),
            )
        }
        newSubName = ""
    }

    AppDialog(
        title = if (existing == null) "新建${if (txType == TxType.EXPENSE) "支出" else "收入"}分类" else "编辑分类",
        subtitle = "账本：${state.activeBook.name}",
        onDismiss = onDismiss,
        confirmText = "保存分类",
        confirmEnabled = name.isNotBlank(),
        onConfirm = {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) {
                formError = "分类名称不能为空"
            } else {
                val prepared = existing?.copy(
                    name = trimmed,
                    iconKey = iconKey,
                    colorHex = colorHex,
                    cardBgHex = cardBgHex,
                ) ?: Category(
                    id = 0L,
                    uuid = "",
                    name = trimmed,
                    txType = txType,
                    iconKey = iconKey,
                    colorHex = colorHex,
                    sortOrder = nextSortOrder,
                    isPreset = false,
                    updatedAt = 0L,
                    cardBgHex = cardBgHex,
                    bookId = state.activeBook.id,
                )
                onSave(prepared, pendingSubs.toList())
            }
        },
        maxHeight = 720.dp,
    ) {
        LedgerTextField(
            value = name,
            onValueChange = { name = it; formError = null },
            label = "分类名称",
            placeholder = "例如：咖啡 / 宠物",
        )
        formError?.let { InfoBanner(text = it, color = theme.expense) }
        Text("选择图标", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = theme.inkPrimary)
        CategoryIconCatalog.chunked(5).forEach { rowOptions ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rowOptions.forEach { option ->
                    val selected = option.key == iconKey
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { iconKey = option.key },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) theme.barBg else theme.trackGray.copy(alpha = 0.45f),
                        border = BorderStroke(if (selected) 1.5.dp else 0.75.dp, if (selected) theme.primary else theme.hairline),
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CategoryIcon(
                                iconKey = option.key,
                                categoryName = option.label,
                                accentColor = parseHexColor(colorHex, theme.primary),
                                size = 26.dp,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                color = if (selected) theme.primary else theme.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                repeat(5 - rowOptions.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Text("选择配色", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = theme.inkPrimary)
        CATEGORY_PALETTE.chunked(6).forEach { rowPalette ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowPalette.forEach { pair ->
                    val selected = pair.colorHex == colorHex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(parseHexColor(pair.cardBgHex, theme.surface))
                            .clickable {
                                colorHex = pair.colorHex
                                cardBgHex = pair.cardBgHex
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (selected) 20.dp else 14.dp)
                                .clip(CircleShape)
                                .background(parseHexColor(pair.colorHex, theme.primary)),
                        )
                    }
                }
                repeat(6 - rowPalette.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Text("二级分类", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = theme.inkPrimary)
        if (existingSubs.isEmpty() && pendingSubs.isEmpty()) {
            Text("暂无二级分类，可在下方添加。", style = MaterialTheme.typography.labelSmall, color = theme.textMuted)
        }
        if (existing != null && existing.id > 0) {
            existingSubs.forEachIndexed { index, sub ->
                SubcategoryRow(
                    name = sub.name,
                    canUp = index > 0,
                    canDown = index < existingSubs.lastIndex,
                    onUp = { reorderExistingSubs(index, -1) },
                    onDown = { reorderExistingSubs(index, 1) },
                    onRename = {
                        subRenameTarget = sub
                        subRenameIndex = index
                        subRenameDraft = sub.name
                        subRenameOpen = true
                    },
                    onDelete = { onDeleteSubcategory(sub.id) },
                )
            }
        } else {
            pendingSubs.forEachIndexed { index, sub ->
                SubcategoryRow(
                    name = sub.name,
                    canUp = index > 0,
                    canDown = index < pendingSubs.lastIndex,
                    onUp = { reorderPendingSubs(index, -1) },
                    onDown = { reorderPendingSubs(index, 1) },
                    onRename = {
                        subRenameTarget = sub
                        subRenameIndex = index
                        subRenameDraft = sub.name
                        subRenameOpen = true
                    },
                    onDelete = { pendingSubs.removeAt(index) },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LedgerTextField(
                value = newSubName,
                onValueChange = { newSubName = it },
                label = "新增二级分类",
                placeholder = "例如：早餐",
                modifier = Modifier.weight(1f),
            )
            PrimaryActionButton(
                text = "添加",
                enabled = newSubName.isNotBlank(),
                onClick = { addSubcategory() },
            )
        }
    }

    if (subRenameOpen) {
        AppDialog(
            title = "重命名二级分类",
            onDismiss = { subRenameOpen = false },
            confirmText = "保存",
            confirmEnabled = subRenameDraft.isNotBlank(),
            onConfirm = {
                val trimmed = subRenameDraft.trim()
                val target = subRenameTarget
                if (trimmed.isNotEmpty()) {
                    if (existing != null && existing.id > 0 && target != null && target.id > 0) {
                        onSaveSubcategory(existing.id, trimmed, target.id)
                    } else if (subRenameIndex in pendingSubs.indices) {
                        pendingSubs[subRenameIndex] = pendingSubs[subRenameIndex].copy(name = trimmed)
                    }
                }
                subRenameOpen = false
            },
        ) {
            LedgerTextField(
                value = subRenameDraft,
                onValueChange = { subRenameDraft = it },
                label = "二级分类名称",
            )
        }
    }
}

@Composable
private fun SubcategoryRow(
    name: String,
    canUp: Boolean,
    canDown: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = theme.trackGray.copy(alpha = 0.40f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = theme.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ManagerChip("上移", enabled = canUp, onClick = onUp)
            ManagerChip("下移", enabled = canDown, onClick = onDown)
            ManagerChip("改名", onClick = onRename)
            ManagerChip("删除", danger = true, onClick = onDelete)
        }
    }
}

@Composable
private fun ManagerChip(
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
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.5.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = color,
            maxLines = 1,
        )
    }
}
