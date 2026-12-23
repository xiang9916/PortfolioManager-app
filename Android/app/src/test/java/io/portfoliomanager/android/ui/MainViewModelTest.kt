package io.portfoliomanager.android.ui

import io.portfoliomanager.android.data.AppSnapshot
import io.portfoliomanager.android.data.CsvImportReport
import io.portfoliomanager.android.data.JsonImportReport
import io.portfoliomanager.android.data.LedgerStore
import io.portfoliomanager.android.data.UpdateChecker
import io.portfoliomanager.android.data.UpdateSource
import io.portfoliomanager.android.data.XlsxImportReport
import io.portfoliomanager.android.data.market.AssetLookupResult
import io.portfoliomanager.android.data.market.HttpResponse
import io.portfoliomanager.android.data.market.HttpTextFetcher
import io.portfoliomanager.android.data.market.MarketDataClient
import io.portfoliomanager.android.data.market.MarketSyncResult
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
import io.portfoliomanager.android.domain.UiDensity
import io.portfoliomanager.android.domain.ValuationEngine
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.time.YearMonth

/** 纯 JVM 状态缓存回归：全部数据为虚构 fixture，不触碰 Android 运行时。 */
class MainViewModelTest {
    private fun sampleSnapshot(): AppSnapshot {
        val account = Account(
            id = 1L,
            uuid = "fixture-account-1",
            name = "虚构储蓄卡",
            type = AccountType.DEBIT,
            currency = "CNY",
            initialBalance = 500.0,
        )
        val expense = Category(
            id = 1L,
            uuid = "fixture-category-expense",
            name = "虚构餐饮",
            txType = TxType.EXPENSE,
            iconKey = "restaurant",
            colorHex = "#F5B942",
            sortOrder = 0,
            isPreset = true,
            updatedAt = 1L,
            cardBgHex = "#FFF6E0",
        )
        val income = Category(
            id = 2L,
            uuid = "fixture-category-income",
            name = "虚构收入",
            txType = TxType.INCOME,
            iconKey = "payments",
            colorHex = "#3BC9A7",
            sortOrder = 1,
            isPreset = true,
            updatedAt = 1L,
            cardBgHex = "#E8FAF2",
        )
        val transactions = listOf(
            LedgerTransaction(
                id = 1L,
                uuid = "fixture-tx-expense",
                txType = TxType.EXPENSE,
                accountId = 1L,
                categoryId = 1L,
                amount = 80.0,
                currency = "CNY",
                date = "2031-02-10",
                timestampMillis = 10L,
            ),
            LedgerTransaction(
                id = 2L,
                uuid = "fixture-tx-income",
                txType = TxType.INCOME,
                accountId = 1L,
                categoryId = 2L,
                amount = 300.0,
                currency = "CNY",
                date = "2031-02-12",
                timestampMillis = 20L,
            ),
        )
        val asset = Asset(
            key = "SAMPLEUS",
            name = "虚构示例资产",
            ticker = "SAMPLEUS",
            market = AssetMarket.US,
            pool = Pool.OVERSEAS,
            currency = "USD",
        )
        val holding = Holding(
            assetKey = "SAMPLEUS",
            quantity = 4.0,
            costBasis = 100.0,
            currency = "USD",
            asOfDate = "2031-02-12",
        )
        val quote = Quote(
            symbol = "SAMPLEUS",
            price = 30.0,
            currency = "USD",
            date = "2031-02-12",
            source = "fixture",
        )
        val fx = listOf(FxRate(currency = "USD", rateToCny = 6.0, asOfDate = "2031-02-12", source = "fixture"))
        return AppSnapshot(
            accounts = listOf(account),
            categories = listOf(expense, income),
            transactions = transactions,
            assets = listOf(asset),
            holdings = listOf(holding),
            fxRates = fx,
            quotes = listOf(quote),
            syncMeta = SyncMeta(deviceId = "fixture-device", themeId = "classic_yellow"),
        )
    }

    private fun fixtureState(): MainUiState = MainUiState(
        snapshot = sampleSnapshot(),
        displayCurrency = "CNY",
        selectedYearMonth = "2031-02",
        selectedCalendarDate = "2031-02-10",
        homePeriod = HomePeriod.MONTH,
        homeAnchorDate = "2031-02-12",
        todayDate = "2031-02-12",
    )

    /** 两只额外外币持仓 + 一个外币账户：全部为虚构代码，用于覆盖全部持仓与所需汇率的汇总。 */
    private fun multiMarketSnapshot(): AppSnapshot {
        val base = sampleSnapshot()
        val foreignCash = Account(
            id = 2L,
            uuid = "fixture-account-2",
            name = "虚构外币钱包",
            type = AccountType.CASH,
            currency = "EUR",
            initialBalance = 20.0,
        )
        val hkAsset = Asset(
            key = "SAMPLEHK",
            name = "SAMPLEHK",
            ticker = "SAMPLEHK",
            market = AssetMarket.HK,
            pool = Pool.OVERSEAS,
            currency = "HKD",
        )
        val jpAsset = Asset(
            key = "SAMPLEJP",
            name = "SAMPLEJP",
            ticker = "SAMPLEJP",
            market = AssetMarket.JP,
            pool = Pool.OVERSEAS,
            currency = "JPY",
        )
        val hkHolding = Holding(
            assetKey = "SAMPLEHK",
            quantity = 5.0,
            costBasis = 100.0,
            currency = "HKD",
            asOfDate = "2031-02-12",
        )
        val jpHolding = Holding(
            assetKey = "SAMPLEJP",
            quantity = 3.0,
            costBasis = 300.0,
            currency = "JPY",
            asOfDate = "2031-02-12",
        )
        return base.copy(
            accounts = base.accounts + foreignCash,
            assets = base.assets + hkAsset + jpAsset,
            holdings = base.holdings + hkHolding + jpHolding,
        )
    }

