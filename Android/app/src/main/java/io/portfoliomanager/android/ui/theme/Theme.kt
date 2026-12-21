package io.portfoliomanager.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle

// ---- 卡片记账品牌色板（图标与图表等固定品牌色） ----
val BrandIndigo = Color(0xFF5553A6)
val BrandIndigoStart = Color(0xFF605EB8)
val BrandIndigoEnd = Color(0xFF4A489B)
val BrandYellow = Color(0xFFFFD747)
val WarmYellow = Color(0xFFFCD34D)
val IncomeGreen = Color(0xFF26C281)
val ExpenseCoral = Color(0xFFF25C69)
val LavenderSoft = Color(0xFFEEF0FB)
val CreamBar = Color(0xFFFFF9E6)
val SurfaceWhite = Color(0xFFFFFFFF)
val PageBg = Color(0xFFF6F7FA)
val TransferYellow = Color(0xFFFFE07D)
val MintSoft = Color(0xFFE4F7EE)
val InkDark = Color(0xFF23263A)
val TextMuted = Color(0xFF9297AB)
val TextSecondary = Color(0xFF6B7086)
val Hairline = Color(0xFFEDEFF5)
val TrackGray = Color(0xFFF1F3F8)
val AlipayBlue = Color(0xFF2F8BFD)
val WechatGreen = Color(0xFF2CC990)
val CashYellow = Color(0xFFF5B942)

/** 四套经核验的 Budget.app 外观预设（id 持久化到 sync_meta.theme_id）。 */
enum class LedgerThemePreset(val id: String, val label: String, val subtitle: String) {
    CLASSIC_YELLOW("classic_yellow", "经典奶黄", "暖黄 · 靛紫"),
    SAKURA_TEAL("sakura_teal", "樱粉青黛", "柔粉 · 青绿"),
    PEACH_BLUE("peach_blue", "蜜桃晴蓝", "暖桃 · 晴蓝"),
    MINT_LILAC("mint_lilac", "薄荷香芋", "清荷 · 淡紫");

    companion object {
        /** 缺失或未知 id 一律回退到经典奶黄。 */
        fun fromId(id: String?): LedgerThemePreset =
            entries.firstOrNull { it.id == id?.trim() } ?: CLASSIC_YELLOW
    }
}

private data class PresetPalette(
    val accent: Color,
    val primaryLight: Color,
    val primaryDark: Color,
    val barBgLight: Color,
    val barBgDark: Color,
    val keyBgLight: Color,
    val keyBgDark: Color,
    val heroStopsLight: List<Color>,
    val heroStopsDark: List<Color>,
)

