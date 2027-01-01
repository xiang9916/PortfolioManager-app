package io.portfoliomanager.android.ui

import io.portfoliomanager.android.data.AppSnapshot
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.AssetMarket
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.DefaultCatalog
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.HomePeriod
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.Pool
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.domain.SyncMeta
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.ui.theme.LedgerDimens
import io.portfoliomanager.android.ui.theme.LedgerThemePreset
import io.portfoliomanager.android.ui.theme.categoryCardBg
import io.portfoliomanager.android.ui.theme.ledgerThemeTokens
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 纯 JVM 验证卡片记账格式化、MainUiState 派生估值与主页分类汇总（fixture 全部虚构）。 */
class UiFormatAndStateTest {
    @Test
    fun themePresetsResolveFromIdWithClassicFallbackAndExactPalettes() {
        assertEquals(LedgerThemePreset.CLASSIC_YELLOW, LedgerThemePreset.fromId("classic_yellow"))
        assertEquals(LedgerThemePreset.SAKURA_TEAL, LedgerThemePreset.fromId("sakura_teal"))
        assertEquals(LedgerThemePreset.PEACH_BLUE, LedgerThemePreset.fromId("peach_blue"))
        assertEquals(LedgerThemePreset.MINT_LILAC, LedgerThemePreset.fromId("mint_lilac"))
        assertEquals(LedgerThemePreset.CLASSIC_YELLOW, LedgerThemePreset.fromId(null))
        assertEquals(LedgerThemePreset.CLASSIC_YELLOW, LedgerThemePreset.fromId(""))
        assertEquals(LedgerThemePreset.CLASSIC_YELLOW, LedgerThemePreset.fromId("unknown_theme"))
        assertEquals(4, LedgerThemePreset.entries.size)
        assertEquals("经典奶黄", LedgerThemePreset.CLASSIC_YELLOW.label)
        assertEquals("樱粉青黛", LedgerThemePreset.SAKURA_TEAL.label)
        assertEquals("蜜桃晴蓝", LedgerThemePreset.PEACH_BLUE.label)
        assertEquals("薄荷香芋", LedgerThemePreset.MINT_LILAC.label)

        val classicLight = ledgerThemeTokens(LedgerThemePreset.CLASSIC_YELLOW, false)
        val classicDark = ledgerThemeTokens(LedgerThemePreset.CLASSIC_YELLOW, true)
        assertEquals(Color(0xFFFEDB5A), classicLight.accent)
        assertEquals(Color(0xFF4C4E9C), classicLight.primary)
        assertEquals(Color(0xFF9A9DF0), classicDark.primary)
        assertEquals(Color(0xFF23264D), classicDark.barBg)
        assertEquals(Color(0xFF3A3320), classicDark.keyBg)
        assertEquals(Color(0xFF121320), classicDark.pageBg)
        assertEquals(Color(0xFF1B1D2E), classicDark.surface)
        assertEquals(listOf(Color(0xFFFEF4DD), Color(0xFFFEEFC3), Color(0xFFFCEAB6)), classicLight.heroStops)

        val tealLight = ledgerThemeTokens(LedgerThemePreset.SAKURA_TEAL, false)
        val peachDark = ledgerThemeTokens(LedgerThemePreset.PEACH_BLUE, true)
        val mintLight = ledgerThemeTokens(LedgerThemePreset.MINT_LILAC, false)
        assertEquals(Color(0xFF3C8B86), tealLight.primary)
        assertEquals(Color(0xFFFFD8C7), ledgerThemeTokens(LedgerThemePreset.PEACH_BLUE, false).heroStops.last())
        assertEquals(Color(0xFF98AEF0), peachDark.primary)
        assertEquals(Color(0xFFC0A2E2), ledgerThemeTokens(LedgerThemePreset.MINT_LILAC, true).primary)
        assertEquals(Color(0xFF8566AA), mintLight.primary)

        assertEquals(Color(0xFFEAF4FF), categoryCardBg("#EAF4FF", "#5AA6FE", false))
        assertEquals(Color(0xFFF3F4F6), categoryCardBg("not-a-color", "#5AA6FE", false))
        assertNotEquals(Color.White, categoryCardBg("#EAF4FF", "#5AA6FE", true))

        for (preset in LedgerThemePreset.entries) {
            for (dark in listOf(false, true)) {
                val tokens = ledgerThemeTokens(preset, dark)
                val label = "${preset.id}/dark=$dark"
                assertEquals(preset, tokens.preset)
                assertEquals(dark, tokens.isDark)
                assertEquals("$label netWorthHeroStops 应为 3 色渐变", 3, tokens.netWorthHeroStops.size)
                assertEquals("$label netWorthHeroStops 三色应互不相同", 3, tokens.netWorthHeroStops.toSet().size)
                assertTrue("$label netWorthHeroStops 应为不透明渐变色", tokens.netWorthHeroStops.all { it.alpha == 1f })
                assertTrue("$label glassBarBg 应半透明", tokens.glassBarBg.alpha < 1f)
                assertTrue("$label glassBarBg 不应完全透明", tokens.glassBarBg.alpha > 0f)
                assertTrue(
                    "$label glassActivePillBg 应有可见底色",
                    tokens.glassActivePillBg.alpha > 0f && tokens.glassActivePillBg.alpha <= 1f,
                )
                assertTrue(
                    "$label insetDivider 应有可见颜色",
                    tokens.insetDivider.alpha > 0f && tokens.insetDivider.alpha <= 1f,
                )
            }
        }
        val positiveDimens = listOf(
            "ScreenHorizontalPadding" to LedgerDimens.ScreenHorizontalPadding,
            "CardRadius" to LedgerDimens.CardRadius,
            "HeroCardRadius" to LedgerDimens.HeroCardRadius,
            "DialogRadius" to LedgerDimens.DialogRadius,
            "FloatingBarRadius" to LedgerDimens.FloatingBarRadius,
            "FloatingBarHeight" to LedgerDimens.FloatingBarHeight,
            "FloatingBarHorizontalMargin" to LedgerDimens.FloatingBarHorizontalMargin,
            "FloatingBarBottomMargin" to LedgerDimens.FloatingBarBottomMargin,
            "DividerThickness" to LedgerDimens.DividerThickness,
            "RowIconSize" to LedgerDimens.RowIconSize,
            "RowDividerInset" to LedgerDimens.RowDividerInset,
            "TransferFabSize" to LedgerDimens.TransferFabSize,
            "TransferFabBottomOffset" to LedgerDimens.TransferFabBottomOffset,
            "ScrollBottomClearance" to LedgerDimens.ScrollBottomClearance,
            "AccountsScrollBottomClearance" to LedgerDimens.AccountsScrollBottomClearance,
        )
        for ((name, value) in positiveDimens) {
            assertTrue("LedgerDimens.$name 应为合理正值，实际 ${value.value}", value.value > 0f && value.value < 1_000f)
        }
    }