    @Test
    fun uiOnlyCopiesReuseDerivedSummaryMonthlyAndHomeReferences() {
        val state = fixtureState()
        val copied = state.copy(
            searchQuery = "虚构",
            snackbarMessage = "已保存",
            errorMessage = "提示",
            privacyMasked = true,
            detailsSubTab = DetailsSubTab.CHARTS,
            selectedCalendarDate = "2031-02-12",
            loading = true,
        )
        assertSame(state.netWorthSummary, copied.netWorthSummary)
        assertSame(state.monthlyStats, copied.monthlyStats)
        assertSame(state.homeCategoryTotals, copied.homeCategoryTotals)
        assertSame(state.fxRates, copied.fxRates)
        assertSame(state.activeAccounts, copied.activeAccounts)
        assertSame(state.derivedIndex, copied.derivedIndex)
    }

    @Test
    fun preferenceCopiesRecomputeOnlyAffectedDerivedItems() {
        val state = fixtureState()
        val usd = state.copy(displayCurrency = "USD")
        assertNotSame(state.netWorthSummary, usd.netWorthSummary)
        assertEquals("USD", usd.netWorthSummary.displayCurrency)
        assertEquals(usd.netWorthSummary.netWorthCny / 6.0, usd.netWorthSummary.netWorthDisplay, 1e-9)
        assertSame(state.monthlyStats, usd.monthlyStats)
        assertSame(state.homeCategoryTotals, usd.homeCategoryTotals)

        val nextMonth = state.copy(selectedYearMonth = "2031-03")
        assertSame(state.netWorthSummary, nextMonth.netWorthSummary)
        assertNotSame(state.monthlyStats, nextMonth.monthlyStats)
        assertEquals("2031-03", nextMonth.monthlyStats.monthKey)
        assertSame(state.homeCategoryTotals, nextMonth.homeCategoryTotals)

        val day = state.copy(homePeriod = HomePeriod.DAY, homeAnchorDate = "2031-02-10")
        assertSame(state.netWorthSummary, day.netWorthSummary)
        assertSame(state.monthlyStats, day.monthlyStats)
        assertNotSame(state.homeCategoryTotals, day.homeCategoryTotals)
        assertEquals(80.0, day.homeExpenseTotalCny, 1e-9)
        assertEquals(0.0, day.homeIncomeTotalCny, 1e-9)
    }

    @Test
    fun syncMetaOnlySnapshotChangeReusesAllValuationCaches() {
        val state = fixtureState()
        val themed = state.copy(
            snapshot = state.snapshot.copy(syncMeta = state.snapshot.syncMeta.copy(themeId = "mint_lilac")),
        )
        assertEquals("mint_lilac", themed.snapshot.syncMeta.themeId)
        assertSame(state.netWorthSummary, themed.netWorthSummary)
        assertSame(state.monthlyStats, themed.monthlyStats)
        assertSame(state.homeCategoryTotals, themed.homeCategoryTotals)
    }

    @Test
    fun viewModelUiOnlyMutationsReuseDerivedReferences() {
        val store = FakeLedgerStore(sampleSnapshot())
        val viewModel = MainViewModel(store, now = { 42L }, today = { "2031-02-12" })
        try {
            awaitUntil { viewModel.state.value.activeAccounts.isNotEmpty() && !viewModel.state.value.loading }
            val before = viewModel.state.value
            viewModel.setSearchQuery("虚构")
            viewModel.togglePrivacyMasked()
            viewModel.setDetailsSubTab(DetailsSubTab.CHARTS)
            viewModel.selectCalendarDate("2031-02-12")
            viewModel.postMessage("已保存")
            viewModel.postError("提示")
            viewModel.clearMessage()
            val after = viewModel.state.value
            assertEquals("虚构", after.searchQuery)
            assertEquals(true, after.privacyMasked)
            assertEquals(DetailsSubTab.CHARTS, after.detailsSubTab)
            assertEquals("2031-02-12", after.selectedCalendarDate)
            assertSame(before.derivedIndex, after.derivedIndex)
            assertSame(before.netWorthSummary, after.netWorthSummary)
            assertSame(before.monthlyStats, after.monthlyStats)
            assertSame(before.homeCategoryTotals, after.homeCategoryTotals)
        } finally {
            viewModel.close()
        }
    }

