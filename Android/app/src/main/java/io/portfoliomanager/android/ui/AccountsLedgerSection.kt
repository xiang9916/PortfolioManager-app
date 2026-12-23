package io.portfoliomanager.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountBalance
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.ui.theme.LedgerDimens
import io.portfoliomanager.android.ui.theme.LocalLedgerSpacing
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme

/**
 * 一体化可折叠白底分组卡片：
 * 极简圆角表面 + 微描边 + 平滑折叠动效。
 */
@Composable
internal fun CollapsibleAccountGroupCard(
    title: String,
    summaryPrefix: String,
    summaryAmount: String,
    summaryColor: Color,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val spacing = LocalLedgerSpacing.current
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "group_arrow_rotation",
    )
    val container = if (theme.isDark) theme.surfaceElevated else theme.surface
    val border = if (theme.isDark) {
        BorderStroke(1.dp, theme.hairline.copy(alpha = 0.85f))
    } else {
        BorderStroke(1.dp, theme.hairline)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(spacing.cardRadius),
        color = container,
        contentColor = theme.inkPrimary,
        tonalElevation = 0.dp,
        shadowElevation = if (theme.isDark) 0.dp else 1.dp,
        border = border,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = spacing.cardPaddingHorizontal, vertical = spacing.cardPaddingVertical + 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = theme.primary,
                    maxLines = 1,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "$summaryPrefix$summaryAmount",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = summaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (expanded) "折叠" else "展开",
                    tint = theme.primary.copy(alpha = 0.72f),
                    modifier = Modifier
                        .size(19.dp)
                        .rotate(arrowRotation),
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(animationSpec = tween(200)) + fadeIn(animationSpec = tween(160)),
                exit = shrinkVertically(animationSpec = tween(180)) + fadeOut(animationSpec = tween(140)),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    FullRowDivider()
                    content()
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

@Composable
internal fun FullRowDivider() {
    val theme = LocalLedgerTheme.current
    val spacing = LocalLedgerSpacing.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.cardPaddingHorizontal)
            .height(LedgerDimens.DividerThickness)
            .background(theme.insetDivider),
    )
}

@Composable
internal fun InsetRowDivider() {
    val theme = LocalLedgerTheme.current
    val spacing = LocalLedgerSpacing.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = LedgerDimens.RowDividerInset, end = spacing.cardPaddingHorizontal)
            .height(LedgerDimens.DividerThickness)
            .background(theme.insetDivider),
    )
}