    @Test
    fun moneyFormattingKeepsSignsAndTrailingZeroRules() {
        assertEquals("¥999.50", formatMoney(999.5, "CNY"))
        assertEquals("¥0.00", formatMoney(-0.001, "CNY"))
        assertEquals("+$12.50", formatSignedMoney(12.5, "USD"))
        assertEquals("-$12.50", formatSignedMoney(-12.5, "USD"))
        assertEquals("+12.50%", formatPercent(12.5))
        assertEquals("12.50%", formatPercent(12.5, signed = false))
        assertEquals("¥2.5万", formatCompactMoney(25000.0, "CNY"))
        assertEquals("0.5", formatQuantity(0.5))
        assertEquals("100", formatQuantity(100.0))
        assertEquals("7.2", formatRate(7.2))
    }

    @Test
    fun trimMoneyDropsRedundantZerosForCardsAndHeroAmounts() {
        assertEquals("¥24", formatTrimMoney(24.0, "CNY"))
        assertEquals("¥120.5", formatTrimMoney(120.5, "CNY"))
        assertEquals("¥120.55", formatTrimMoney(120.55, "CNY"))
        assertEquals("$24", formatTrimMoney(24.0, "USD"))
        assertEquals("+¥24", formatTrimSignedMoney(24.0, "CNY"))
        assertEquals("-¥24", formatTrimSignedMoney(-24.0, "CNY"))
        assertEquals("¥120.5", formatPlainTrimMoney(120.5, "CNY"))
        assertEquals("--", formatTrimMoney(Double.NaN, "CNY"))
    }