    @Test
    fun setThemePresetIsOptimisticPersistsWithoutReloadAndKeepsSnapshotData() {
        val store = FakeLedgerStore(sampleSnapshot())
        val viewModel = MainViewModel(store, now = { 42L }, today = { "2031-02-12" })
        try {
            awaitUntil { viewModel.state.value.activeAccounts.isNotEmpty() && !viewModel.state.value.loading }
            val before = viewModel.state.value
            val loadsBefore = store.loadSnapshotCalls
            viewModel.setThemePreset("mint_lilac")
            val immediate = viewModel.state.value
            assertEquals("mint_lilac", immediate.snapshot.syncMeta.themeId)
            assertSame(before.activeAccounts, immediate.activeAccounts)
            assertSame(before.activeTransactions, immediate.activeTransactions)
            assertSame(before.netWorthSummary, immediate.netWorthSummary)
            assertSame(before.monthlyStats, immediate.monthlyStats)
            assertSame(before.homeCategoryTotals, immediate.homeCategoryTotals)

            awaitUntil { store.persistedThemeId == "mint_lilac" }
            assertEquals(1, store.setThemeCalls)
            assertEquals(loadsBefore, store.loadSnapshotCalls)
            val settled = viewModel.state.value
            assertEquals("mint_lilac", settled.snapshot.syncMeta.themeId)
            assertEquals(sampleSnapshot().accounts, settled.snapshot.accounts)
            assertEquals(sampleSnapshot().transactions, settled.snapshot.transactions)
            assertEquals(sampleSnapshot().holdings, settled.snapshot.holdings)
        } finally {
            viewModel.close()
        }
    }

    @Test
    fun setUiDensityIsOptimisticPersistsWithoutReloadAndKeepsSnapshotData() {
        val store = FakeLedgerStore(sampleSnapshot())
        val viewModel = MainViewModel(store, now = { 42L }, today = { "2031-02-12" })
        try {
            awaitUntil { viewModel.state.value.activeAccounts.isNotEmpty() && !viewModel.state.value.loading }
            val before = viewModel.state.value
            val loadsBefore = store.loadSnapshotCalls
            viewModel.setUiDensity(UiDensity.STANDARD.id)
            val immediate = viewModel.state.value
            assertEquals("standard", immediate.snapshot.syncMeta.uiDensity)
            assertSame(before.activeAccounts, immediate.activeAccounts)
            assertSame(before.activeTransactions, immediate.activeTransactions)
            assertSame(before.netWorthSummary, immediate.netWorthSummary)
            assertSame(before.monthlyStats, immediate.monthlyStats)
            assertSame(before.homeCategoryTotals, immediate.homeCategoryTotals)

            awaitUntil { store.persistedUiDensity == "standard" }
            assertEquals(1, store.setUiDensityCalls)
            assertEquals(loadsBefore, store.loadSnapshotCalls)
            val settled = viewModel.state.value
            assertEquals("standard", settled.snapshot.syncMeta.uiDensity)
            assertEquals(sampleSnapshot().accounts, settled.snapshot.accounts)
            assertEquals(sampleSnapshot().transactions, settled.snapshot.transactions)
            assertEquals(sampleSnapshot().holdings, settled.snapshot.holdings)
        } finally {
            viewModel.close()
        }
    }

    @Test
    fun setUiDensityRejectsUnknownIdWithoutPersisting() {
        val store = FakeLedgerStore(sampleSnapshot())
        val viewModel = MainViewModel(store, now = { 42L }, today = { "2031-02-12" })
        try {
            awaitUntil { viewModel.state.value.activeAccounts.isNotEmpty() && !viewModel.state.value.loading }
            viewModel.setUiDensity("ultra_dense")
            assertTrue(viewModel.state.value.errorMessage.orEmpty().isNotBlank())
            assertEquals("compact", viewModel.state.value.snapshot.syncMeta.uiDensity)
            assertEquals(0, store.setUiDensityCalls)
        } finally {
            viewModel.close()
        }
    }

    @Test
    fun shiftMonthClearsSelectedDateToAvoidStaleCrossMonthFilter() {
        val store = FakeLedgerStore(sampleSnapshot())
        val viewModel = MainViewModel(store, now = { 42L }, today = { "2031-02-12" })
        try {
            awaitUntil { viewModel.state.value.activeAccounts.isNotEmpty() && !viewModel.state.value.loading }
            viewModel.selectCalendarDate("2031-02-12")
            assertEquals("2031-02-12", viewModel.state.value.selectedDate)

            viewModel.shiftMonth(1)
            assertEquals("2031-03", viewModel.state.value.selectedYearMonth)
            assertNull(viewModel.state.value.selectedCalendarDate)
            assertNull(viewModel.state.value.selectedDate)
        } finally {
            viewModel.close()
        }
    }

    @Test
    fun shiftMonthBackToCurrentMonthAlsoClearsSelectedDate() {
        val store = FakeLedgerStore(sampleSnapshot())
        val currentMonth = YearMonth.now().toString()
        val today = "$currentMonth-12"
        val viewModel = MainViewModel(store, now = { 42L }, today = { today })
        try {
            awaitUntil { viewModel.state.value.activeAccounts.isNotEmpty() && !viewModel.state.value.loading }
            viewModel.selectCalendarDate(today)
            assertEquals(today, viewModel.state.value.selectedDate)

            viewModel.shiftMonth(-1)
            assertNull(viewModel.state.value.selectedDate)
            viewModel.shiftMonth(1)
            assertEquals(currentMonth, viewModel.state.value.selectedYearMonth)
            assertNull(viewModel.state.value.selectedCalendarDate)
            assertNull(viewModel.state.value.selectedDate)
        } finally {
            viewModel.close()
        }
    }

