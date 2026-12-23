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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.portfoliomanager.android.domain.UiDensity

/** 全局尺寸与层级 Design Token：统一圆角、间距、分割线、悬浮底栏与留白。 */
object LedgerDimens {
    val ScreenHorizontalPadding: Dp = 16.dp
    val CardRadius: Dp = 18.dp
    val HeroCardRadius: Dp = 20.dp
    val DialogRadius: Dp = 24.dp
    val FloatingBarRadius: Dp = 30.dp
    val FloatingBarHeight: Dp = 60.dp
    val FloatingBarHorizontalMargin: Dp = 16.dp
    val FloatingBarBottomMargin: Dp = 10.dp
    val DividerThickness: Dp = 0.5.dp
    val RowIconSize: Dp = 34.dp
    val RowDividerInset: Dp = 56.dp
    val MinTouchTarget: Dp = 40.dp
    val TransferFabSize: Dp = 52.dp
    val TransferFabBottomOffset: Dp = 84.dp
    val ScrollBottomClearance: Dp = 104.dp
    val AccountsScrollBottomClearance: Dp = 156.dp
}

/** 密度感知间距与圆角 Token：替代全局 Density 强制缩放，保证所有触控热区 ≥40dp。 */
data class LedgerSpacingTokens(
    val density: UiDensity,
    val screenHorizontal: Dp,
    val sectionGap: Dp,
    val cardPaddingHorizontal: Dp,
    val cardPaddingVertical: Dp,
    val rowPaddingHorizontal: Dp,
    val rowPaddingVertical: Dp,
    val cardRadius: Dp,
    val heroCardRadius: Dp,
    val rowIconSize: Dp,
    val minTouchTarget: Dp,
)

fun ledgerSpacingTokens(density: UiDensity): LedgerSpacingTokens = when (density) {
    UiDensity.COMPACT -> LedgerSpacingTokens(
        density = UiDensity.COMPACT,
        screenHorizontal = 14.dp,
        sectionGap = 10.dp,
        cardPaddingHorizontal = 14.dp,
        cardPaddingVertical = 11.dp,
        rowPaddingHorizontal = 14.dp,
        rowPaddingVertical = 9.dp,
        cardRadius = 16.dp,
        heroCardRadius = 20.dp,
        rowIconSize = 32.dp,
        minTouchTarget = LedgerDimens.MinTouchTarget,
    )
    UiDensity.STANDARD -> LedgerSpacingTokens(
        density = UiDensity.STANDARD,
        screenHorizontal = 16.dp,
        sectionGap = 14.dp,
        cardPaddingHorizontal = 16.dp,
        cardPaddingVertical = 14.dp,
        rowPaddingHorizontal = 16.dp,
        rowPaddingVertical = 12.dp,
        cardRadius = 18.dp,
        heroCardRadius = 22.dp,
        rowIconSize = 36.dp,
        minTouchTarget = LedgerDimens.MinTouchTarget,
    )
}

val LocalLedgerSpacing = staticCompositionLocalOf {
    ledgerSpacingTokens(UiDensity.COMPACT)
}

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
    val netWorthHeroStopsLight: List<Color>,
    val netWorthHeroStopsDark: List<Color>,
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
        netWorthHeroStopsLight = listOf(Color(0xFF5D5BB0), Color(0xFF504EA0), Color(0xFF454391)),
        netWorthHeroStopsDark = listOf(Color(0xFF47458B), Color(0xFF3A3875), Color(0xFF2E2D60)),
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
        netWorthHeroStopsLight = listOf(Color(0xFF42918B), Color(0xFF357E78), Color(0xFF2B6C67)),
        netWorthHeroStopsDark = listOf(Color(0xFF2E6864), Color(0xFF245450), Color(0xFF1B423F)),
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
        netWorthHeroStopsLight = listOf(Color(0xFF617AC7), Color(0xFF4F68B5), Color(0xFF4158A1)),
        netWorthHeroStopsDark = listOf(Color(0xFF425799), Color(0xFF34467F), Color(0xFF293868)),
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
        netWorthHeroStopsLight = listOf(Color(0xFF8467AD), Color(0xFF71559A), Color(0xFF604687)),
        netWorthHeroStopsDark = listOf(Color(0xFF5D487F), Color(0xFF4B3968), Color(0xFF3C2D54)),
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
    val netWorthHeroStops: List<Color>,
    val heroOnSurface: Color,
    val heroOnSurfaceMuted: Color,
    val heroBadgeBg: Color,
    val pageBg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val inkPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val hairline: Color,
    val insetDivider: Color,
    val subtleTagBg: Color,
    val trackGray: Color,
    val glassBarBg: Color,
    val glassBarBorder: Color,
    val glassActivePillBg: Color,
    val glassTabIconInactive: Color,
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
            netWorthHeroStops = palette.netWorthHeroStopsDark,
            heroOnSurface = Color.White,
            heroOnSurfaceMuted = Color.White.copy(alpha = 0.78f),
            heroBadgeBg = Color.White.copy(alpha = 0.16f),
            pageBg = Color(0xFF121320),
            surface = Color(0xFF1B1D2E),
            surfaceElevated = Color(0xFF23263B),
            inkPrimary = Color(0xFFECEEF8),
            textSecondary = Color(0xFFB4B8C9),
            textMuted = Color(0xFF8B90A8),
            hairline = Color(0xFF2D3048),
            insetDivider = Color(0xFF2A2E46),
            subtleTagBg = Color(0xFF262940),
            trackGray = Color(0xFF272A40),
            glassBarBg = Color(0xFF1E2134).copy(alpha = 0.88f),
            glassBarBorder = Color.White.copy(alpha = 0.11f),
            glassActivePillBg = Color.White.copy(alpha = 0.13f),
            glassTabIconInactive = Color(0xFF666C8A),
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
            netWorthHeroStops = palette.netWorthHeroStopsLight,
            heroOnSurface = Color.White,
            heroOnSurfaceMuted = Color.White.copy(alpha = 0.80f),
            heroBadgeBg = Color.White.copy(alpha = 0.17f),
            pageBg = Color(0xFFF6F7FA),
            surface = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFFFFFFF),
            inkPrimary = Color(0xFF23263A),
            textSecondary = Color(0xFF6B7086),
            textMuted = Color(0xFF8E93A8),
            hairline = Color(0xFFEDEFF5),
            insetDivider = Color(0xFFF0F2F7),
            subtleTagBg = Color(0xFFF2F4F8),
            trackGray = Color(0xFFF1F3F8),
            glassBarBg = Color(0xFFFFFFFF).copy(alpha = 0.86f),
            glassBarBorder = Color(0xFFE4E7F1).copy(alpha = 0.92f),
            glassActivePillBg = Color(0xFFEBECEF).copy(alpha = 0.88f),
            glassTabIconInactive = Color(0xFFD2D5E0),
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