    @Test
    fun signedMoneyKeepsRefundReversalAndSingleLegTransferSignsClean() {
        // Normal expense / refund (negative expense) / negative income reversal.
        assertEquals("-¥50.00", formatSignedMoney(-50.0, "CNY"))
        assertEquals("+¥30.00", formatSignedMoney(-(-30.0), "CNY"))
        assertEquals("+¥50.00", formatSignedMoney(50.0, "CNY"))
        assertEquals("-¥20.00", formatSignedMoney(-20.0, "CNY"))
        // Single-leg transfer: negative amount is an inflow, positive amount is an outflow.
        assertEquals("+¥100.00", formatSignedMoney(-(-100.0), "CNY"))
        assertEquals("-¥100.00", formatSignedMoney(-100.0, "CNY"))
    }

    @Test
    fun inputHelpersAndDateLabelsFormatCorrectly() {
        assertEquals("12.34", sanitizeDecimalInput("1a2.3.4"))
        assertEquals("100.5", plainNumber(100.5))
        assertEquals("100", plainNumber(100.0))
        assertTrue(isValidDate("2026-02-28"))
        assertFalse(isValidDate("2026-02-30"))
        assertEquals(400.0, parseAmount("400") ?: 0.0, 0.0001)
        assertEquals("2月10日", formatMonthDay("2026-02-10"))
        assertEquals("今天", formatHomeAnchorLabel(HomePeriod.DAY, "2026-02-15", "2026-02-15"))
        assertEquals("2月10日", formatHomeAnchorLabel(HomePeriod.DAY, "2026-02-10", "2026-02-15"))
        assertEquals("本月", formatHomeAnchorLabel(HomePeriod.MONTH, "2026-02-01", "2026-02-15"))
        assertEquals("2025年12月", formatHomeAnchorLabel(HomePeriod.MONTH, "2025-12-20", "2026-02-15"))
        assertEquals("今年", formatHomeAnchorLabel(HomePeriod.YEAR, "2026-01-01", "2026-02-15"))
        assertEquals("2025年", formatHomeAnchorLabel(HomePeriod.YEAR, "2025-06-01", "2026-02-15"))
    }

    private fun sampleSnapshot(): AppSnapshot {
        val debit = Account(
            id = 1L,
            uuid = "acc-1",
            name = "测试储蓄卡",
            type = AccountType.DEBIT,
            currency = "CNY",
            initialBalance = 1000.0,
        )
        val food = Category(
            id = 1L,
            uuid = "cat-1",
            name = "餐饮",
            txType = TxType.EXPENSE,
            iconKey = "restaurant",
            colorHex = "#F8C94D",
            sortOrder = 0,
            isPreset = true,
            updatedAt = 0L,
        )
        val salary = Category(
            id = 2L,
            uuid = "cat-2",
            name = "工资",
            txType = TxType.INCOME,
            iconKey = "payments",
            colorHex = "#3BC9A7",
            sortOrder = 1,
            isPreset = true,
            updatedAt = 0L,
        )
        val transactions = listOf(
            LedgerTransaction(
                id = 1L,
                uuid = "tx-1",
                txType = TxType.EXPENSE,
                accountId = 1L,
                categoryId = 1L,
                amount = 100.0,
                currency = "CNY",
                date = "2026-02-10",
                timestampMillis = 1L,
                subcategory = "午餐",
                bookId = 1L,
            ),
            LedgerTransaction(
                id = 2L,
                uuid = "tx-2",
                txType = TxType.INCOME,
                accountId = 1L,
                categoryId = 2L,
                amount = 500.0,
                currency = "CNY",
                date = "2026-02-15",
                timestampMillis = 2L,
                bookId = 1L,
            ),
        )
        val asset = Asset(
            key = "TESTUS",
            name = "测试资产",
            ticker = "TESTUS",
            market = AssetMarket.US,
            pool = Pool.OVERSEAS,
            currency = "USD",
        )
        val holding = Holding(
            assetKey = "TESTUS",
            quantity = 10.0,
            costBasis = 100.0,
            currency = "USD",
            asOfDate = "2026-02-15",
        )
        val quote = Quote(symbol = "TESTUS", price = 12.0, currency = "USD", date = "2026-02-15", source = "test")
        val fx = listOf(FxRate(currency = "USD", rateToCny = 7.0, asOfDate = "2026-02-15", source = "test"))
        return AppSnapshot(
            accounts = listOf(debit),
            categories = listOf(food, salary),
            transactions = transactions,
            assets = listOf(asset),
            holdings = listOf(holding),
            fxRates = fx,
            quotes = listOf(quote),
            syncMeta = SyncMeta(deviceId = "device-test"),
        )
    }