    @Test
    fun normalizedFxFastPathMatchesLegacyValuationResults() {
        val snapshot = sampleSnapshot()
        val state = fixtureState()
        val legacyNet = ValuationEngine.netWorth(
            accounts = snapshot.accounts,
            transactions = snapshot.transactions,
            holdings = snapshot.holdings,
            assets = snapshot.assets,
            quotes = state.quotesByKey,
            fxRates = state.fxRates,
            displayCurrency = "USD",
        )
        val fastNet = ValuationEngine.netWorthNormalized(
            accounts = snapshot.accounts,
            transactions = snapshot.transactions,
            holdings = snapshot.holdings,
            assets = snapshot.assets,
            quotes = state.quotesByKey,
            normalizedFxRates = state.normalizedFxRates,
            displayCurrency = "USD",
        )
        assertEquals(legacyNet, fastNet)
        assertEquals(
            ValuationEngine.monthlySummary(snapshot.transactions, snapshot.categories, 2031, 2, state.fxRates),
            ValuationEngine.monthlySummaryNormalized(
                snapshot.transactions,
                snapshot.categories,
                2031,
                2,
                state.normalizedFxRates,
            ),
        )
        assertEquals(
            ValuationEngine.computeCategoryTotalsForPeriod(
                HomePeriod.MONTH,
                "2031-02-12",
                snapshot.categories,
                snapshot.transactions,
                state.fxRates,
            ),
            ValuationEngine.computeCategoryTotalsForPeriodNormalized(
                HomePeriod.MONTH,
                "2031-02-12",
                snapshot.categories,
                snapshot.transactions,
                state.normalizedFxRates,
            ),
        )
        assertEquals(
            ValuationEngine.convert(120.0, "USD", "CNY", state.fxRates),
            ValuationEngine.convertNormalized(120.0, "USD", "CNY", state.normalizedFxRates),
        )
    }

    @Test
    fun categoryGlyphInkSelectsDarkInkOnBrightAndWhiteOnDeepColors() {
        assertEquals(Color(0xFF1F2336), categoryGlyphInk(Color(0xFFF5B942)))
        assertEquals(Color(0xFF1F2336), categoryGlyphInk(Color(0xFFF59751)))
        assertEquals(Color(0xFF1F2336), categoryGlyphInk(Color(0xFF94A3B8)))
        assertEquals(Color.White, categoryGlyphInk(Color(0xFF5553A6)))
    }

    @Test
    fun closeQueuesRepositoryCloseOnExecutorThread() {
        val store = FakeLedgerStore(sampleSnapshot())
        val viewModel = MainViewModel(store, now = { 42L }, today = { "2031-02-12" })
        awaitUntil { viewModel.state.value.activeAccounts.isNotEmpty() && !viewModel.state.value.loading }
        viewModel.close()
        awaitUntil { store.closed }
        assertEquals("portfolio-ledger-db", store.closeThreadName)
    }

    @Test
    fun saveSecurityHoldingWithAutoFetchPersistsFetchedQuoteFxRateAndResolvedName() {
        val store = FakeLedgerStore(sampleSnapshot())
        val market = FakeMarketDataClient()
        val fetchedQuote = Quote(
            symbol = "FIXALPHA",
            price = 12.5,
            currency = "USD",
            date = "2031-02-13",
            source = "fixture",
        )
        val fetchedFx = FxRate(currency = "USD", rateToCny = 6.5, asOfDate = "2031-02-13", source = "fixture")
        market.quoteToReturn = fetchedQuote to "虚构解析名称"
        market.fxToReturn = fetchedFx
        val viewModel = MainViewModel(store, marketClient = market, now = { 42L }, today = { "2031-02-13" })
        try {
            awaitUntil { viewModel.state.value.activeAccounts.isNotEmpty() && !viewModel.state.value.loading }
            val asset = Asset(
                key = "FIXALPHA",
                name = "",
                ticker = "FIXA",
                market = AssetMarket.US,
                pool = Pool.OVERSEAS,
                currency = "USD",
            )
            val holding = Holding(
                assetKey = "FIXALPHA",
                quantity = 2.0,
                costBasis = 50.0,
                currency = "USD",
                asOfDate = "2031-02-13",
            )
            viewModel.saveSecurityHolding(asset, holding, quote = null, autoFetchQuote = true)
            awaitUntil {
                store.marketSyncCalls == 1 &&
                    viewModel.state.value.snapshot.quotes.any { it.symbol == "FIXALPHA" && it.price == 12.5 } &&
                    !viewModel.state.value.syncingMarket
            }
            val state = viewModel.state.value
            assertEquals(1, store.savedHoldingCalls)
            val saved = store.lastSavedHolding
            assertTrue(saved != null)
            val savedHolding = saved!!
            assertEquals("FIXALPHA", savedHolding.first.key)
            assertEquals(2.0, savedHolding.second.quantity, 0.0)
            assertNull(savedHolding.third)
            assertEquals(listOf(Triple("FIXALPHA", "FIXA", "USD")), market.quoteCalls)
            assertEquals(listOf("USD"), market.fxCalls)
            assertEquals(1, store.marketSyncCalls)
            assertEquals(listOf(fetchedQuote), store.appliedQuotes)
            assertEquals(listOf(fetchedFx), store.appliedFxRates)
            assertEquals(mapOf("FIXALPHA" to "虚构解析名称"), store.appliedAssetNames)
            assertEquals(fetchedQuote, state.quotesByKey["FIXALPHA"])
            assertEquals("虚构解析名称", state.assetsByKey.getValue("FIXALPHA").name)
            assertEquals(2.0, state.holdingsByKey.getValue("FIXALPHA").quantity, 0.0)
            assertEquals(fetchedFx, state.snapshot.fxRates.first { it.currency == "USD" })
            assertTrue(state.snapshot.quotes.any { it.symbol == "SAMPLEUS" })
            assertTrue(state.snackbarMessage.orEmpty().contains("已更新 FIXALPHA 最新价"))
            assertNull(state.errorMessage)
            assertEquals(false, state.syncingMarket)
        } finally {
            viewModel.close()
        }
    }

