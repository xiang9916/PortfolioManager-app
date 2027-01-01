package io.portfoliomanager.android.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.AssetMarket
import io.portfoliomanager.android.ui.theme.AlipayBlue
import io.portfoliomanager.android.ui.theme.BrandIndigo
import io.portfoliomanager.android.ui.theme.CashYellow
import io.portfoliomanager.android.ui.theme.ExpenseCoral
import io.portfoliomanager.android.ui.theme.IncomeGreen
import io.portfoliomanager.android.ui.theme.WechatGreen

/** 卡片记账风格矢量图标种类（全部由 Compose Canvas 绘制，不依赖扩展图标库）。 */
enum class CategoryGlyph {
    RESTAURANT, BUS, SHOPPING, MICROPHONE, MEDKIT, DROPLET, HEART, PLANE,
    BANK_CARD, MONEY_BAG, CLOCK, TREND_UP, WECHAT, ALIPAY, CASH_BAG, CREDIT_CARD, MORE,
}

/**
 * 预置分类使用的图标键精确映射；必须先于模糊匹配。
 * 否则 "shopping_cart" / "card_giftcard" 会因包含子串 "car" 被误判成 BUS。
 */
private val exactCategoryGlyphs: Map<String, CategoryGlyph> = mapOf(
    "restaurant" to CategoryGlyph.RESTAURANT,
    "directions_car" to CategoryGlyph.BUS,
    "shopping_cart" to CategoryGlyph.SHOPPING,
    "sports_esports" to CategoryGlyph.MICROPHONE,
    "medical_services" to CategoryGlyph.MEDKIT,
    "home" to CategoryGlyph.DROPLET,
    "favorite" to CategoryGlyph.HEART,
    "flight" to CategoryGlyph.PLANE,
    "more_horiz" to CategoryGlyph.MORE,
    "payments" to CategoryGlyph.BANK_CARD,
    "card_giftcard" to CategoryGlyph.MONEY_BAG,
    "work" to CategoryGlyph.CLOCK,
    "trending_up" to CategoryGlyph.TREND_UP,
    "savings" to CategoryGlyph.TREND_UP,
    "receipt_long" to CategoryGlyph.BANK_CARD,
    "add_circle" to CategoryGlyph.MORE,
)

private val glyphKeySeparator = Regex("[^a-z0-9]+")

/** 英文图标键按分隔符切成整词再匹配，避免 "car" 命中 "cart" / "card" 这类子串误判。 */
private fun hasGlyphToken(key: String, vararg tokens: String): Boolean {
    val parts = key.split(glyphKeySeparator)
    return tokens.any { it in parts }
}

/** 可视化图标选择器的内置选项：覆盖全部预置分类图标键。 */
data class CategoryIconOption(
    val key: String,
    val label: String,
    val glyph: CategoryGlyph,
)

val CategoryIconCatalog: List<CategoryIconOption> = listOf(
    CategoryIconOption("restaurant", "餐饮", CategoryGlyph.RESTAURANT),
    CategoryIconOption("directions_car", "交通", CategoryGlyph.BUS),
    CategoryIconOption("shopping_cart", "购物", CategoryGlyph.SHOPPING),
    CategoryIconOption("sports_esports", "娱乐", CategoryGlyph.MICROPHONE),
    CategoryIconOption("medical_services", "医教", CategoryGlyph.MEDKIT),
    CategoryIconOption("home", "居家", CategoryGlyph.DROPLET),
    CategoryIconOption("favorite", "人情", CategoryGlyph.HEART),
    CategoryIconOption("flight", "旅行", CategoryGlyph.PLANE),
    CategoryIconOption("more_horiz", "其他支出", CategoryGlyph.MORE),
    CategoryIconOption("payments", "工资", CategoryGlyph.BANK_CARD),
    CategoryIconOption("card_giftcard", "奖金", CategoryGlyph.MONEY_BAG),
    CategoryIconOption("work", "兼职", CategoryGlyph.CLOCK),
    CategoryIconOption("trending_up", "理财/投资", CategoryGlyph.TREND_UP),
    CategoryIconOption("savings", "储蓄/分红", CategoryGlyph.TREND_UP),
    CategoryIconOption("receipt_long", "报销/账单", CategoryGlyph.BANK_CARD),
    CategoryIconOption("add_circle", "其他收入", CategoryGlyph.MORE),
    CategoryIconOption("wechat", "微信", CategoryGlyph.WECHAT),
    CategoryIconOption("alipay", "支付宝", CategoryGlyph.ALIPAY),
    CategoryIconOption("cash", "现金", CategoryGlyph.CASH_BAG),
    CategoryIconOption("credit_card", "信用卡", CategoryGlyph.CREDIT_CARD),
)