    @Test
    fun uiStateDerivesNetWorthSecuritiesAndMonthlyStats() {
        val state = MainUiState(
            snapshot = sampleSnapshot(),
            displayCurrency = "CNY",
            selectedYearMonth = "2026-02",
            selectedCalendarDate = "2026-02-15",
            todayDate = "2026-02-15",
        )
        assertEquals(1400.0, state.accountBalances.balanceOf(1L) ?: 0.0, 0.0001)
        assertEquals(840.0, state.portfolioValuation.totalMarketValueCny, 0.0001)
        assertEquals(700.0, state.portfolioValuation.totalCostCny, 0.0001)
        assertEquals(140.0, state.portfolioValuation.unrealizedPnlCny, 0.0001)
        assertEquals(2240.0, state.netWorthSummary.netWorthCny, 0.0001)
        assertEquals(2240.0, state.netWorthSummary.netWorthDisplay, 0.0001)
        assertEquals(1400.0, state.totalCashCny, 0.0001)
        assertEquals(28, state.monthlyStats.daily.size)
        assertEquals(28, state.calendarDayMap.size)
        assertEquals(100.0, state.monthlyStats.expenseCny, 0.0001)
        assertEquals(500.0, state.monthlyStats.incomeCny, 0.0001)
        assertEquals(400.0, state.monthlyStats.balanceCny, 0.0001)
        assertEquals("餐饮", state.monthlyStats.expenseByCategory.first().name)
        assertEquals(100.0, state.calendarDayMap.getValue("2026-02-10").expenseCny, 0.0001)
        assertEquals(500.0, state.calendarDayMap.getValue("2026-02-15").incomeCny, 0.0001)
        assertEquals("2026-02-15", state.selectedDate)
        assertTrue(state.missingFxCurrencies.isEmpty())
        assertEquals(1, state.activeAccounts.size)
    }

    @Test
    fun uiStateDerivesHomeCategoryTotalsAcrossPeriods() {
        val base = sampleSnapshot()
        val state = MainUiState(
            snapshot = base,
            displayCurrency = "CNY",
            selectedYearMonth = "2026-02",
            homePeriod = HomePeriod.MONTH,
            homeAnchorDate = "2026-02-15",
            todayDate = "2026-02-15",
        )
        assertEquals(100.0, state.homeExpenseTotalCny, 0.0001)
        assertEquals(500.0, state.homeIncomeTotalCny, 0.0001)
        val food = state.homeCategoryTotals.first { it.category.id == 1L }
        val salary = state.homeCategoryTotals.first { it.category.id == 2L }
        assertEquals(100.0, food.amountCny, 0.0001)
        assertEquals(500.0, salary.amountCny, 0.0001)

        val dayState = state.copy(homePeriod = HomePeriod.DAY, homeAnchorDate = "2026-02-15")
        assertEquals(0.0, dayState.homeExpenseTotalCny, 0.0001)
        assertEquals(500.0, dayState.homeIncomeTotalCny, 0.0001)
        val foodOnDay = dayState.homeCategoryTotals.first { it.category.id == 1L }
        assertEquals(0.0, foodOnDay.amountCny, 0.0001)

        val yearState = state.copy(homePeriod = HomePeriod.YEAR, homeAnchorDate = "2026-06-01")
        assertEquals(100.0, yearState.homeExpenseTotalCny, 0.0001)
        assertEquals(500.0, yearState.homeIncomeTotalCny, 0.0001)
    }