    @Test
    fun refreshAllMarketDataFetchesAllHoldingsAndFxRatesAppliesSnapshotAndReportsSummary() {
        val store = FakeLedgerStore(multiMarketSnapshot())
        val market = FakeMarketDataClient()
        val fetchedQuotes = listOf(
            Quote(symbol = "SAMPLEUS", price = 34.5, currency = "USD", date = "2031-02-13", source = "fixture"),
            Quote(symbol = "SAMPLEHK", price = 8.2, currency = "HKD", date = "2031-02-13", source = "fixture"),
            Quote(symbol = "SAMPLEJP", price = 1500.0, currency = "JPY", date = "2031-02-13", source = "fixture"),
        )
        val fetchedFx = listOf(
            FxRate(currency = "USD", rateToCny = 6.4, asOfDate = "2031-02-13", source = "fixture"),
            FxRate(currency = "HKD", rateToCny = 0.82, asOfDate = "2031-02-13", source = "fixture"),
            FxRate(currency = "JPY", rateToCny = 0.046, asOfDate = "2031-02-13", source = "fixture"),
            FxRate(currency = "EUR", rateToCny = 7.8, asOfDate = "2031-02-13", source = "fixture"),
        )
        val fetchedNames = mapOf("SAMPLEHK" to "虚构港股名称", "SAMPLEJP" to "虚构日股名称")
        market.syncResult = MarketSyncResult(fetchedQuotes, fetchedFx, fetchedNames, emptyList(), emptyList())
        val expectedAssets = multiMarketSnapshot().assets.associateBy { it.key }
        val expectedHoldings = multiMarketSnapshot().holdings
        val viewModel = MainViewModel(store, marketClient = market, now = { 42L }, today = { "2031-02-13" })
        try {
            awaitUntil { viewModel.state.value.activeAccounts.size == 2 && !viewModel.state.value.loading }
            viewModel.refreshAllMarketData()
            awaitUntil {
                store.marketSyncCalls == 1 &&
                    !viewModel.state.value.syncingMarket &&
                    viewModel.state.value.snapshot.quotes.any { it.symbol == "SAMPLEHK" }
            }
            val state = viewModel.state.value
            assertEquals(1, market.syncCalls)
            assertEquals("portfolio-market-sync", market.syncThreadName)
            assertEquals(expectedAssets, market.syncAssets)
            assertEquals(expectedHoldings, market.syncHoldings)
            assertEquals(setOf("CNY", "EUR", "USD", "HKD", "JPY"), market.syncCurrencies)
            assertEquals(fetchedQuotes, store.appliedQuotes)
            assertEquals(fetchedFx, store.appliedFxRates)
            assertEquals(fetchedNames, store.appliedAssetNames)
            for (quote in fetchedQuotes) assertEquals(quote, state.quotesByKey[quote.symbol])
            for (rate in fetchedFx) assertEquals(rate, state.snapshot.fxRates.first { it.currency == rate.currency })
            assertEquals("虚构港股名称", state.assetsByKey.getValue("SAMPLEHK").name)
            assertEquals("虚构日股名称", state.assetsByKey.getValue("SAMPLEJP").name)
            assertEquals("已更新行情 3 只、汇率 4 项", state.snackbarMessage)
            assertNull(state.errorMessage)
            assertEquals(false, state.syncingMarket)
        } finally {
            viewModel.close()
        }
    }