/** 仅返回显式登记的图标键映射；未登记返回 null（单测据此确认预置分类不依赖猜测或默认分支）。 */
fun declaredCategoryGlyphFor(iconKey: String?): CategoryGlyph? =
    exactCategoryGlyphs[(iconKey ?: "").trim().lowercase()]

/** 分类/品牌图标默认底色：柔和而饱和的实心圆底，使纯白轮廓清晰锐利。 */
fun defaultAccentFor(glyph: CategoryGlyph): Color = when (glyph) {
    CategoryGlyph.RESTAURANT -> Color(0xFFF5B942)
    CategoryGlyph.BUS -> Color(0xFF5AA2F8)
    CategoryGlyph.SHOPPING -> Color(0xFFF65B6E)
    CategoryGlyph.MICROPHONE -> Color(0xFFB688E8)
    CategoryGlyph.MEDKIT -> Color(0xFF2CC990)
    CategoryGlyph.DROPLET -> Color(0xFFF59751)
    CategoryGlyph.HEART -> Color(0xFFF472B6)
    CategoryGlyph.PLANE -> Color(0xFF38BDF8)
    CategoryGlyph.BANK_CARD -> Color(0xFF3BC9A7)
    CategoryGlyph.MONEY_BAG -> Color(0xFFF5B942)
    CategoryGlyph.CLOCK -> Color(0xFFF59751)
    CategoryGlyph.TREND_UP -> Color(0xFF6366F1)
    CategoryGlyph.WECHAT -> WechatGreen
    CategoryGlyph.ALIPAY -> AlipayBlue
    CategoryGlyph.CASH_BAG -> CashYellow
    CategoryGlyph.CREDIT_CARD -> BrandIndigo
    CategoryGlyph.MORE -> Color(0xFF94A3B8)
}

/** 根据图标键、分类名或中文语义解析要绘制的矢量图形。 */
fun resolveCategoryGlyph(iconKey: String?, categoryName: String? = null): CategoryGlyph {
    val key = (iconKey ?: "").trim().lowercase()
    val name = (categoryName ?: "").trim()
    declaredCategoryGlyphFor(key)?.let { return it }
    val fromKey = if (key.isEmpty()) null else when {
        key.contains("wechat") || key.contains("weixin") || key.contains("微信") -> CategoryGlyph.WECHAT
        key.contains("alipay") || key.contains("支付宝") -> CategoryGlyph.ALIPAY
        hasGlyphToken(key, "restaurant", "food", "dining", "meal", "noodle") -> CategoryGlyph.RESTAURANT
        hasGlyphToken(key, "car", "bus", "transport", "taxi", "drive") -> CategoryGlyph.BUS
        hasGlyphToken(key, "shopping", "bag", "cart", "store", "basket") -> CategoryGlyph.SHOPPING
        hasGlyphToken(key, "esports", "microphone", "entertain", "movie", "game", "sports", "music") -> CategoryGlyph.MICROPHONE
        hasGlyphToken(key, "medical", "hospital", "education", "medkit", "health") -> CategoryGlyph.MEDKIT
        hasGlyphToken(key, "home", "house", "droplet", "water") -> CategoryGlyph.DROPLET
        hasGlyphToken(key, "favorite", "heart") -> CategoryGlyph.HEART
        hasGlyphToken(key, "flight", "plane", "travel") -> CategoryGlyph.PLANE
        hasGlyphToken(key, "payments", "salary", "bank", "receipt") -> CategoryGlyph.BANK_CARD
        hasGlyphToken(key, "giftcard", "gift", "bonus", "money", "redeem") -> CategoryGlyph.MONEY_BAG
        hasGlyphToken(key, "work", "clock", "parttime") -> CategoryGlyph.CLOCK
        hasGlyphToken(key, "trending", "invest", "savings", "stock", "finance") -> CategoryGlyph.TREND_UP
        hasGlyphToken(key, "credit", "card") -> CategoryGlyph.CREDIT_CARD
        hasGlyphToken(key, "cash") -> CategoryGlyph.CASH_BAG
        hasGlyphToken(key, "more", "other") -> CategoryGlyph.MORE
        else -> null
    }
    if (fromKey != null) return fromKey
    return when {
        name.contains("餐饮") || name.contains("餐") || name.contains("食") -> CategoryGlyph.RESTAURANT
        name.contains("交通") || name.contains("车") || name.contains("公交") -> CategoryGlyph.BUS
        name.contains("购物") || name.contains("买") -> CategoryGlyph.SHOPPING
        name.contains("娱乐") || name.contains("玩") -> CategoryGlyph.MICROPHONE
        name.contains("医") || name.contains("教") -> CategoryGlyph.MEDKIT
        name.contains("居家") || name.contains("家") -> CategoryGlyph.DROPLET
        name.contains("人情") || name.contains("礼") -> CategoryGlyph.HEART
        name.contains("旅行") || name.contains("旅游") || name.contains("飞") -> CategoryGlyph.PLANE
        name.contains("工资") || name.contains("薪") -> CategoryGlyph.BANK_CARD
        name.contains("奖金") || name.contains("红包") -> CategoryGlyph.MONEY_BAG
        name.contains("兼职") || name.contains("外快") -> CategoryGlyph.CLOCK
        name.contains("投资") || name.contains("理财") || name.contains("证券") || name.contains("基金") || name.contains("股息") ||
            name.contains("分红") || name.contains("利息") -> CategoryGlyph.TREND_UP
        name.contains("微信") -> CategoryGlyph.WECHAT
        name.contains("支付宝") -> CategoryGlyph.ALIPAY
        name.contains("现金") -> CategoryGlyph.CASH_BAG
        name.contains("信用") || name.contains("卡") -> CategoryGlyph.CREDIT_CARD
        name.contains("报销") -> CategoryGlyph.BANK_CARD
        else -> CategoryGlyph.MORE
    }
}