    @Test
    fun uiStateTracksNewUiPreferencesAndDisplayConversion() {
        val defaults = MainUiState()
        assertEquals(HomePeriod.MONTH, defaults.homePeriod)
        assertEquals(DetailsSubTab.RECORDS, defaults.detailsSubTab)
        assertFalse(defaults.privacyMasked)
        assertEquals("", defaults.searchQuery)
        assertNull(defaults.snackbarMessage)

        val state = MainUiState(
            snapshot = sampleSnapshot(),
            displayCurrency = "USD",
            selectedYearMonth = "2026-02",
            privacyMasked = true,
            searchQuery = "午餐",
            detailsSubTab = DetailsSubTab.CHARTS,
            snackbarMessage = "已保存流水",
        )
        assertTrue(state.privacyMasked)
        assertEquals("午餐", state.searchQuery)
        assertEquals(DetailsSubTab.CHARTS, state.detailsSubTab)
        assertEquals("已保存流水", state.snackbarMessage)
        assertEquals("$100", state.displayMoney(700.0))
        assertEquals("$10", state.displayPlainMoney(70.0))
        assertEquals(320.0, state.netWorthSummary.netWorthDisplay, 0.0001)
    }

    @Test
    fun uiStateExcludesNonAssetAccountsFromNetWorthButKeepsTheirBalances() {
        val base = sampleSnapshot()
        val state = MainUiState(
            snapshot = base.copy(accounts = base.accounts.map { it.copy(includeInAssets = false) }),
            displayCurrency = "CNY",
            selectedYearMonth = "2026-02",
            selectedCalendarDate = "2026-02-15",
        )
        assertEquals(0.0, state.totalCashCny, 0.0001)
        assertEquals(840.0, state.netWorthSummary.netWorthCny, 0.0001)
        assertEquals(1400.0, state.accountBalances.balanceOf(1L) ?: 0.0, 0.0001)
        assertEquals(1, state.accountBalances.accounts.size)
    }

    @Test
    fun uiStateFlagsMissingFxCurrencies() {
        val snapshot = sampleSnapshot()
        val withUnknown = MainUiState(
            snapshot = snapshot.copy(
                accounts = snapshot.accounts + Account(
                    id = 9L,
                    uuid = "acc-9",
                    name = "测试外币账户",
                    type = AccountType.CASH,
                    currency = "CHF",
                    initialBalance = 10.0,
                ),
            ),
            displayCurrency = "CNY",
            selectedYearMonth = "2026-02",
        )
        assertTrue(withUnknown.netWorthSummary.missingFxCurrencies.contains("CHF"))
        assertTrue(withUnknown.missingFxCurrencies.contains("CHF"))
    }