    @Test
    fun refreshAllMarketDataAllFailuresReportErrorAndResetSyncingMarket() {
        val store = FakeLedgerStore(multiMarketSnapshot())
        val market = FakeMarketDataClient()
        market.syncResult = MarketSyncResult(
            quotes = emptyList(),
            fxRates = emptyList(),
            assetNames = emptyMap(),
            failedSymbols = listOf("SAMPLEUS", "SAMPLEHK", "SAMPLEJP"),
            failedCurrencies = listOf("USD", "HKD", "JPY", "EUR"),
        )
        val viewModel = MainViewModel(store, marketClient = market, now = { 42L }, today = { "2031-02-13" })
        try {
            awaitUntil { viewModel.state.value.activeAccounts.size == 2 && !viewModel.state.value.loading }
            val before = viewModel.state.value
            viewModel.refreshAllMarketData()
            awaitUntil { !viewModel.state.value.syncingMarket && viewModel.state.value.errorMessage != null }
            val state = viewModel.state.value
            assertEquals("行情刷新失败（共 7 项未能获取），请检查网络连接或证券代码", state.errorMessage)
            assertNull(state.snackbarMessage)
            assertEquals(0, store.marketSyncCalls)
            assertEquals("portfolio-market-sync", market.syncThreadName)
            assertEquals(30.0, state.quotesByKey.getValue("SAMPLEUS").price, 0.0)
            assertSame(before.derivedIndex, state.derivedIndex)
            assertEquals(false, state.syncingMarket)
        } finally {
            viewModel.close()
        }

        val throwingStore = FakeLedgerStore(multiMarketSnapshot())
        val throwingMarket = FakeMarketDataClient()
        throwingMarket.syncFailure = IllegalStateException("虚构离线")
        val throwingViewModel = MainViewModel(
            throwingStore,
            marketClient = throwingMarket,
            now = { 42L },
            today = { "2031-02-13" },
        )
        try {
            awaitUntil { throwingViewModel.state.value.activeAccounts.size == 2 && !throwingViewModel.state.value.loading }
            throwingViewModel.refreshAllMarketData()
            awaitUntil { !throwingViewModel.state.value.syncingMarket && throwingViewModel.state.value.errorMessage != null }
            val state = throwingViewModel.state.value
            assertEquals("刷新行情失败：虚构离线", state.errorMessage)
            assertEquals(0, throwingStore.marketSyncCalls)
            assertEquals(false, state.syncingMarket)
        } finally {
            throwingViewModel.close()
        }
    }

    @Test
    fun refreshFxRatesOnlinePersistsRatesAndUpdatesSnapshot() {
        val store = FakeLedgerStore(sampleSnapshot())
        val market = FakeMarketDataClient()
        val fetchedFx = listOf(
            FxRate(currency = "USD", rateToCny = 6.5, asOfDate = "2031-02-13", source = "fixture"),
            FxRate(currency = "EUR", rateToCny = 7.9, asOfDate = "2031-02-13", source = "fixture"),
        )
        market.syncResult = MarketSyncResult(emptyList(), fetchedFx, emptyMap(), emptyList(), emptyList())
        val viewModel = MainViewModel(store, marketClient = market, now = { 42L }, today = { "2031-02-13" })
        try {
            awaitUntil { viewModel.state.value.activeAccounts.isNotEmpty() && !viewModel.state.value.loading }
            val before = viewModel.state.value
            viewModel.refreshFxRatesOnline()
            awaitUntil {
                store.marketSyncCalls == 1 &&
                    !viewModel.state.value.syncingMarket &&
                    viewModel.state.value.snapshot.fxRates.any { it.currency == "USD" && it.rateToCny == 6.5 }
            }
            val state = viewModel.state.value
            assertEquals(1, market.syncCalls)
            assertTrue(market.syncAssets.isEmpty())
            assertTrue(market.syncHoldings.isEmpty())
            assertEquals(DefaultCatalog.currencies.map { it.code }.toSet(), market.syncCurrencies)
            assertTrue(store.appliedQuotes.isEmpty())
            assertEquals(fetchedFx, store.appliedFxRates)
            assertTrue(store.appliedAssetNames.isEmpty())
            assertEquals(fetchedFx, state.snapshot.fxRates)
            assertEquals(6.5, state.fxRates.getValue("USD"), 0.0)
            assertEquals("已联网更新 2 项汇率", state.snackbarMessage)
            assertNull(state.errorMessage)
            assertEquals(false, state.syncingMarket)
            assertNotSame(before.derivedIndex, state.derivedIndex)
        } finally {
            viewModel.close()
        }
    }

    @Test
    fun lookupAssetOnlineDeliversClientResultAndRejectsBlankCode() {
        val store = FakeLedgerStore(sampleSnapshot())
        val market = FakeMarketDataClient()
        val expected = AssetLookupResult(
            key = "SAMPLEUS",
            ticker = "SAMPLEUS",
            name = "虚构在线查询资产",
            price = 33.25,
            currency = "USD",
            date = "2031-02-12",
            source = "fixture",
        )
        market.lookupResult = expected
        val viewModel = MainViewModel(store, marketClient = market, now = { 42L }, today = { "2031-02-12" })
        try {
            awaitUntil { viewModel.state.value.activeAccounts.isNotEmpty() && !viewModel.state.value.loading }
            val received = AtomicReference<Result<AssetLookupResult>?>(null)
            viewModel.lookupAssetOnline("  SAMPLEUS ") { received.set(it) }
            awaitUntil { received.get() != null }
            assertEquals(expected, received.get()!!.getOrThrow())
            assertEquals(listOf("SAMPLEUS"), market.lookupCalls)

            val blank = AtomicReference<Result<AssetLookupResult>?>(null)
            viewModel.lookupAssetOnline("   ") { blank.set(it) }
            val blankResult = blank.get()
            assertTrue(blankResult != null && blankResult!!.isFailure)
            val error = blankResult!!.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
            assertEquals("请先填写证券代码", error?.message)
            assertEquals(listOf("SAMPLEUS"), market.lookupCalls)
        } finally {
            viewModel.close()
        }
    }

