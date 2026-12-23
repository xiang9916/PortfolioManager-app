package io.portfoliomanager.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.portfoliomanager.android.domain.PositionValuation
import io.portfoliomanager.android.domain.StrategyGroup
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import java.util.UUID

/** Mac 与 Android 共享的策略分组图标选项。 */
data class StrategyIconOption(
    val key: String,
    val label: String,
    val badgeText: String,
    val color: Color,
)

val STRATEGY_ICON_OPTIONS: List<StrategyIconOption> = listOf(
    StrategyIconOption("folder", "默认", "组", Color(0xFF5553A6)),
    StrategyIconOption("shield", "稳健", "稳", Color(0xFF3B82F6)),
    StrategyIconOption("chart", "成长", "涨", Color(0xFF7C3AED)),
    StrategyIconOption("dividend", "红利", "息", Color(0xFF0D9488)),
    StrategyIconOption("globe", "全球", "球", Color(0xFF0284C7)),
    StrategyIconOption("star", "核心", "核", Color(0xFFF59E0B)),
    StrategyIconOption("flame", "进取", "进", Color(0xFFEF4444)),
    StrategyIconOption("leaf", "防守", "守", Color(0xFF16A34A)),
)

fun strategyIconOption(key: String?): StrategyIconOption =
    STRATEGY_ICON_OPTIONS.firstOrNull { it.key == key } ?: STRATEGY_ICON_OPTIONS.first()

@Composable
fun StrategyGroupBadge(iconKey: String, sizeDp: Int = 26) {
    val opt = strategyIconOption(iconKey)
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(opt.color.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = opt.badgeText,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = opt.color,
        )
    }
}

/** 新建或编辑策略分组弹窗。 */
@Composable
fun StrategyGroupEditorDialog(
    existing: StrategyGroup?,
    nextSortOrder: Double,
    onDismiss: () -> Unit,
    onSave: (StrategyGroup) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    var name by remember(existing) { mutableStateOf(existing?.name ?: "") }
    var icon by remember(existing) { mutableStateOf(existing?.icon ?: "shield") }
    var error by remember(existing) { mutableStateOf<String?>(null) }

    AppDialog(
        title = if (existing == null) "新建策略分组" else "编辑策略分组",
        subtitle = "策略分组用于组织投资持仓并展示各策略占比。",
        onDismiss = onDismiss,
        confirmText = "保存",
        onConfirm = {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) {
                error = "请填写分组名称"
                return@AppDialog
            }
            val group = StrategyGroup(
                id = existing?.id ?: UUID.randomUUID().toString().lowercase(),
                name = trimmed,
                icon = icon,
                sortOrder = existing?.sortOrder ?: nextSortOrder,
                isDefault = existing?.isDefault ?: false,
            )
            onSave(group)
        },
    ) {
        LedgerTextField(
            value = name,
            onValueChange = { name = it },
            label = "分组名称",
            placeholder = "例如：稳健套利策略",
        )
        FieldLabel("分组图标")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            STRATEGY_ICON_OPTIONS.forEach { opt ->
                val selected = icon == opt.key
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { icon = opt.key },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) opt.color.copy(alpha = 0.16f) else theme.trackGray.copy(alpha = 0.5f),
                    border = if (selected) BorderStroke(1.5.dp, opt.color) else null,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StrategyGroupBadge(iconKey = opt.key, sizeDp = 22)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = opt.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) opt.color else theme.inkPrimary,
                        )
                    }
                }
            }
        }
        error?.let { InfoBanner(text = it, color = theme.expense) }
    }
}