/** 账户图标：微信/支付宝按名称优先，其余按账户类型穷举映射（不落到兜底 MORE）。 */
fun resolveAccountGlyph(accountName: String?, type: AccountType): CategoryGlyph {
    val name = accountName ?: ""
    return when {
        name.contains("微信") -> CategoryGlyph.WECHAT
        name.contains("支付宝") -> CategoryGlyph.ALIPAY
        else -> when (type) {
            AccountType.CASH -> CategoryGlyph.CASH_BAG
            AccountType.DEBIT -> CategoryGlyph.BANK_CARD
            AccountType.CREDIT -> CategoryGlyph.CREDIT_CARD
            AccountType.EWALLET -> CategoryGlyph.MONEY_BAG
            AccountType.BROKERAGE -> CategoryGlyph.TREND_UP
            AccountType.RECEIVABLE -> CategoryGlyph.MONEY_BAG
            AccountType.PAYABLE -> CategoryGlyph.CREDIT_CARD
        }
    }
}

private val DarkGlyphInk = Color(0xFF1F2336)

/**
 * 按底色相对亮度选择更高对比度的笔画：高亮黄/橙/浅灰用深靛墨色，深蓝/深紫仍用白色。
 * 阈值取自白色与深色笔画对比度相等点附近（相对亮度约 0.21）。
 */
fun categoryGlyphInk(background: Color): Color =
    if (background.luminance() > 0.21f) DarkGlyphInk else Color.White

/**
 * 卡片记账分类图标：彩色实心圆/圆角方底 + 自动高对比度极简矢量轮廓。
 * @param accentColor 指定底色；为空时按 glyph 取默认品牌色（分类页传入 colorHex）。
 */
@Composable
fun CategoryIcon(
    iconKey: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    categoryName: String? = null,
    accentColor: Color? = null,
    cornerFraction: Float = 0.5f,
    glyph: CategoryGlyph = resolveCategoryGlyph(iconKey, categoryName),
) {
    val background = accentColor ?: defaultAccentFor(glyph)
    val foreground = categoryGlyphInk(background)
    val textPaint = remember {
        Paint().apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
    }
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension
        val radius = CornerRadius(s * cornerFraction, s * cornerFraction)
        drawRoundRect(color = background, topLeft = Offset.Zero, size = Size(s, s), cornerRadius = radius)
        drawCategoryGlyph(
            glyph = glyph,
            center = Offset(s / 2f, s / 2f),
            extent = s * 0.54f,
            color = foreground,
            knockout = background,
            textPaint = textPaint,
        )
    }
}