/** 轻量极简内联标签（用于「不计入总资产」等次要标识）。 */
@Composable
internal fun SubtleInlineTag(text: String) {
    val theme = LocalLedgerTheme.current
    Surface(
        shape = RoundedCornerShape(50),
        color = theme.subtleTagBg,
        contentColor = theme.textMuted,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** 资金/信用/往来账户列表：隐藏常驻手柄，长按触发震动与浮起拖拽，按每行实测高度动态交换。 */
@Composable
internal fun ReorderableAccountList(
    accounts: List<Account>,
    balancesById: Map<Long, AccountBalance>,
    masked: Boolean,
    isLiability: Boolean,
    onClickAccount: (Account) -> Unit,
    onReorder: (List<Long>) -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val haptic = LocalHapticFeedback.current
    val fallbackHeightPx = with(LocalDensity.current) { 58.dp.toPx() }
    val dividerHeightPx = with(LocalDensity.current) { 0.5.dp.toPx() }
    val items = remember { mutableStateListOf<Account>() }
    val itemHeights = remember { mutableStateMapOf<Long, Int>() }
    var draggingId by remember { mutableStateOf<Long?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(accounts) {
        if (draggingId == null) {
            items.clear()
            items.addAll(accounts)
        }
    }
    val canReorder = items.size > 1

    Column(modifier = Modifier.fillMaxWidth()) {
        items.forEachIndexed { index, account ->
            androidx.compose.runtime.key(account.id) {
                val isDragging = draggingId == account.id
                val scale by animateFloatAsState(
                    targetValue = if (isDragging) 1.015f else 1f,
                    animationSpec = tween(140),
                    label = "account_drag_scale",
                )
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (index > 0) InsetRowDivider()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { size -> if (size.height > 0) itemHeights[account.id] = size.height }
                            .zIndex(if (isDragging) 10f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragging) dragOffsetY else 0f
                                scaleX = scale
                                scaleY = scale
                                shadowElevation = if (isDragging) 12f else 0f
                            }
                            .clip(RoundedCornerShape(if (isDragging) 12.dp else 0.dp))
                            .background(if (isDragging) theme.barBg.copy(alpha = 0.85f) else Color.Transparent)
                            .then(
                                if (canReorder) {
                                    Modifier.pointerInput(account.id) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                draggingId = account.id
                                                dragOffsetY = 0f
                                            },
                                            onDragEnd = {
                                                draggingId = null
                                                dragOffsetY = 0f
                                                onReorder(items.map { it.id })
                                            },
                                            onDragCancel = {
                                                draggingId = null
                                                dragOffsetY = 0f
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragOffsetY += dragAmount.y
                                                var cur = items.indexOfFirst { it.id == account.id }
                                                while (cur >= 0) {
                                                    var swapped = false
                                                    if (cur < items.lastIndex) {
                                                        val nextStep = (itemHeights[items[cur + 1].id] ?: fallbackHeightPx.toInt()).toFloat() + dividerHeightPx
                                                        if (dragOffsetY > nextStep * 0.55f) {
                                                            val moved = items.removeAt(cur)
                                                            items.add(cur + 1, moved)
                                                            dragOffsetY -= nextStep
                                                            cur += 1
                                                            swapped = true
                                                        }
                                                    }
                                                    if (!swapped && cur > 0) {
                                                        val prevStep = (itemHeights[items[cur - 1].id] ?: fallbackHeightPx.toInt()).toFloat() + dividerHeightPx
                                                        if (dragOffsetY < -prevStep * 0.55f) {
                                                            val moved = items.removeAt(cur)
                                                            items.add(cur - 1, moved)
                                                            dragOffsetY += prevStep
                                                            cur -= 1
                                                            swapped = true
                                                        }
                                                    }
                                                    if (!swapped) break
                                                }
                                            },
                                        )
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        AccountRow(
                            account = account,
                            balance = balancesById[account.id],
                            masked = masked,
                            isCredit = isLiability,
                            onClick = { if (draggingId == null) onClickAccount(account) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AccountRow(
    account: Account,
    balance: AccountBalance?,
    masked: Boolean,
    isCredit: Boolean,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val spacing = LocalLedgerSpacing.current
    val localBalance = balance?.balance ?: account.initialBalance
    val debt = balance?.outstandingDebt ?: maxOf(0.0, -localBalance)
    val subtitle = buildString {
        if (account.cardTail.isNotBlank()) {
            append(account.cardTail)
            append(" · ")
        }
        append(accountTypeLabel(account.type))
        if (account.dueDate.isNotBlank()) {
            append(" · ")
            append(account.dueDate)
        }
        if (account.note.isNotBlank()) {
            append(" · ")
            append(account.note)
        }
        if (account.currency.uppercase() != "CNY") {
            append(" · ")
            append(account.currency.uppercase())
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = spacing.rowPaddingHorizontal, vertical = spacing.rowPaddingVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AccountIcon(account = account, size = spacing.rowIconSize)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = account.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!account.includeInAssets) {
                    Spacer(Modifier.width(6.dp))
                    SubtleInlineTag(if (isCredit) "不计入总负债" else "不计入总资产")
                }
            }
            Spacer(Modifier.height(1.5.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = theme.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            if (masked) {
                Text(
                    text = "****",
                    style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = theme.inkPrimary,
                    maxLines = 1,
                )
            } else if (isCredit) {
                Text(
                    text = if (debt > 0.0) "-${formatTrimMoney(debt, account.currency)}" else formatTrimMoney(0.0, account.currency),
                    style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = if (debt > 0.0) theme.expense else theme.inkPrimary,
                    maxLines = 1,
                )
            } else {
                Text(
                    text = formatTrimMoney(localBalance, account.currency),
                    style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = theme.inkPrimary,
                    maxLines = 1,
                )
            }
            if (account.type == AccountType.CREDIT) {
                val limit = account.creditLimit
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when {
                        masked -> "额度 ****"
                        limit != null && limit > 0.0 -> "额度 ${formatTrimMoney(limit, account.currency)}"
                        else -> "未设额度"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = theme.textMuted,
                    maxLines = 1,
                )
                if (!masked && limit != null && limit > 0.0 && debt > 0.0) {
                    val ratio = (debt / limit).toFloat().coerceIn(0f, 1f)
                    Spacer(Modifier.height(3.dp))
                    Box(modifier = Modifier.width(68.dp)) {
                        ProgressTrack(
                            progress = ratio,
                            color = if (ratio > 0.8f) theme.expense else theme.primary,
                            trackColor = theme.trackGray,
                            height = 3.dp,
                        )
                    }
                }
            } else if (account.currency.uppercase() != "CNY") {
                val cnyText = if (isCredit) (balance?.outstandingDebtCny ?: 0.0) else (balance?.balanceCny ?: 0.0)
                Spacer(Modifier.height(1.5.dp))
                Text(
                    text = if (masked) "≈ ****" else "≈ ${formatTrimMoney(cnyText, "CNY")}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = theme.textMuted,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun AddMenuRow(
    title: String,
    subtitle: String,
    accent: Color,
    glyph: CategoryGlyph,
    onClick: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = theme.trackGray.copy(alpha = 0.65f),
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CategoryIcon(iconKey = glyph.name, accentColor = accent, size = 40.dp, glyph = glyph)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = theme.inkPrimary)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = theme.textMuted)
            }
        }
    }
}
