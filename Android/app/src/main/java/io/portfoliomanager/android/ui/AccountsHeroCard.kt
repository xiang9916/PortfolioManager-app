package io.portfoliomanager.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.portfoliomanager.android.ui.theme.LocalLedgerSpacing
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme

/** 深靛紫渐变净资产主卡：柔光微纹理 + 清晰「走势」入口（直达每日净值回溯）+ 总资产/总负债对比栏。 */
@Composable
internal fun NetWorthHeroCard(
    state: MainUiState,
    masked: Boolean,
    onTogglePrivacy: () -> Unit,
    onOpenDailyNavHistory: () -> Unit,
) {
    val theme = LocalLedgerTheme.current
    val spacing = LocalLedgerSpacing.current
    val summary = state.netWorthSummary
    val shape = RoundedCornerShape(spacing.heroCardRadius)
    val assetsDisplay = state.convertFromCny(summary.totalAssetsCny)
    val debtDisplay = state.convertFromCny(summary.totalLiabilitiesCny)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = Color.Transparent,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, Color.White.copy(alpha = if (theme.isDark) 0.12f else 0.24f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Brush.linearGradient(theme.netWorthHeroStops)),
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.14f), Color.Transparent),
                        center = Offset(w * 0.90f, h * 0.08f),
                        radius = w * 0.58f,
                    ),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(theme.accent.copy(alpha = 0.09f), Color.Transparent),
                        center = Offset(w * 0.10f, h * 0.94f),
                        radius = w * 0.52f,
                    ),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.cardPaddingHorizontal + 4.dp, vertical = spacing.cardPaddingVertical + 4.dp),
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CircleIconButton(
                        onClick = onTogglePrivacy,
                        size = 36.dp,
                        containerColor = theme.heroBadgeBg,
                        contentColor = theme.heroOnSurface,
                        contentDescription = if (masked) "显示金额" else "隐藏金额",
                        modifier = Modifier.align(Alignment.CenterStart),
                    ) {
                        EyeGlyph(open = !masked, tint = theme.heroOnSurface, size = 17.dp)
                    }
                    Text(
                        text = "净资产",
                        modifier = Modifier.align(Alignment.Center),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = theme.heroOnSurface.copy(alpha = 0.88f),
                        textAlign = TextAlign.Center,
                    )
                    Surface(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onOpenDailyNavHistory)
                            .semantics {
                                role = Role.Button
                                contentDescription = "查看每日净值走势"
                            },
                        shape = RoundedCornerShape(50),
                        color = theme.heroBadgeBg,
                        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.18f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TrendLineGlyph(tint = theme.heroOnSurface, size = 15.dp)
                            Text(
                                text = "走势",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = theme.heroOnSurface,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = if (masked) "****" else formatTrimMoney(summary.netWorthDisplay, state.displayCurrency),
                        fontSize = 34.sp,
                        lineHeight = 40.sp,
                        letterSpacing = (-0.8).sp,
                        fontWeight = FontWeight.Bold,
                        color = theme.heroOnSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = "tnum"),
                    )
                    if (state.displayCurrency != "CNY" && !masked) {
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.White.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = "≈ ${formatTrimMoney(summary.netWorthCny, "CNY")}",
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = theme.heroOnSurfaceMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White.copy(alpha = if (theme.isDark) 0.09f else 0.12f),
                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.14f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HeroBottomMetric(
                            label = "总资产",
                            value = if (masked) "****" else formatTrimMoney(assetsDisplay, state.displayCurrency),
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(26.dp)
                                .background(Color.White.copy(alpha = 0.18f)),
                        )
                        HeroBottomMetric(
                            label = "总负债",
                            value = if (masked) "****" else formatTrimMoney(debtDisplay, state.displayCurrency),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroBottomMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val theme = LocalLedgerTheme.current
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = theme.heroOnSurfaceMuted,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum", letterSpacing = (-0.2).sp),
            fontWeight = FontWeight.SemiBold,
            color = theme.heroOnSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