/** 账户极简图标：去厚重底框，微信/支付宝按名称优先，其余按账户类型与自定义配色渲染轻盈徽标。 */
@Composable
fun AccountIcon(account: Account, modifier: Modifier = Modifier, size: Dp = 32.dp) {
    val name = account.name
    val glyph = resolveAccountGlyph(name, account.type)
    val accent = when {
        name.contains("微信") -> WechatGreen
        name.contains("支付宝") -> AlipayBlue
        account.type == AccountType.CASH -> CashYellow
        account.type == AccountType.DEBIT -> Color(0xFF3E7BFA)
        account.type == AccountType.CREDIT -> Color(0xFFE85A68)
        account.type == AccountType.EWALLET -> Color(0xFF3E7BFA)
        account.type == AccountType.BROKERAGE -> BrandIndigo
        else -> Color(0xFF94A3B8)
    }
    val textPaint = remember {
        Paint().apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
    }
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension
        val center = Offset(s / 2f, s / 2f)
        when (glyph) {
            CategoryGlyph.WECHAT -> {
                // 无厚重外框，直接绘制品牌绿色聊天气泡与白色对勾
                drawCategoryGlyph(
                    glyph = CategoryGlyph.WECHAT,
                    center = center,
                    extent = s * 0.96f,
                    color = WechatGreen,
                    knockout = Color.White,
                    textPaint = textPaint,
                )
            }
            CategoryGlyph.ALIPAY -> {
                drawCircle(color = AlipayBlue, radius = s * 0.45f, center = center)
                drawCategoryGlyph(
                    glyph = CategoryGlyph.ALIPAY,
                    center = center,
                    extent = s * 0.62f,
                    color = Color.White,
                    knockout = AlipayBlue,
                    textPaint = textPaint,
                )
            }
            else -> {
                // 轻量化极简圆环/淡底徽标，去除厚重纯色大块底框
                drawCircle(color = accent.copy(alpha = 0.12f), radius = s * 0.46f, center = center)
                drawCategoryGlyph(
                    glyph = glyph,
                    center = center,
                    extent = s * 0.62f,
                    color = accent,
                    knockout = Color.White,
                    textPaint = textPaint,
                )
            }
        }
    }
}

/** 证券持仓轻量化图标：按市场着色的淡底圆形 + 上升折线，与账户行视觉密度保持一致。 */
@Composable
fun HoldingIcon(market: AssetMarket?, modifier: Modifier = Modifier, size: Dp = 32.dp) {
    val accent = when (market) {
        AssetMarket.US -> BrandIndigo
        AssetMarket.HK -> Color(0xFF3E7BFA)
        AssetMarket.CN -> ExpenseCoral
        AssetMarket.JP -> Color(0xFF9B6CE0)
        AssetMarket.SG -> IncomeGreen
        null -> Color(0xFF94A3B8)
    }
    val textPaint = remember {
        Paint().apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
    }
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension
        val center = Offset(s / 2f, s / 2f)
        drawCircle(color = accent.copy(alpha = 0.12f), radius = s * 0.46f, center = center)
        drawCategoryGlyph(
            glyph = CategoryGlyph.TREND_UP,
            center = center,
            extent = s * 0.62f,
            color = accent,
            knockout = Color.White,
            textPaint = textPaint,
        )
    }
}