private fun paletteFor(preset: LedgerThemePreset): PresetPalette = when (preset) {
    LedgerThemePreset.CLASSIC_YELLOW -> PresetPalette(
        accent = Color(0xFFFEDB5A),
        primaryLight = Color(0xFF4C4E9C),
        primaryDark = Color(0xFF9A9DF0),
        barBgLight = Color(0xFFE8E9FF),
        barBgDark = Color(0xFF23264D),
        keyBgLight = Color(0xFFFFF8DD),
        keyBgDark = Color(0xFF3A3320),
        heroStopsLight = listOf(Color(0xFFFEF4DD), Color(0xFFFEEFC3), Color(0xFFFCEAB6)),
        heroStopsDark = listOf(Color(0xFF2C2923), Color(0xFF3E392E), Color(0xFF353027)),
    )
    LedgerThemePreset.SAKURA_TEAL -> PresetPalette(
        accent = Color(0xFFF8B7B4),
        primaryLight = Color(0xFF3C8B86),
        primaryDark = Color(0xFF6EC7C1),
        barBgLight = Color(0xFFD9F0EE),
        barBgDark = Color(0xFF1E3836),
        keyBgLight = Color(0xFFFDE8E7),
        keyBgDark = Color(0xFF3C2828),
        heroStopsLight = listOf(Color(0xFFFDE8E7), Color(0xFFFEDEDD), Color(0xFFFDD3D2)),
        heroStopsDark = listOf(Color(0xFF2A1E1E), Color(0xFF3A2929), Color(0xFF312222)),
    )
    LedgerThemePreset.PEACH_BLUE -> PresetPalette(
        accent = Color(0xFFFFBB9A),
        primaryLight = Color(0xFF637AC6),
        primaryDark = Color(0xFF98AEF0),
        barBgLight = Color(0xFFD6E0FF),
        barBgDark = Color(0xFF232D4A),
        keyBgLight = Color(0xFFFFE4D6),
        keyBgDark = Color(0xFF3E2E26),
        heroStopsLight = listOf(Color(0xFFFFE8DD), Color(0xFFFFDED0), Color(0xFFFFD8C7)),
        heroStopsDark = listOf(Color(0xFF272321), Color(0xFF3D3633), Color(0xFF332C29)),
    )
    LedgerThemePreset.MINT_LILAC -> PresetPalette(
        accent = Color(0xFF78D8D7),
        primaryLight = Color(0xFF8566AA),
        primaryDark = Color(0xFFC0A2E2),
        barBgLight = Color(0xFFEBDBFD),
        barBgDark = Color(0xFF312540),
        keyBgLight = Color(0xFFCEF4F3),
        keyBgDark = Color(0xFF1F3636),
        heroStopsLight = listOf(Color(0xFFDDF7F6), Color(0xFFC4F1EF), Color(0xFFB2ECE9)),
        heroStopsDark = listOf(Color(0xFF1D2625), Color(0xFF263837), Color(0xFF21302F)),
    )
}

/** 设计令牌：所有界面只读这里的颜色，亮暗两套成对定义。 */
data class LedgerThemeTokens(
    val preset: LedgerThemePreset,
    val isDark: Boolean,
    val accent: Color,
    val accentInk: Color,
    val primary: Color,
    val barBg: Color,
    val keyBg: Color,
    val heroStops: List<Color>,
    val pageBg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val inkPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val hairline: Color,
    val trackGray: Color,
    val securityCardBg: Color,
    val securityCardAccent: Color,
    val securityTileBg: Color,
    val expense: Color,
    val income: Color,
    val transfer: Color,
    val warning: Color,
)

fun ledgerThemeTokens(preset: LedgerThemePreset, darkTheme: Boolean): LedgerThemeTokens {
    val palette = paletteFor(preset)
    val accentInk = Color(0xFF23263A)
    return if (darkTheme) {
        LedgerThemeTokens(
            preset = preset,
            isDark = true,
            accent = palette.accent,
            accentInk = accentInk,
            primary = palette.primaryDark,
            barBg = palette.barBgDark,
            keyBg = palette.keyBgDark,
            heroStops = palette.heroStopsDark,
            pageBg = Color(0xFF121320),
            surface = Color(0xFF1B1D2E),
            surfaceElevated = Color(0xFF23263B),
            inkPrimary = Color(0xFFECEEF8),
            textSecondary = Color(0xFFB4B8C9),
            textMuted = Color(0xFF8B90A8),
            hairline = Color(0xFF2D3048),
            trackGray = Color(0xFF272A40),
            securityCardBg = Color(0xFF142D24),
            securityCardAccent = Color(0xFF5BE0AC),
            securityTileBg = Color(0xFF1C3A2F),
            expense = Color(0xFFFF8A93),
            income = Color(0xFF4DDBA2),
            transfer = palette.primaryDark,
            warning = Color(0xFFF5C46B),
        )
    } else {
        LedgerThemeTokens(
            preset = preset,
            isDark = false,
            accent = palette.accent,
            accentInk = accentInk,
            primary = palette.primaryLight,
            barBg = palette.barBgLight,
            keyBg = palette.keyBgLight,
            heroStops = palette.heroStopsLight,
            pageBg = Color(0xFFF6F7FA),
            surface = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFFFFFFF),
            inkPrimary = Color(0xFF23263A),
            textSecondary = Color(0xFF6B7086),
            textMuted = Color(0xFF8E93A8),
            hairline = Color(0xFFEDEFF5),
            trackGray = Color(0xFFF1F3F8),
            securityCardBg = Color(0xFFEAF9F2),
            securityCardAccent = Color(0xFF138A5E),
            securityTileBg = Color.White.copy(alpha = 0.82f),
            expense = Color(0xFFF25C69),
            income = Color(0xFF20C28A),
            transfer = palette.primaryLight,
            warning = Color(0xFFE8A33D),
        )
    }
}