private fun ledgerTypography(density: UiDensity): Typography {
    val base = Typography()
    return when (density) {
        UiDensity.COMPACT -> Typography(
            displayLarge = base.displayLarge.copy(fontSize = 44.sp, lineHeight = 50.sp, letterSpacing = (-0.8).sp).tabular(),
            displayMedium = base.displayMedium.copy(fontSize = 36.sp, lineHeight = 42.sp, letterSpacing = (-0.6).sp).tabular(),
            displaySmall = base.displaySmall.copy(fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.4).sp).tabular(),
            headlineLarge = base.headlineLarge.copy(fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.4).sp).tabular(),
            headlineMedium = base.headlineMedium.copy(fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.25).sp).tabular(),
            headlineSmall = base.headlineSmall.copy(fontSize = 19.sp, lineHeight = 25.sp, letterSpacing = (-0.2).sp).tabular(),
            titleLarge = base.titleLarge.copy(fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = (-0.15).sp).tabular(),
            titleMedium = base.titleMedium.copy(fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = (-0.1).sp).tabular(),
            titleSmall = base.titleSmall.copy(fontSize = 13.5.sp, lineHeight = 19.sp).tabular(),
            bodyLarge = base.bodyLarge.copy(fontSize = 14.5.sp, lineHeight = 20.sp).tabular(),
            bodyMedium = base.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 19.sp).tabular(),
            bodySmall = base.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp).tabular(),
            labelLarge = base.labelLarge.copy(fontSize = 13.sp, lineHeight = 18.sp).tabular(),
            labelMedium = base.labelMedium.copy(fontSize = 11.5.sp, lineHeight = 15.sp).tabular(),
            labelSmall = base.labelSmall.copy(fontSize = 10.5.sp, lineHeight = 14.sp).tabular(),
        )
        UiDensity.STANDARD -> Typography(
            displayLarge = base.displayLarge.copy(letterSpacing = (-0.8).sp).tabular(),
            displayMedium = base.displayMedium.copy(letterSpacing = (-0.6).sp).tabular(),
            displaySmall = base.displaySmall.copy(letterSpacing = (-0.4).sp).tabular(),
            headlineLarge = base.headlineLarge.copy(letterSpacing = (-0.4).sp).tabular(),
            headlineMedium = base.headlineMedium.copy(letterSpacing = (-0.25).sp).tabular(),
            headlineSmall = base.headlineSmall.copy(letterSpacing = (-0.2).sp).tabular(),
            titleLarge = base.titleLarge.copy(letterSpacing = (-0.15).sp).tabular(),
            titleMedium = base.titleMedium.copy(letterSpacing = (-0.1).sp).tabular(),
            titleSmall = base.titleSmall.tabular(),
            bodyLarge = base.bodyLarge.tabular(),
            bodyMedium = base.bodyMedium.tabular(),
            bodySmall = base.bodySmall.tabular(),
            labelLarge = base.labelLarge.tabular(),
            labelMedium = base.labelMedium.tabular(),
            labelSmall = base.labelSmall.tabular(),
        )
    }
}

val LedgerTypography: Typography = ledgerTypography(UiDensity.COMPACT)

/** 主题入口：注入亮/暗设计令牌与密度 Token（不修改全局 Density，保障触控热区 ≥40dp）。 */
@Composable
fun PortfolioManagerTheme(
    themePreset: LedgerThemePreset = LedgerThemePreset.CLASSIC_YELLOW,
    uiDensity: UiDensity = UiDensity.COMPACT,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val tokens = ledgerThemeTokens(themePreset, darkTheme)
    val spacing = ledgerSpacingTokens(uiDensity)
    val typography = ledgerTypography(uiDensity)
    CompositionLocalProvider(
        LocalLedgerTheme provides tokens,
        LocalLedgerSpacing provides spacing,
    ) {
        MaterialTheme(
            colorScheme = ledgerColorScheme(tokens),
            typography = typography,
        ) {
            ProvideTextStyle(value = typography.bodyMedium) { content() }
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