    @Test
    fun syncingMarketFlagIsUiOnlyAndNeverRecomputesDerivedIndex() {
        val store = FakeLedgerStore(sampleSnapshot())
        val market = FakeMarketDataClient()
        val enteredSync = CountDownLatch(1)
        val releaseSync = CountDownLatch(1)
        market.enteredSync = enteredSync
        market.releaseSync = releaseSync
        val viewModel = MainViewModel(store, marketClient = market, now = { 42L }, today = { "2031-02-12" })
        try {
            awaitUntil { viewModel.state.value.activeAccounts.isNotEmpty() && !viewModel.state.value.loading }
            val before = viewModel.state.value
            assertSame(before.derivedIndex, before.copy(syncingMarket = true).derivedIndex)
            viewModel.refreshAllMarketData()
            awaitUntil { market.syncCalls == 1 }
            val syncing = viewModel.state.value
            assertTrue(syncing.syncingMarket)
            assertEquals(before.snapshot, syncing.snapshot)
            assertSame(before.derivedIndex, syncing.derivedIndex)
            assertSame(before.netWorthSummary, syncing.netWorthSummary)
            assertSame(before.monthlyStats, syncing.monthlyStats)
            assertSame(before.homeCategoryTotals, syncing.homeCategoryTotals)
            assertSame(before.fxRates, syncing.fxRates)
            releaseSync.countDown()
            awaitUntil { !viewModel.state.value.syncingMarket && viewModel.state.value.snackbarMessage != null }
            val settled = viewModel.state.value
            assertNull(settled.errorMessage)
            assertSame(before.derivedIndex, settled.derivedIndex)
            assertSame(before.netWorthSummary, settled.netWorthSummary)
            assertSame(before.monthlyStats, settled.monthlyStats)
            assertSame(before.homeCategoryTotals, settled.homeCategoryTotals)
        } finally {
            releaseSync.countDown()
            viewModel.close()
        }
    }

    @Test
    fun startupSilentlyChecksUpdatesAndManualCheckReportsAvailableRelease() {
        val store = FakeLedgerStore(sampleSnapshot())
        val checker = UpdateChecker(HttpTextFetcher { _, _ ->
            HttpResponse(200, """[{"tag_name":"v9.9.9","name":"虚构新版本","draft":false}]""")
        })
        val viewModel = MainViewModel(
            store,
            now = { 42L },
            today = { "2031-02-12" },
            updateChecker = checker,
            currentVersion = "1.0.0",
        )
        try {
            awaitUntil {
                !viewModel.state.value.updateState.checking &&
                    viewModel.state.value.updateState.latestTag == "v9.9.9"
            }
            val silent = viewModel.state.value.updateState
            assertTrue(silent.available)
            assertEquals(UpdateSource.GITHUB, silent.latestSource)
            assertNull(silent.message)
            assertNull(silent.errorMessage)

            viewModel.checkForUpdates(manual = true)
            awaitUntil {
                !viewModel.state.value.updateState.checking &&
                    viewModel.state.value.updateState.message != null
            }
            val manual = viewModel.state.value.updateState
            assertTrue(manual.available)
            assertTrue(manual.message.orEmpty().contains("v9.9.9"))
            assertNull(manual.errorMessage)
        } finally {
            viewModel.close()
        }
    }

    private fun awaitUntil(timeoutMillis: Long = 3_000L, condition: () -> Boolean) {
        val deadline = System.nanoTime() + timeoutMillis * 1_000_000L
        while (!condition()) {
            if (System.nanoTime() > deadline) throw AssertionError("等待后台状态超时")
            Thread.sleep(5L)
        }
    }
}

/** 仅实现本测试用到的内存账本边界；其余写操作保持显式失败，避免伪验证。 */
private class FakeLedgerStore(initial: AppSnapshot) : LedgerStore {
    @Volatile var snapshot: AppSnapshot = initial
    @Volatile var loadSnapshotCalls: Int = 0
    @Volatile var setThemeCalls: Int = 0
    @Volatile var persistedThemeId: String? = null
    @Volatile var setUiDensityCalls: Int = 0
    @Volatile var persistedUiDensity: String? = null
    @Volatile var closed: Boolean = false
    @Volatile var closeThreadName: String? = null
    @Volatile var savedHoldingCalls: Int = 0
    @Volatile var lastSavedHolding: Triple<Asset, Holding, Quote?>? = null
    @Volatile var marketSyncCalls: Int = 0
    @Volatile var appliedQuotes: List<Quote> = emptyList()
    @Volatile var appliedFxRates: List<FxRate> = emptyList()
    @Volatile var appliedAssetNames: Map<String, String> = emptyMap()

    override fun loadSnapshot(): AppSnapshot {
        loadSnapshotCalls += 1
        return snapshot
    }

    override fun setThemeId(themeId: String) {
        setThemeCalls += 1
        persistedThemeId = themeId
        snapshot = snapshot.copy(syncMeta = snapshot.syncMeta.copy(themeId = themeId))
    }

    override fun setUiDensity(densityId: String) {
        setUiDensityCalls += 1
        persistedUiDensity = densityId
        snapshot = snapshot.copy(syncMeta = snapshot.syncMeta.copy(uiDensity = densityId))
    }

    override fun close() {
        closeThreadName = Thread.currentThread().name
        closed = true
    }