val LocalLedgerTheme = staticCompositionLocalOf {
    ledgerThemeTokens(LedgerThemePreset.CLASSIC_YELLOW, false)
}

/** 分类卡片底色：亮色取存储的马卡龙底色；暗色把 18% 分类色混入深底，避免刺眼白块。 */
fun categoryCardBg(cardBgHex: String, accentHex: String, isDark: Boolean): Color {
    if (!isDark) return parseHexColor(cardBgHex, Color(0xFFF3F4F6))
    val accent = parseHexColor(accentHex, Color(0xFF9A9DF0))
    return lerp(Color(0xFF1E2133), accent, 0.18f)
}

private fun ledgerColorScheme(tokens: LedgerThemeTokens): ColorScheme {
    val dark = tokens.isDark
    return if (dark) {
        darkColorScheme(
            primary = tokens.primary,
            onPrimary = Color(0xFF16182A),
            primaryContainer = tokens.barBg,
            onPrimaryContainer = tokens.inkPrimary,
            secondary = tokens.accent,
            onSecondary = tokens.accentInk,
            secondaryContainer = tokens.keyBg,
            onSecondaryContainer = tokens.inkPrimary,
            tertiary = tokens.income,
            onTertiary = Color(0xFF0B2A1E),
            tertiaryContainer = tokens.securityCardBg,
            onTertiaryContainer = tokens.securityCardAccent,
            error = tokens.expense,
            onError = Color(0xFF3A0B10),
            errorContainer = Color(0xFF5C1A22),
            onErrorContainer = Color(0xFFFFDADD),
            background = tokens.pageBg,
            onBackground = tokens.inkPrimary,
            surface = tokens.surface,
            onSurface = tokens.inkPrimary,
            surfaceVariant = tokens.trackGray,
            onSurfaceVariant = tokens.textSecondary,
            outline = tokens.textMuted,
            outlineVariant = tokens.hairline,
            surfaceTint = tokens.primary,
            surfaceContainerLowest = tokens.surface,
            surfaceContainerLow = tokens.surface,
            surfaceContainer = tokens.surfaceElevated,
            surfaceContainerHigh = tokens.surfaceElevated,
            surfaceContainerHighest = tokens.trackGray,
        )
    } else {
        lightColorScheme(
            primary = tokens.primary,
            onPrimary = Color.White,
            primaryContainer = tokens.barBg,
            onPrimaryContainer = tokens.primary,
            secondary = tokens.accent,
            onSecondary = tokens.accentInk,
            secondaryContainer = tokens.keyBg,
            onSecondaryContainer = tokens.inkPrimary,
            tertiary = tokens.income,
            onTertiary = Color.White,
            tertiaryContainer = tokens.securityCardBg,
            onTertiaryContainer = tokens.securityCardAccent,
            error = tokens.expense,
            onError = Color.White,
            errorContainer = Color(0xFFFFEDEF),
            onErrorContainer = Color(0xFF9A2C36),
            background = tokens.pageBg,
            onBackground = tokens.inkPrimary,
            surface = tokens.surface,
            onSurface = tokens.inkPrimary,
            surfaceVariant = tokens.trackGray,
            onSurfaceVariant = tokens.textSecondary,
            outline = tokens.textMuted,
            outlineVariant = tokens.hairline,
            surfaceTint = tokens.primary,
            surfaceContainerLowest = tokens.surface,
            surfaceContainerLow = tokens.surface,
            surfaceContainer = tokens.surfaceElevated,
            surfaceContainerHigh = tokens.surfaceElevated,
            surfaceContainerHighest = tokens.trackGray,
        )
    }
}