/** 净资产卡片右上角极简趋势折线图标（匹配 iOS 现代金融风）。 */
@Composable
fun TrendLineGlyph(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension
        val sw = s * 0.095f
        // L 形坐标轴
        val axis = Path().apply {
            moveTo(s * 0.14f, s * 0.18f)
            lineTo(s * 0.14f, s * 0.82f)
            lineTo(s * 0.86f, s * 0.82f)
        }
        drawPath(axis, color = tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        // 上升折线
        val line = Path().apply {
            moveTo(s * 0.28f, s * 0.64f)
            lineTo(s * 0.46f, s * 0.44f)
            lineTo(s * 0.60f, s * 0.54f)
            lineTo(s * 0.82f, s * 0.28f)
        }
        drawPath(line, color = tint, style = Stroke(sw * 1.05f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** 轻量环形刷新箭头图标。 */
@Composable
fun RefreshGlyph(tint: Color, modifier: Modifier = Modifier, size: Dp = 15.dp) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension
        val sw = s * 0.11f
        val pad = s * 0.16f
        drawArc(
            color = tint,
            startAngle = -50f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(pad, pad),
            size = Size(s - pad * 2f, s - pad * 2f),
            style = Stroke(sw, cap = StrokeCap.Round),
        )
        // 右上角箭头
        val tip = Offset(s * 0.80f, s * 0.28f)
        drawLine(tint, tip, Offset(s * 0.62f, s * 0.24f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, tip, Offset(s * 0.80f, s * 0.46f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun EyeGlyph(open: Boolean, tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension
        val cx = s / 2f
        val cy = s / 2f
        val path = Path().apply {
            moveTo(cx - s * 0.42f, cy)
            cubicTo(cx - s * 0.20f, cy - s * 0.30f, cx + s * 0.20f, cy - s * 0.30f, cx + s * 0.42f, cy)
            cubicTo(cx + s * 0.20f, cy + s * 0.30f, cx - s * 0.20f, cy + s * 0.30f, cx - s * 0.42f, cy)
            close()
        }
        drawPath(path, color = tint, style = Stroke(width = s * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (open) {
            drawCircle(color = tint, radius = s * 0.11f, center = Offset(cx, cy))
        } else {
            drawLine(tint, Offset(cx - s * 0.30f, cy + s * 0.30f), Offset(cx + s * 0.30f, cy - s * 0.30f), strokeWidth = s * 0.10f, cap = StrokeCap.Round)
        }
    }
}

@Composable
fun SwapArrowsGlyph(tint: Color, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension
        val cx = s / 2f
        val cy = s / 2f
        val sw = s * 0.10f
        // 上箭头向右
        drawLine(tint, Offset(cx - s * 0.34f, cy - s * 0.16f), Offset(cx + s * 0.32f, cy - s * 0.16f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(cx + s * 0.32f, cy - s * 0.16f), Offset(cx + s * 0.12f, cy - s * 0.34f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(cx + s * 0.32f, cy - s * 0.16f), Offset(cx + s * 0.12f, cy + s * 0.02f), strokeWidth = sw, cap = StrokeCap.Round)
        // 下箭头向左
        drawLine(tint, Offset(cx + s * 0.34f, cy + s * 0.16f), Offset(cx - s * 0.32f, cy + s * 0.16f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(cx - s * 0.32f, cy + s * 0.16f), Offset(cx - s * 0.12f, cy - s * 0.02f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(cx - s * 0.32f, cy + s * 0.16f), Offset(cx - s * 0.12f, cy + s * 0.34f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun BackspaceGlyph(tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension
        val cx = s / 2f
        val cy = s / 2f
        val sw = s * 0.08f
        val path = Path().apply {
            moveTo(cx - s * 0.40f, cy)
            lineTo(cx - s * 0.18f, cy - s * 0.28f)
            lineTo(cx + s * 0.36f, cy - s * 0.28f)
            lineTo(cx + s * 0.36f, cy + s * 0.28f)
            lineTo(cx - s * 0.18f, cy + s * 0.28f)
            close()
        }
        drawPath(path, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(tint, Offset(cx - s * 0.04f, cy - s * 0.12f), Offset(cx + s * 0.16f, cy + s * 0.12f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(cx + s * 0.16f, cy - s * 0.12f), Offset(cx - s * 0.04f, cy + s * 0.12f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

/** 把分类 glyph 绘制在 [center] 周围、以 [extent] 为可用边长的区域内。 */
private fun DrawScope.drawCategoryGlyph(
    glyph: CategoryGlyph,
    center: Offset,
    extent: Float,
    color: Color,
    knockout: Color,
    textPaint: Paint,
) {
    val cx = center.x
    val cy = center.y
    val g = extent
    val sw = g * 0.085f
    fun p(x: Float, y: Float) = Offset(cx + x * g, cy + y * g)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float = sw) {
        drawLine(color, p(x1, y1), p(x2, y2), strokeWidth = width, cap = StrokeCap.Round)
    }
    fun outline(path: Path, width: Float = sw, fill: Boolean = false) {
        if (fill) drawPath(path, color) else drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    when (glyph) {
        CategoryGlyph.RESTAURANT -> {
            // 餐盘罩：半圆顶 + 底座 + 顶部小圆钮 + 托盘线
            drawArc(color, startAngle = 180f, sweepAngle = 180f, useCenter = false,
                topLeft = p(-0.38f, -0.26f), size = Size(0.76f * g, 0.70f * g),
                style = Stroke(sw, cap = StrokeCap.Round))
            line(-0.42f, 0.20f, 0.42f, 0.20f)
            line(-0.28f, 0.34f, 0.28f, 0.34f)
            drawCircle(color, radius = g * 0.07f, center = p(0f, -0.34f))
        }
        CategoryGlyph.BUS -> {
            drawRoundRect(color, topLeft = p(-0.34f, -0.40f), size = Size(0.68f * g, 0.58f * g),
                cornerRadius = CornerRadius(0.13f * g, 0.13f * g), style = Stroke(sw))
            line(-0.34f, -0.12f, 0.34f, -0.12f)
            line(0f, -0.38f, 0f, -0.14f, width = sw * 0.8f)
            drawCircle(color, radius = g * 0.09f, center = p(-0.19f, 0.22f))
            drawCircle(color, radius = g * 0.09f, center = p(0.19f, 0.22f))
            drawCircle(color, radius = g * 0.04f, center = p(-0.22f, 0.06f))
            drawCircle(color, radius = g * 0.04f, center = p(0.22f, 0.06f))
        }
        CategoryGlyph.SHOPPING -> {
            // 购物袋：上宽下窄的圆角袋身 + 从袋口两角拱起的提手（提手不侵入袋身）
            val bag = Path().apply {
                moveTo(cx - 0.32f * g, cy - 0.18f * g)
                lineTo(cx + 0.32f * g, cy - 0.18f * g)
                lineTo(cx + 0.26f * g, cy + 0.32f * g)
                cubicTo(cx + 0.25f * g, cy + 0.40f * g, cx + 0.21f * g, cy + 0.43f * g, cx + 0.14f * g, cy + 0.43f * g)
                lineTo(cx - 0.14f * g, cy + 0.43f * g)
                cubicTo(cx - 0.21f * g, cy + 0.43f * g, cx - 0.25f * g, cy + 0.40f * g, cx - 0.26f * g, cy + 0.32f * g)
                close()
            }
            outline(bag)
            drawArc(color, startAngle = 180f, sweepAngle = 180f, useCenter = false,
                topLeft = p(-0.19f, -0.37f), size = Size(0.38f * g, 0.38f * g),
                style = Stroke(sw, cap = StrokeCap.Round))
        }
        CategoryGlyph.MICROPHONE -> {
            drawRoundRect(color, topLeft = p(-0.14f, -0.42f), size = Size(0.28f * g, 0.44f * g),
                cornerRadius = CornerRadius(0.14f * g, 0.14f * g), style = Stroke(sw))
            drawArc(color, startAngle = 0f, sweepAngle = 180f, useCenter = false,
                topLeft = p(-0.27f, -0.26f), size = Size(0.54f * g, 0.50f * g),
                style = Stroke(sw, cap = StrokeCap.Round))
            line(0f, 0.24f, 0f, 0.38f)
            line(-0.20f, 0.38f, 0.20f, 0.38f)
        }
        CategoryGlyph.MEDKIT -> {
            drawRoundRect(color, topLeft = p(-0.42f, -0.22f), size = Size(0.84f * g, 0.56f * g),
                cornerRadius = CornerRadius(0.10f * g, 0.10f * g), style = Stroke(sw))
            val handle = Path().apply {
                moveTo(cx - 0.16f * g, cy - 0.22f * g)
                lineTo(cx - 0.16f * g, cy - 0.36f * g)
                lineTo(cx + 0.16f * g, cy - 0.36f * g)
                lineTo(cx + 0.16f * g, cy - 0.22f * g)
            }
            outline(handle)
            line(-0.16f, 0.06f, 0.16f, 0.06f)
            line(0f, -0.10f, 0f, 0.22f)
        }
        CategoryGlyph.DROPLET -> {
            val drop = Path().apply {
                moveTo(cx, cy - 0.42f * g)
                cubicTo(cx + 0.10f * g, cy - 0.20f * g, cx + 0.33f * g, cy - 0.02f * g, cx + 0.33f * g, cy + 0.14f * g)
                cubicTo(cx + 0.33f * g, cy + 0.34f * g, cx + 0.16f * g, cy + 0.42f * g, cx, cy + 0.42f * g)
                cubicTo(cx - 0.16f * g, cy + 0.42f * g, cx - 0.33f * g, cy + 0.34f * g, cx - 0.33f * g, cy + 0.14f * g)
                cubicTo(cx - 0.33f * g, cy - 0.02f * g, cx - 0.10f * g, cy - 0.20f * g, cx, cy - 0.42f * g)
                close()
            }
            outline(drop)
            drawArc(color, startAngle = 100f, sweepAngle = 70f, useCenter = false,
                topLeft = p(-0.16f, 0.04f), size = Size(0.24f * g, 0.24f * g),
                style = Stroke(sw * 0.85f, cap = StrokeCap.Round))
        }
        CategoryGlyph.HEART -> {
            val heart = Path().apply {
                moveTo(cx, cy + 0.38f * g)
                cubicTo(cx - 0.50f * g, cy + 0.08f * g, cx - 0.44f * g, cy - 0.36f * g, cx - 0.20f * g, cy - 0.36f * g)
                cubicTo(cx - 0.08f * g, cy - 0.36f * g, cx, cy - 0.26f * g, cx, cy - 0.14f * g)
                cubicTo(cx, cy - 0.26f * g, cx + 0.08f * g, cy - 0.36f * g, cx + 0.20f * g, cy - 0.36f * g)
                cubicTo(cx + 0.44f * g, cy - 0.36f * g, cx + 0.50f * g, cy + 0.08f * g, cx, cy + 0.38f * g)
                close()
            }
            drawPath(heart, color)
        }
        CategoryGlyph.PLANE -> {
            val plane = Path().apply {
                moveTo(cx, cy - 0.46f * g)
                lineTo(cx + 0.07f * g, cy - 0.28f * g)
                lineTo(cx + 0.08f * g, cy - 0.04f * g)
                lineTo(cx + 0.46f * g, cy + 0.20f * g)
                lineTo(cx + 0.46f * g, cy + 0.28f * g)
                lineTo(cx + 0.08f * g, cy + 0.14f * g)
                lineTo(cx + 0.06f * g, cy + 0.28f * g)
                lineTo(cx + 0.22f * g, cy + 0.38f * g)
                lineTo(cx + 0.22f * g, cy + 0.44f * g)
                lineTo(cx + 0.02f * g, cy + 0.38f * g)
                lineTo(cx, cy + 0.42f * g)
                lineTo(cx - 0.02f * g, cy + 0.38f * g)
                lineTo(cx - 0.22f * g, cy + 0.44f * g)
                lineTo(cx - 0.22f * g, cy + 0.38f * g)
                lineTo(cx - 0.06f * g, cy + 0.28f * g)
                lineTo(cx - 0.08f * g, cy + 0.14f * g)
                lineTo(cx - 0.46f * g, cy + 0.28f * g)
                lineTo(cx - 0.46f * g, cy + 0.20f * g)
                lineTo(cx - 0.08f * g, cy - 0.04f * g)
                lineTo(cx - 0.07f * g, cy - 0.28f * g)
                close()
            }
            drawPath(plane, color)
        }
        CategoryGlyph.BANK_CARD -> {
            drawRoundRect(color, topLeft = p(-0.46f, -0.30f), size = Size(0.92f * g, 0.60f * g),
                cornerRadius = CornerRadius(0.11f * g, 0.11f * g), style = Stroke(sw))
            drawRoundRect(color, topLeft = p(-0.44f, -0.14f), size = Size(0.88f * g, 0.11f * g),
                cornerRadius = CornerRadius(0.03f * g, 0.03f * g))
            line(-0.28f, 0.16f, 0.02f, 0.16f)
            line(0.14f, 0.16f, 0.20f, 0.16f)
        }
        CategoryGlyph.MONEY_BAG, CategoryGlyph.CASH_BAG -> {
            // 钱袋：束口布袋轮廓 + 袋口褶皱 + 醒目的 ¥ 符号
            val bag = Path().apply {
                moveTo(cx - 0.17f * g, cy - 0.20f * g)
                cubicTo(cx - 0.44f * g, cy - 0.03f * g, cx - 0.46f * g, cy + 0.43f * g, cx, cy + 0.43f * g)
                cubicTo(cx + 0.46f * g, cy + 0.43f * g, cx + 0.44f * g, cy - 0.03f * g, cx + 0.17f * g, cy - 0.20f * g)
                close()
            }
            outline(bag)
            line(-0.16f, -0.20f, 0.16f, -0.20f, width = sw * 0.95f)
            val frill = Path().apply {
                moveTo(cx - 0.18f * g, cy - 0.22f * g)
                lineTo(cx - 0.30f * g, cy - 0.39f * g)
                lineTo(cx - 0.11f * g, cy - 0.33f * g)
                lineTo(cx, cy - 0.44f * g)
                lineTo(cx + 0.11f * g, cy - 0.33f * g)
                lineTo(cx + 0.30f * g, cy - 0.39f * g)
                lineTo(cx + 0.18f * g, cy - 0.22f * g)
            }
            outline(frill, width = sw * 0.85f)
            val yen = sw * 0.75f
            line(-0.14f, -0.04f, 0f, 0.12f, width = yen)
            line(0.14f, -0.04f, 0f, 0.12f, width = yen)
            line(0f, 0.12f, 0f, 0.37f, width = yen)
            line(-0.13f, 0.18f, 0.13f, 0.18f, width = yen)
            line(-0.13f, 0.28f, 0.13f, 0.28f, width = yen)
        }
        CategoryGlyph.CLOCK -> {
            drawCircle(color, radius = g * 0.38f, center = p(0f, 0.02f), style = Stroke(sw))
            line(0f, 0.02f, 0f, -0.22f)
            line(0f, 0.02f, 0.16f, 0.11f)
            line(-0.07f, -0.44f, 0.07f, -0.44f, width = sw * 0.9f)
        }
        CategoryGlyph.TREND_UP -> {
            val trend = Path().apply {
                moveTo(cx - 0.42f * g, cy + 0.28f * g)
                lineTo(cx - 0.16f * g, cy + 0.02f * g)
                lineTo(cx + 0.02f * g, cy + 0.16f * g)
                lineTo(cx + 0.36f * g, cy - 0.22f * g)
            }
            outline(trend, width = sw * 1.15f)
            line(0.36f, -0.22f, 0.13f, -0.20f)
            line(0.36f, -0.22f, 0.34f, 0.01f)
            line(-0.42f, 0.40f, 0.42f, 0.40f, width = sw * 0.75f)
        }
        CategoryGlyph.WECHAT -> {
            // 绿色气泡 + 对勾
            drawRoundRect(color, topLeft = p(-0.42f, -0.36f), size = Size(0.84f * g, 0.64f * g),
                cornerRadius = CornerRadius(0.28f * g, 0.28f * g))
            val tail = Path().apply {
                moveTo(cx - 0.24f * g, cy + 0.24f * g)
                lineTo(cx - 0.30f * g, cy + 0.42f * g)
                lineTo(cx - 0.06f * g, cy + 0.27f * g)
                close()
            }
            drawPath(tail, color)
            val check = Path().apply {
                moveTo(cx - 0.22f * g, cy - 0.02f * g)
                lineTo(cx - 0.05f * g, cy + 0.14f * g)
                lineTo(cx + 0.24f * g, cy - 0.16f * g)
            }
            drawPath(check, knockout, style = Stroke(sw * 1.25f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        CategoryGlyph.ALIPAY -> {
            textPaint.color = color.toArgb()
            textPaint.textSize = g * 0.92f
            val baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2f
            drawContext.canvas.nativeCanvas.drawText("支", cx, baseline, textPaint)
        }
        CategoryGlyph.CREDIT_CARD -> {
            drawRoundRect(color, topLeft = p(-0.46f, -0.30f), size = Size(0.92f * g, 0.60f * g),
                cornerRadius = CornerRadius(0.11f * g, 0.11f * g), style = Stroke(sw))
            drawRoundRect(color, topLeft = p(-0.44f, -0.18f), size = Size(0.88f * g, 0.12f * g),
                cornerRadius = CornerRadius(0.03f * g, 0.03f * g))
            drawRoundRect(color, topLeft = p(-0.30f, 0.04f), size = Size(0.20f * g, 0.14f * g),
                cornerRadius = CornerRadius(0.04f * g, 0.04f * g), style = Stroke(sw * 0.8f))
            line(0.02f, 0.11f, 0.26f, 0.11f, width = sw * 0.85f)
        }
        CategoryGlyph.MORE -> {
            drawCircle(color, radius = g * 0.085f, center = p(-0.26f, 0f))
            drawCircle(color, radius = g * 0.085f, center = p(0f, 0f))
            drawCircle(color, radius = g * 0.085f, center = p(0.26f, 0f))
        }
    }
}