    override fun upsertAccount(account: Account): Long = error("unused")
    override fun softDeleteAccount(accountId: Long, deletedAt: Long): Int = error("unused")
    override fun upsertCategory(category: Category): Long = error("unused")
    override fun addOrUpdateTransaction(transaction: LedgerTransaction): Long = error("unused")
    override fun softDeleteTransaction(transactionId: Long, deletedAt: Long): Int = error("unused")
    override fun upsertSecurityHolding(asset: Asset, holding: Holding, quote: Quote?): Long {
        savedHoldingCalls += 1
        lastSavedHolding = Triple(asset, holding, quote)
        val current = snapshot
        val assets = if (current.assets.any { it.key == asset.key }) {
            current.assets.map { if (it.key == asset.key) asset else it }
        } else {
            current.assets + asset
        }
        val holdings = if (current.holdings.any { it.assetKey == holding.assetKey }) {
            current.holdings.map { if (it.assetKey == holding.assetKey) holding else it }
        } else {
            current.holdings + holding
        }
        val quotes = if (quote == null) current.quotes else replaceQuote(current.quotes, quote)
        snapshot = current.copy(assets = assets, holdings = holdings, quotes = quotes)
        return 1L
    }
    override fun deleteSecurityHolding(assetKey: String): Int = error("unused")
    override fun upsertQuote(quote: Quote): Long = error("unused")
    override fun upsertFxRate(rate: FxRate): Long = error("unused")
    override fun applyMarketSync(quotes: List<Quote>, fxRates: List<FxRate>, assetNames: Map<String, String>): Int {
        marketSyncCalls += 1
        appliedQuotes = quotes
        appliedFxRates = fxRates
        appliedAssetNames = assetNames
        val current = snapshot
        var nextQuotes = current.quotes
        for (quote in quotes) nextQuotes = replaceQuote(nextQuotes, quote)
        var nextFxRates = current.fxRates
        for (rate in fxRates) nextFxRates = replaceFxRate(nextFxRates, rate)
        var applied = quotes.size + fxRates.size
        val nextAssets = current.assets.map { asset ->
            val fetchedName = assetNames[asset.key]
            if (!fetchedName.isNullOrBlank() && (asset.name.isBlank() || asset.name == asset.key)) {
                applied += 1
                asset.copy(name = fetchedName)
            } else {
                asset
            }
        }
        snapshot = current.copy(assets = nextAssets, quotes = nextQuotes, fxRates = nextFxRates)
        return applied
    }
    override fun exportBackupJson(): String = error("unused")
    override fun importBackupJson(jsonText: String, clearPortfolio: Boolean, clearLedger: Boolean): JsonImportReport = error("unused")
    override fun exportTransactionsCsv(): String = error("unused")
    override fun exportHoldingsCsv(): String = error("unused")
    override fun importCsvBytes(bytes: ByteArray, defaultAccountId: Long): CsvImportReport = error("unused")
    override fun importBudgetXlsxBytes(bytes: ByteArray, clearLedger: Boolean): XlsxImportReport = error("unused")
}

private fun replaceQuote(quotes: List<Quote>, quote: Quote): List<Quote> =
    quotes.filterNot { it.symbol == quote.symbol } + quote

private fun replaceFxRate(rates: List<FxRate>, rate: FxRate): List<FxRate> =
    rates.filterNot { it.currency == rate.currency } + rate

/** 可编排返回值的自定义行情客户端：记录调用参数，并用闩锁暴露 syncingMarket 的进行中状态。 */
private class FakeMarketDataClient : MarketDataClient {
    @Volatile var lookupCalls: List<String> = emptyList()
    @Volatile var quoteCalls: List<Triple<String, String?, String?>> = emptyList()
    @Volatile var fxCalls: List<String> = emptyList()
    @Volatile var syncCalls: Int = 0
    @Volatile var syncAssets: Map<String, Asset> = emptyMap()
    @Volatile var syncHoldings: List<Holding> = emptyList()
    @Volatile var syncCurrencies: Set<String> = emptySet()
    @Volatile var syncThreadName: String? = null
    @Volatile var lookupResult: AssetLookupResult? = null
    @Volatile var quoteToReturn: Pair<Quote, String?>? = null
    @Volatile var fxToReturn: FxRate? = null
    @Volatile var syncResult: MarketSyncResult = MarketSyncResult(emptyList(), emptyList(), emptyMap(), emptyList(), emptyList())
    @Volatile var syncFailure: Throwable? = null
    @Volatile var enteredSync: CountDownLatch? = null
    @Volatile var releaseSync: CountDownLatch? = null

    override fun lookupAsset(rawCode: String): AssetLookupResult {
        lookupCalls = lookupCalls + rawCode
        return lookupResult ?: error("未配置 lookupResult")
    }

    override fun fetchQuote(assetKey: String, ticker: String?, fallbackCurrency: String?): Pair<Quote, String?> {
        quoteCalls = quoteCalls + Triple(assetKey, ticker, fallbackCurrency)
        return quoteToReturn ?: error("未配置 quoteToReturn")
    }

    override fun fetchFxRate(currency: String): FxRate {
        fxCalls = fxCalls + currency
        return fxToReturn ?: error("未配置 fxToReturn")
    }

    override fun syncAll(assets: Map<String, Asset>, holdings: List<Holding>, currencies: Set<String>): MarketSyncResult {
        syncCalls += 1
        syncAssets = assets
        syncHoldings = holdings
        syncCurrencies = currencies
        syncThreadName = Thread.currentThread().name
        enteredSync?.countDown()
        releaseSync?.await(3, TimeUnit.SECONDS)
        syncFailure?.let { throw it }
        return syncResult
    }
}