/** 语义色集合：亮色以品牌色为准，暗色保持可读对比。 */
data class LedgerSemanticColors(
    val expense: Color,
    val income: Color,
    val transfer: Color,
    val gainPositive: Color,
    val gainNegative: Color,
    val neutral: Color,
    val warning: Color,
)

private val LightSemantics = LedgerSemanticColors(
    expense = ExpenseCoral,
    income = IncomeGreen,
    transfer = BrandIndigo,
    gainPositive = IncomeGreen,
    gainNegative = ExpenseCoral,
    neutral = TextSecondary,
    warning = Color(0xFFE8A33D),
)

private val DarkSemantics = LedgerSemanticColors(
    expense = Color(0xFFFF8A93),
    income = Color(0xFF4DDBA2),
    transfer = Color(0xFFA9A7F0),
    gainPositive = Color(0xFF4DDBA2),
    gainNegative = Color(0xFFFF8A93),
    neutral = Color(0xFFB4B8C9),
    warning = Color(0xFFF5C46B),
)

/** 数字统一启用等宽数字特性，金额纵向对齐不跳动。 */
private fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

private fun tabularTypography(): Typography = with(Typography()) {
    Typography(
        displayLarge = displayLarge.tabular(),
        displayMedium = displayMedium.tabular(),
        displaySmall = displaySmall.tabular(),
        headlineLarge = headlineLarge.tabular(),
        headlineMedium = headlineMedium.tabular(),
        headlineSmall = headlineSmall.tabular(),
        titleLarge = titleLarge.tabular(),
        titleMedium = titleMedium.tabular(),
        titleSmall = titleSmall.tabular(),
        bodyLarge = bodyLarge.tabular(),
        bodyMedium = bodyMedium.tabular(),
        bodySmall = bodySmall.tabular(),
        labelLarge = labelLarge.tabular(),
        labelMedium = labelMedium.tabular(),
        labelSmall = labelSmall.tabular(),
    )
}

val LedgerTypography: Typography = tabularTypography()

/** 主题入口：注入指定预设的亮/暗设计令牌，系统暗色为默认。 */
@Composable
fun PortfolioManagerTheme(
    themePreset: LedgerThemePreset = LedgerThemePreset.CLASSIC_YELLOW,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val tokens = ledgerThemeTokens(themePreset, darkTheme)
    CompositionLocalProvider(LocalLedgerTheme provides tokens) {
        MaterialTheme(
            colorScheme = ledgerColorScheme(tokens),
            typography = LedgerTypography,
        ) {
            ProvideTextStyle(value = LedgerTypography.bodyMedium) { content() }
        }
    }
}

fun ledgerSemanticColors(darkTheme: Boolean): LedgerSemanticColors =
    if (darkTheme) DarkSemantics else LightSemantics

@Composable
fun ledgerSemanticColors(): LedgerSemanticColors = ledgerSemanticColors(isSystemInDarkTheme())

/** 按正负取色：正数取正利得色，负数取负利得色。 */
fun signedColor(amount: Double, positive: Color, negative: Color, neutral: Color): Color = when {
    amount > 0.0 -> positive
    amount < 0.0 -> negative
    else -> neutral
}

/** 图表分类色板：明亮且相互区分，适配卡片记账浅色纸面。 */
val ChartPalette: List<Color> = listOf(
    BrandIndigo,
    WarmYellow,
    IncomeGreen,
    ExpenseCoral,
    Color(0xFF5AA2F8),
    Color(0xFFB688E8),
    Color(0xFFF59751),
    Color(0xFF38BDF8),
    Color(0xFFF472B6),
    Color(0xFF94A3B8),
)

/** 把任意十六进制颜色安全地解析为 Compose 颜色；非法输入回退到默认色。 */
fun parseHexColor(hex: String?, fallback: Color): Color {
    val cleaned = hex?.trim()?.removePrefix("#") ?: return fallback
    val normalized = when (cleaned.length) {
        6 -> "FF$cleaned"
        8 -> cleaned
        3 -> "FF" + cleaned.map { "$it$it" }.joinToString("")
        else -> return fallback
    }
    val value = normalized.toLongOrNull(16) ?: return fallback
    return Color(value)
}