    @Test
    fun presetCategoriesResolveToTheirDeclaredGlyphsNeverBusFallback() {
        val expected = mapOf(
            "餐饮" to CategoryGlyph.RESTAURANT,
            "交通" to CategoryGlyph.BUS,
            "购物" to CategoryGlyph.SHOPPING,
            "娱乐" to CategoryGlyph.MICROPHONE,
            "医教" to CategoryGlyph.MEDKIT,
            "居家" to CategoryGlyph.DROPLET,
            "人情" to CategoryGlyph.HEART,
            "旅行" to CategoryGlyph.PLANE,
            "其他支出" to CategoryGlyph.MORE,
            "工资" to CategoryGlyph.BANK_CARD,
            "奖金" to CategoryGlyph.MONEY_BAG,
            "兼职" to CategoryGlyph.CLOCK,
            "理财收益" to CategoryGlyph.TREND_UP,
            "分红利息" to CategoryGlyph.TREND_UP,
            "报销" to CategoryGlyph.BANK_CARD,
            "其他收入" to CategoryGlyph.MORE,
        )
        val presets = DefaultCatalog.expenseCategories + DefaultCatalog.incomeCategories
        assertEquals(16, presets.size)
        assertEquals(expected.keys, presets.map { it.name }.toSet())
        assertEquals(16, presets.map { it.iconKey }.toSet().size)
        for (preset in presets) {
            val expectedGlyph = expected.getValue(preset.name)
            val declared = declaredCategoryGlyphFor(preset.iconKey)
            assertEquals(
                "${preset.name}/${preset.iconKey} 应有显式声明的图标映射",
                expectedGlyph,
                declared,
            )
            assertEquals(
                "${preset.name}/${preset.iconKey} 仅凭 iconKey 即可解析",
                expectedGlyph,
                resolveCategoryGlyph(preset.iconKey, categoryName = null),
            )
            assertEquals(
                "${preset.name}/${preset.iconKey} 的图标映射",
                expectedGlyph,
                resolveCategoryGlyph(preset.iconKey, preset.name),
            )
            assertEquals(
                "${preset.name} 无 iconKey 时按名称兜底",
                expectedGlyph,
                resolveCategoryGlyph(iconKey = null, categoryName = preset.name),
            )
            if (preset.name != "交通") {
                assertNotEquals(
                    "${preset.name}/${preset.iconKey} 不得误落公交车",
                    CategoryGlyph.BUS,
                    declared,
                )
            }
        }
        assertEquals(CategoryGlyph.SHOPPING, resolveCategoryGlyph("shopping_cart", "购物"))
        assertEquals(CategoryGlyph.MONEY_BAG, resolveCategoryGlyph("card_giftcard", "奖金"))
    }

    @Test
    fun presetAccountTemplatesResolveToExplicitNonFallbackGlyphs() {
        val expected = mapOf(
            "微信钱包" to CategoryGlyph.WECHAT,
            "支付宝" to CategoryGlyph.ALIPAY,
            "现金" to CategoryGlyph.CASH_BAG,
            "储蓄卡" to CategoryGlyph.BANK_CARD,
            "信用卡" to CategoryGlyph.CREDIT_CARD,
        )
        val templates = DefaultCatalog.accountTemplates
        assertEquals(expected.keys, templates.map { it.name }.toSet())
        for (template in templates) {
            assertEquals(
                template.name,
                expected.getValue(template.name),
                resolveAccountGlyph(template.name, template.type),
            )
        }
        for (type in AccountType.entries) {
            assertNotEquals(
                "账户类型 ${type.name} 不应落到默认更多图标",
                CategoryGlyph.MORE,
                resolveAccountGlyph("测试账户", type),
            )
        }
    }

    @Test
    fun trendAxisTicksAreCleanIntegersAndNeverShowSubOneLabels() {
        assertEquals(listOf(0.0, 100.0, 200.0, 300.0), trendAxisTicks(List(31) { 0.0 }))
        assertEquals(listOf(0.0, 5.0, 10.0, 15.0), trendAxisTicks(listOf(12.0, 0.0, 3.0)))
        val cases = listOf(
            List(28) { 0.0 },
            List(31) { 0.0 },
            listOf(0.3),
            listOf(12.0),
            listOf(250.0),
            listOf(1234.0),
            listOf(250000.0),
        )
        for (values in cases) {
            val ticks = trendAxisTicks(values)
            assertEquals(4, ticks.size)
            assertEquals(0.0, ticks.first(), 0.0)
            assertEquals(ticks.sorted(), ticks)
            assertEquals(ticks.size, ticks.toSet().size)
            assertTrue(
                "上界 ${ticks.last()} 应覆盖数据 ${values.maxOrNull()}",
                ticks.last() >= (values.maxOrNull() ?: 0.0),
            )
            for (tick in ticks) {
                assertEquals("刻度应为整数: $tick", kotlin.math.floor(tick), tick, 0.0)
                for (currency in listOf("CNY", "USD")) {
                    val label = formatCompactMoney(tick, currency)
                    assertFalse("刻度不应出现 <1: $label", label.contains("<1"))
                }
            }
        }
    }
}