/** 分组管理弹窗：新建、重命名、拖动排序、删除（删除后组内标的自动移回默认分组）。 */
@Composable
fun StrategyGroupManagerDialog(
    groups: List<StrategyGroup>,
    assetCountByGroup: Map<String, Int>,
    onDismiss: () -> Unit,
    onSaveGroup: (StrategyGroup) -> Unit,
    onDeleteGroup: (String) -> Unit,
    onReorderGroups: (List<String>) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val customGroups = remember { mutableStateListOf<StrategyGroup>() }
    var editorTarget by remember { mutableStateOf<StrategyGroup?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(groups) {
        if (draggingId == null) {
            customGroups.clear()
            customGroups.addAll(groups.filter { !it.isDefault })
        }
    }
    val itemHeights = remember { mutableStateMapOf<String, Int>() }
    val fallbackHeightPx = with(LocalDensity.current) { 52.dp.toPx() }
    val itemGapPx = with(LocalDensity.current) { 6.dp.toPx() }

    AppDialog(
        title = "策略分组管理",
        subtitle = "按住右侧把手可上下拖动调整分组顺序；删除分组后其标的自动移回默认分组。",
        onDismiss = onDismiss,
        confirmText = "完成",
        onConfirm = onDismiss,
    ) {
        SecondaryActionButton(
            text = "+ 新建策略分组",
            onClick = { showCreate = true },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        if (customGroups.isEmpty()) {
            EmptyHint("还没有自定义策略分组，点击上方按钮新建。")
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                customGroups.forEach { group ->
                    androidx.compose.runtime.key(group.id) {
                        val isDragging = draggingId == group.id
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onSizeChanged { size -> if (size.height > 0) itemHeights[group.id] = size.height }
                                .zIndex(if (isDragging) 10f else 0f)
                                .graphicsLayer {
                                    translationY = if (isDragging) dragOffsetY else 0f
                                    shadowElevation = if (isDragging) 8f else 0f
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isDragging) theme.barBg else theme.trackGray.copy(alpha = 0.5f),
                            border = BorderStroke(1.dp, if (isDragging) theme.primary else theme.hairline),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                StrategyGroupBadge(iconKey = group.icon, sizeDp = 24)
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = group.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = theme.inkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${assetCountByGroup[group.id] ?: 0} 个资产",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = theme.textMuted,
                                    )
                                }
                                IconButton(onClick = { editorTarget = group }, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.Filled.Edit, contentDescription = "编辑", tint = theme.primary, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onDeleteGroup(group.id) }, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.Filled.Delete, contentDescription = "删除", tint = theme.expense, modifier = Modifier.size(18.dp))
                                }
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .pointerInput(group.id) {
                                            detectVerticalDragGestures(
                                                onDragStart = {
                                                    draggingId = group.id
                                                    dragOffsetY = 0f
                                                },
                                                onDragEnd = {
                                                    draggingId = null
                                                    dragOffsetY = 0f
                                                    onReorderGroups(customGroups.map { it.id })
                                                },
                                                onDragCancel = {
                                                    draggingId = null
                                                    dragOffsetY = 0f
                                                },
                                                onVerticalDrag = { change, dragAmount ->
                                                    change.consume()
                                                    dragOffsetY += dragAmount
                                                    var currentIndex = customGroups.indexOfFirst { it.id == group.id }
                                                    while (currentIndex >= 0) {
                                                        var swapped = false
                                                        if (currentIndex < customGroups.lastIndex) {
                                                            val nextStep = (itemHeights[customGroups[currentIndex + 1].id] ?: fallbackHeightPx.toInt()).toFloat() + itemGapPx
                                                            if (dragOffsetY > nextStep * 0.55f) {
                                                                val item = customGroups.removeAt(currentIndex)
                                                                customGroups.add(currentIndex + 1, item)
                                                                dragOffsetY -= nextStep
                                                                currentIndex += 1
                                                                swapped = true
                                                            }
                                                        }
                                                        if (!swapped && currentIndex > 0) {
                                                            val prevStep = (itemHeights[customGroups[currentIndex - 1].id] ?: fallbackHeightPx.toInt()).toFloat() + itemGapPx
                                                            if (dragOffsetY < -prevStep * 0.55f) {
                                                                val item = customGroups.removeAt(currentIndex)
                                                                customGroups.add(currentIndex - 1, item)
                                                                dragOffsetY += prevStep
                                                                currentIndex -= 1
                                                                swapped = true
                                                            }
                                                        }
                                                        if (!swapped) break
                                                    }
                                                },
                                            )
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Filled.Menu, contentDescription = "拖动排序", tint = theme.textMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        val defGroup = groups.firstOrNull { it.isDefault }
        if (defGroup != null) {
            Spacer(Modifier.height(6.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = theme.trackGray.copy(alpha = 0.35f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StrategyGroupBadge(iconKey = defGroup.icon, sizeDp = 24)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${defGroup.name}（系统内置 · 空态自动隐藏）",
                        style = MaterialTheme.typography.labelMedium,
                        color = theme.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${assetCountByGroup[defGroup.id] ?: 0} 个",
                        style = MaterialTheme.typography.labelSmall,
                        color = theme.textMuted,
                    )
                }
            }
        }
    }

    if (showCreate) {
        val nextOrder = (customGroups.maxOfOrNull { it.sortOrder } ?: -1.0) + 1.0
        StrategyGroupEditorDialog(
            existing = null,
            nextSortOrder = nextOrder,
            onDismiss = { showCreate = false },
            onSave = { grp ->
                showCreate = false
                onSaveGroup(grp)
            },
        )
    }
    editorTarget?.let { target ->
        StrategyGroupEditorDialog(
            existing = target,
            nextSortOrder = target.sortOrder,
            onDismiss = { editorTarget = null },
            onSave = { grp ->
                editorTarget = null
                onSaveGroup(grp)
            },
        )
    }
}

/** 策略配置弹窗：批量把投资标的分配到对应策略分组。 */
@Composable
fun StrategyAssignDialog(
    positions: List<PositionValuation>,
    groups: List<StrategyGroup>,
    onDismiss: () -> Unit,
    onApply: (Map<String, List<String>>) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val selections = remember(positions) {
        mutableStateMapOf<String, String>().apply {
            positions.forEach { put(it.assetKey, it.strategyGroupId.ifBlank { StrategyGroup.DEFAULT_ID }) }
        }
    }

    AppDialog(
        title = "策略配置（批量归组）",
        subtitle = "点击分组标签快速切换每只持仓的所属策略分组。",
        onDismiss = onDismiss,
        confirmText = "保存配置",
        onConfirm = {
            val changedByGroup = mutableMapOf<String, MutableList<String>>()
            positions.forEach { pos ->
                val target = selections[pos.assetKey] ?: StrategyGroup.DEFAULT_ID
                if (target != pos.strategyGroupId) {
                    changedByGroup.getOrPut(target) { mutableListOf() }.add(pos.assetKey)
                }
            }
            onApply(changedByGroup)
        },
    ) {
        if (positions.isEmpty()) {
            EmptyHint("暂无投资持仓可配置。")
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                positions.forEach { pos ->
                    val currentGroupId = selections[pos.assetKey] ?: StrategyGroup.DEFAULT_ID
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = theme.trackGray.copy(alpha = 0.45f),
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = pos.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = theme.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = pos.assetKey,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = theme.textMuted,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                groups.forEach { grp ->
                                    val selected = grp.id == currentGroupId
                                    Surface(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .clickable { selections[pos.assetKey] = grp.id },
                                        shape = RoundedCornerShape(50),
                                        color = if (selected) theme.primary else theme.surface,
                                        border = if (selected) null else BorderStroke(1.dp, theme.hairline),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (selected) {
                                                Icon(
                                                    Icons.Filled.Check,
                                                    contentDescription = null,
                                                    tint = theme.heroOnSurface,
                                                    modifier = Modifier.size(12.dp),
                                                )
                                                Spacer(Modifier.width(3.dp))
                                            }
                                            Text(
                                                text = grp.name,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (selected) theme.heroOnSurface else theme.inkPrimary,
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
    }
}
