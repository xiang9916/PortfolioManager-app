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
import io.portfoliomanager.android.domain.LedgerBook
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.Pool
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.domain.StrategyGroup
import io.portfoliomanager.android.domain.Subcategory
import io.portfoliomanager.android.domain.SyncMeta
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.domain.UiDensity
import io.portfoliomanager.android.domain.ValuationEngine
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
                bookId = 1L,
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
                bookId = 1L,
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
            syncMeta = SyncMeta(deviceId = "fixture-device", themeId = "classic_yellow", activeBookId = 1L),
            books = listOf(
                LedgerBook(
                    id = 1L,
                    uuid = LedgerBook.DEFAULT_UUID,
                    name = LedgerBook.DEFAULT_NAME,
                    currency = LedgerBook.DEFAULT_CURRENCY,
                    sortOrder = 0,
                ),
            ),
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

    private fun booksSnapshot(): AppSnapshot {
        val base = sampleSnapshot()
        val acc2 = Account(
            id = 2L,
            uuid = "fixture-account-usd",
            name = "虚构美元现金",
            type = AccountType.CASH,
            currency = "USD",
            initialBalance = 10.0,
            sortOrder = 1,
        )
        val book2 = LedgerBook(
            id = 2L,
            uuid = "fixture-book-usd",
            name = "虚构美元账本",
            currency = "USD",
            sortOrder = 1,
        )
        val cat3 = Category(
            id = 3L,
            uuid = "fixture-cat-book2-expense",
            name = "虚构境外餐饮",
            txType = TxType.EXPENSE,
            iconKey = "restaurant",
            colorHex = "#FECC5A",
            sortOrder = 0,
            isPreset = true,
            updatedAt = 1L,
            cardBgHex = "#FFF6E0",
            bookId = 2L,
        )
        val cat4 = Category(
            id = 4L,
            uuid = "fixture-cat-book2-income",
            name = "虚构境外收入",
            txType = TxType.INCOME,
            iconKey = "payments",
            colorHex = "#5BDAA4",
            sortOrder = 0,
            isPreset = true,
            updatedAt = 1L,
            cardBgHex = "#E8FAF2",
            bookId = 2L,
        )
        val tx3 = LedgerTransaction(
            id = 3L,
            uuid = "fixture-tx-book2-expense",
            txType = TxType.EXPENSE,
            accountId = 2L,
            categoryId = 3L,
            amount = 5.0,
            currency = "USD",
            date = "2031-02-11",
            timestampMillis = 30L,
            bookId = 2L,
        )
        val tx4 = LedgerTransaction(
            id = 4L,
            uuid = "fixture-tx-book2-income",
            txType = TxType.INCOME,
            accountId = 2L,
            categoryId = 4L,
            amount = 20.0,
            currency = "USD",
            date = "2031-02-12",
            timestampMillis = 40L,
            bookId = 2L,
        )
        val transfer1 = LedgerTransaction(
            id = 5L,
            uuid = "fixture-transfer-old",
            txType = TxType.TRANSFER,
            accountId = 1L,
            toAccountId = 2L,
            amount = 60.0,
            currency = "CNY",
            toAmount = 8.5,
            toCurrency = "USD",
            date = "2031-02-13",
            timestampMillis = 50L,
            bookId = null,
        )
        val transfer2 = LedgerTransaction(
            id = 6L,
            uuid = "fixture-transfer-new",
            txType = TxType.TRANSFER,
            accountId = 1L,
            toAccountId = 2L,
            amount = 30.0,
            currency = "CNY",
            toAmount = 4.5,
            toCurrency = "USD",
            date = "2031-02-14",
            timestampMillis = 60L,
            bookId = null,
        )
        return base.copy(
            accounts = base.accounts + acc2,
            books = listOf(
                LedgerBook(
                    id = 1L,
                    uuid = LedgerBook.DEFAULT_UUID,
                    name = LedgerBook.DEFAULT_NAME,
                    currency = "CNY",
                    sortOrder = 0,
                ),
                book2,
            ),
            categories = base.categories + cat3 + cat4,
            transactions = base.transactions + tx3 + tx4 + transfer1 + transfer2,
            syncMeta = base.syncMeta.copy(activeBookId = 1L),
        )
    }

    @Test
    fun booksDeriveActiveScopedTransactionsCategoryAggregatesAndGlobalTransfers() {
        val state = MainUiState(
            snapshot = booksSnapshot(),
            displayCurrency = "CNY",
            selectedYearMonth = "2031-02",
            selectedCalendarDate = "2031-02-12",
            homePeriod = HomePeriod.MONTH,
            homeAnchorDate = "2031-02-12",
            todayDate = "2031-02-12",
        )
        assertEquals(listOf(1L, 2L), state.books.map { it.id })
        assertEquals(1L, state.activeBook.id)
        assertEquals(listOf(1L, 2L), state.activeBookTransactions.map { it.id })
        assertEquals(listOf(6L, 5L), state.globalTransfers.map { it.id })
        assertEquals(listOf(1L, 2L), state.activeBookCategories.map { it.id })
        assertEquals(80.0, state.monthlyStats.expenseCny, 0.0001)
        assertEquals(300.0, state.monthlyStats.incomeCny, 0.0001)
        assertEquals(80.0, state.homeExpenseTotalCny, 0.0001)
        assertEquals(300.0, state.homeIncomeTotalCny, 0.0001)
        assertEquals("¥80", state.bookMoney(state.homeExpenseTotalCny))
        assertEquals(4, state.allCategoriesById.size)
        // 账户页全局净资产独立于记账账本
        val beforeNetWorth = state.netWorthSummary.netWorthCny
        val switched = state.copy(
            snapshot = state.snapshot.copy(syncMeta = state.snapshot.syncMeta.copy(activeBookId = 2L)),
        )
        assertEquals(2L, switched.activeBook.id)
        assertEquals("USD", switched.activeBook.currency)
        assertEquals(listOf(3L, 4L), switched.activeBookTransactions.map { it.id })
        assertEquals(30.0, switched.monthlyStats.expenseCny, 0.0001)
        assertEquals(120.0, switched.monthlyStats.incomeCny, 0.0001)
        assertEquals("$5", switched.bookMoney(switched.homeExpenseTotalCny))
        assertEquals(beforeNetWorth, switched.netWorthSummary.netWorthCny, 0.0001)
    }

    @Test
    fun viewModelBookActionsSelectCreateRenameReorderAndDeleteWithGuards() {
        val store = FakeLedgerStore(booksSnapshot())
        val viewModel = MainViewModel(store, now = { 42L }, today = { "2031-02-12" })
        try {
            awaitUntil { viewModel.state.value.books.size == 2 && !viewModel.state.value.loading }
            viewModel.setDisplayCurrency("EUR")
            viewModel.selectBook(2L)
            awaitUntil { viewModel.state.value.activeBook.id == 2L && !viewModel.state.value.loading }
            assertEquals("EUR", viewModel.state.value.displayCurrency)
            assertEquals(listOf(3L, 4L), viewModel.state.value.activeBookTransactions.map { it.id })

            viewModel.renameBook(2L, "虚构改名账本")
            awaitUntil { viewModel.state.value.activeBook.name == "虚构改名账本" && !viewModel.state.value.loading }

            viewModel.reorderBooks(listOf(2L, 1L))
            awaitUntil { viewModel.state.value.books.first().id == 2L && !viewModel.state.value.loading }
            assertEquals(listOf(2L, 1L), viewModel.state.value.books.map { it.id })

            // 新建默认分类账本并自动切换
            viewModel.createBook("虚构日元账本", "JPY", null)
            awaitUntil {
                viewModel.state.value.books.size == 3 &&
                    viewModel.state.value.activeBook.currency == "JPY" &&
                    !viewModel.state.value.loading
            }
            val jpyBook = viewModel.state.value.activeBook
            assertEquals("虚构日元账本", jpyBook.name)
            assertTrue(viewModel.state.value.activeBookCategories.isNotEmpty())
            assertTrue(viewModel.state.value.activeBookCategories.all { it.bookId == jpyBook.id })

            // 复制指定账本分类
            viewModel.createBook("虚构复制账本", "HKD", 1L)
            awaitUntil {
                viewModel.state.value.books.size == 4 &&
                    viewModel.state.value.activeBook.name == "虚构复制账本" &&
                    !viewModel.state.value.loading
            }
            assertEquals(
                listOf("虚构餐饮", "虚构收入"),
                viewModel.state.value.activeBookCategories.map { it.name },
            )

            // 删除非最后账本：收支/分类软删、账户与全局转账保留且余额重算
            val beforeAcc2 = viewModel.state.value.accountBalances.balanceOf(2L) ?: 0.0
            viewModel.deleteBook(2L)
            awaitUntil {
                viewModel.state.value.books.none { it.id == 2L } &&
                    viewModel.state.value.globalTransfers.size == 2 &&
                    !viewModel.state.value.loading
            }
            assertEquals(3, viewModel.state.value.books.size)
            assertEquals(2, viewModel.state.value.globalTransfers.size)
            assertEquals(2, viewModel.state.value.activeAccounts.size)
            val afterAcc2 = viewModel.state.value.accountBalances.balanceOf(2L) ?: 0.0
            assertEquals(beforeAcc2 + 5.0 - 20.0, afterAcc2, 0.0001)
            assertNotNull(viewModel.state.value.allCategoriesById[3L]?.deletedAt)

            // 最后 1 本保护
            val single = sampleSnapshot()
            val singleStore = FakeLedgerStore(single)
            val singleVm = MainViewModel(singleStore, now = { 42L }, today = { "2031-02-12" })
            try {
                awaitUntil { singleVm.state.value.books.size == 1 && !singleVm.state.value.loading }
                singleVm.deleteBook(1L)
                awaitUntil { singleVm.state.value.errorMessage != null }
                assertTrue(singleVm.state.value.errorMessage.orEmpty().contains("至少保留一个账本"))
                assertEquals(1, singleVm.state.value.books.size)
            } finally {
                singleVm.close()
            }
        } finally {
            viewModel.close()
        }
    }

    @Test
    fun categoryAndSubcategoryManagementPreservesHistoryAndProtectsLastCategory() {
        val store = FakeLedgerStore(sampleSnapshot())
        val viewModel = MainViewModel(store, now = { 42L }, today = { "2031-02-12" })
        try {
            awaitUntil { viewModel.state.value.activeBookCategories.size == 2 && !viewModel.state.value.loading }

            // 最后 1 个支出分类保护
            viewModel.deleteCategory(1L)
            awaitUntil { viewModel.state.value.errorMessage != null }
            assertTrue(viewModel.state.value.errorMessage.orEmpty().contains("至少保留一个分类"))
            assertTrue(viewModel.state.value.activeBookCategories.any { it.id == 1L })
            viewModel.clearError()

            // 新建分类 + 待创建二级分类
            viewModel.saveCategory(
                Category(
                    id = 0L,
                    uuid = "",
                    name = "虚构宠物",
                    txType = TxType.EXPENSE,
                    iconKey = "favorite",
                    colorHex = "#FE81AB",
                    sortOrder = 9,
                    isPreset = false,
                    updatedAt = 0L,
                    cardBgHex = "#FFEDF3",
                    bookId = 1L,
                ),
                listOf(
                    Subcategory(0L, "", 0L, "狗粮", 0, 0L),
                    Subcategory(0L, "", 0L, "猫粮", 1, 0L),
                ),
            )
            awaitUntil {
                viewModel.state.value.activeBookCategories.any { it.name == "虚构宠物" } &&
                    !viewModel.state.value.loading
            }
            val petId = viewModel.state.value.activeBookCategories.first { it.name == "虚构宠物" }.id
            val petSubs = viewModel.state.value.subcategoriesByCategoryId[petId].orEmpty()
            assertEquals(listOf("狗粮", "猫粮"), petSubs.map { it.name })

            // 二级分类新增 / 改名 / 排序 / 软删除
            viewModel.saveSubcategory(petId, "洗澡", null)
            awaitUntil { (viewModel.state.value.subcategoriesByCategoryId[petId]?.size ?: 0) == 3 }
            val bath = viewModel.state.value.subcategoriesByCategoryId.getValue(petId).first { it.name == "洗澡" }
            viewModel.saveSubcategory(petId, "洗护", bath.id)
            awaitUntil {
                viewModel.state.value.subcategoriesByCategoryId[petId].orEmpty().any { it.id == bath.id && it.name == "洗护" }
            }
            val reorderedSubIds = viewModel.state.value.subcategoriesByCategoryId.getValue(petId).map { it.id }.reversed()
            viewModel.reorderSubcategories(petId, reorderedSubIds)
            awaitUntil {
                viewModel.state.value.subcategoriesByCategoryId.getValue(petId).map { it.id } == reorderedSubIds
            }
            viewModel.deleteSubcategory(bath.id)
            awaitUntil {
                viewModel.state.value.subcategoriesByCategoryId[petId].orEmpty().none { it.id == bath.id }
            }
            assertTrue(viewModel.state.value.snapshot.subcategories.any { it.id == bath.id && it.deletedAt != null })

            // 分类排序
            val expenseIds = viewModel.state.value.activeBookCategories
                .filter { it.txType == TxType.EXPENSE }
                .map { it.id }
                .reversed()
            viewModel.reorderCategories(TxType.EXPENSE, expenseIds)
            awaitUntil {
                viewModel.state.value.activeBookCategories
                    .filter { it.txType == TxType.EXPENSE }
                    .map { it.id } == expenseIds
            }

            // 软删除分类：历史流水仍完整显示原分类名，allCategoriesById 保留
            viewModel.deleteCategory(1L)
            awaitUntil {
                viewModel.state.value.activeBookCategories.none { it.id == 1L } && !viewModel.state.value.loading
            }
            assertEquals("虚构餐饮", viewModel.state.value.allCategoriesById[1L]?.name)
            assertEquals("虚构餐饮", viewModel.state.value.monthlyStats.expenseByCategory.first().name)

            // 恢复默认分类：补全预设且不删自定义项
            viewModel.restoreDefaultCategories(TxType.EXPENSE)
            awaitUntil {
                viewModel.state.value.activeBookCategories.any { it.isPreset && it.name == "餐饮" } &&
                    viewModel.state.value.activeBookCategories.any { it.name == "虚构宠物" } &&
                    !viewModel.state.value.loading
            }
            assertTrue(viewModel.state.value.activeBookCategories.any { it.name == "虚构宠物" })
        } finally {
            viewModel.close()
        }
    }

    @Test
    fun crossCurrencyTransactionLocksBookCurrencyAndSupportsManualAndEditedAccountSettlement() {
        val base = booksSnapshot()
        val store = FakeLedgerStore(base)
        val viewModel = MainViewModel(store, now = { 42L }, today = { "2031-02-12" })
        try {
            awaitUntil { viewModel.state.value.activeBook.id == 1L && !viewModel.state.value.loading }
            val acc2Before = viewModel.state.value.accountBalances.balanceOf(2L) ?: 0.0

            // 传入错误的 bookId/currency 也必须锁定当前账本与账本币种
            viewModel.saveTransaction(
                LedgerTransaction(
                    id = 0L,
                    uuid = "fixture-new-cross",
                    txType = TxType.EXPENSE,
                    accountId = 2L,
                    categoryId = 1L,
                    amount = 60.0,
                    currency = "USD",
                    date = "2031-02-15",
                    timestampMillis = 70L,
                    bookId = 999L,
                    accountAmount = null,
                ),
            )
            awaitUntil {
                viewModel.state.value.activeBookTransactions.any { it.uuid == "fixture-new-cross" } &&
                    !viewModel.state.value.loading
            }
            val autoTx = viewModel.state.value.activeBookTransactions.first { it.uuid == "fixture-new-cross" }
            assertEquals(1L, autoTx.bookId)
            assertEquals("CNY", autoTx.currency)
            assertEquals(null, autoTx.accountAmount)
            val acc2AfterAuto = viewModel.state.value.accountBalances.balanceOf(2L) ?: 0.0
            assertEquals(acc2Before - 60.0 / 6.0, acc2AfterAuto, 0.0001)

            // 事后手动设置实扣金额
            viewModel.saveTransaction(autoTx.copy(accountAmount = 12.5))
            awaitUntil {
                viewModel.state.value.activeBookTransactions
                    .firstOrNull { it.id == autoTx.id }?.accountAmount == 12.5
            }
            val acc2AfterManual = viewModel.state.value.accountBalances.balanceOf(2L) ?: 0.0
            assertEquals(acc2Before - 12.5, acc2AfterManual, 0.0001)

            // 非法实扣金额拒绝
            viewModel.clearError()
            viewModel.saveTransaction(autoTx.copy(accountAmount = 0.0))
            awaitUntil { viewModel.state.value.errorMessage != null }
            assertTrue(viewModel.state.value.errorMessage.orEmpty().contains("实扣/实入"))
            viewModel.clearError()

            // 转账强制 bookId=null / accountAmount=null，进入全局转账
            viewModel.saveTransaction(
                LedgerTransaction(
                    id = 0L,
                    uuid = "fixture-new-transfer",
                    txType = TxType.TRANSFER,
                    accountId = 1L,
                    toAccountId = 2L,
                    amount = 30.0,
                    currency = "CNY",
                    toAmount = 5.0,
                    toCurrency = "USD",
                    date = "2031-02-16",
                    timestampMillis = 80L,
                    bookId = 1L,
                    accountAmount = 88.0,
                ),
            )
            awaitUntil {
                viewModel.state.value.globalTransfers.any { it.uuid == "fixture-new-transfer" } &&
                    !viewModel.state.value.loading
            }
            val transfer = viewModel.state.value.globalTransfers.first { it.uuid == "fixture-new-transfer" }
            assertEquals(null, transfer.bookId)
            assertEquals(null, transfer.accountAmount)
            assertFalse(viewModel.state.value.activeBookTransactions.any { it.uuid == "fixture-new-transfer" })
        } finally {
            viewModel.close()
        }
    }

    @Test
    fun moveAssetToStrategyGroupUpdatesStrategyAndGlobalOrderAtomically() {
        val base = sampleSnapshot()
        val secondAsset = Asset(
            key = "SAMPLEHK",
            name = "虚构港股示例",
            ticker = "SAMPLEHK",
            market = AssetMarket.HK,
            pool = Pool.OVERSEAS,
            currency = "HKD",
        )
        val secondHolding = Holding(
            assetKey = "SAMPLEHK",
            quantity = 2.0,
            costBasis = 50.0,
            currency = "HKD",
            asOfDate = "2031-02-12",
        )
        val secondQuote = Quote(
            symbol = "SAMPLEHK",
            price = 40.0,
            currency = "HKD",
            date = "2031-02-12",
            source = "fixture",
        )
        val customGroup = StrategyGroup(id = "g-fixture", name = "虚构策略", icon = "folder", sortOrder = 1.0)
        val snapshot = base.copy(
            assets = base.assets + secondAsset,
            holdings = base.holdings + secondHolding,
            quotes = base.quotes + secondQuote,
            strategyGroups = listOf(StrategyGroup.defaultGroup(), customGroup),
        )
        val store = FakeLedgerStore(snapshot)
        val viewModel = MainViewModel(store, now = { 42L }, today = { "2031-02-12" })
        try {
            awaitUntil { viewModel.state.value.portfolioValuation.positions.size == 2 && !viewModel.state.value.loading }
            viewModel.moveAssetToStrategyGroup("SAMPLEUS", "g-fixture", listOf("SAMPLEHK", "SAMPLEUS"))
            awaitUntil {
                viewModel.state.value.portfolioValuation.positions
                    .firstOrNull { it.assetKey == "SAMPLEUS" }?.strategyGroupId == "g-fixture" &&
                    !viewModel.state.value.loading
            }
            val positions = viewModel.state.value.portfolioValuation.positions
                .sortedBy { it.sortOrder }
                .map { it.assetKey }
            assertEquals(listOf("SAMPLEHK", "SAMPLEUS"), positions)
            val moved = viewModel.state.value.assetsByKey.getValue("SAMPLEUS")
            assertEquals("g-fixture", moved.strategyGroupId)
            assertEquals(1.0, moved.sortOrder ?: -1.0, 0.0)
            assertEquals(0.0, viewModel.state.value.assetsByKey.getValue("SAMPLEHK").sortOrder ?: -1.0, 0.0)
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
    override fun setActiveBookId(bookId: Long) {
        require(snapshot.books.any { it.id == bookId && it.deletedAt == null }) { "账本不存在: $bookId" }
        snapshot = snapshot.copy(syncMeta = snapshot.syncMeta.copy(activeBookId = bookId))
    }

    override fun createBook(name: String, currency: String, copyCategoriesFromBookId: Long?): LedgerBook {
        val now = 42L
        val newId = (snapshot.books.maxOfOrNull { it.id } ?: 0L) + 1L
        val sort = (snapshot.books.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val book = LedgerBook(
            id = newId,
            uuid = "fixture-book-$newId",
            name = name.trim(),
            currency = currency.trim().uppercase(),
            sortOrder = sort,
            updatedAt = now,
        )
        var nextCatId = (snapshot.categories.maxOfOrNull { it.id } ?: 0L) + 1L
        var nextSubId = (snapshot.subcategories.maxOfOrNull { it.id } ?: 0L) + 1L
        val newCategories = mutableListOf<Category>()
        val newSubs = mutableListOf<Subcategory>()
        if (copyCategoriesFromBookId != null) {
            val source = snapshot.categories.filter { it.bookId == copyCategoriesFromBookId && it.deletedAt == null }
            val idMap = mutableMapOf<Long, Long>()
            for (cat in source) {
                val copyId = nextCatId++
                idMap[cat.id] = copyId
                newCategories += cat.copy(
                    id = copyId,
                    uuid = "fixture-cat-$copyId",
                    bookId = newId,
                    updatedAt = now,
                )
            }
            snapshot.subcategories.filter { it.deletedAt == null && it.categoryId in idMap }.forEach { sub ->
                val copySubId = nextSubId++
                newSubs += sub.copy(
                    id = copySubId,
                    uuid = "fixture-sub-$copySubId",
                    categoryId = idMap.getValue(sub.categoryId),
                    updatedAt = now,
                )
            }
            Unit
        } else {
            for (preset in DefaultCatalog.categories) {
                val catId = nextCatId++
                newCategories += Category(
                    id = catId,
                    uuid = "fixture-cat-$catId",
                    name = preset.name,
                    txType = preset.txType,
                    iconKey = preset.iconKey,
                    colorHex = preset.colorHex,
                    sortOrder = preset.sortOrder,
                    isPreset = true,
                    updatedAt = now,
                    cardBgHex = preset.cardBgHex,
                    bookId = newId,
                )
                DefaultCatalog.subcategoriesFor(preset.name).forEachIndexed { idx, subName ->
                    val subId = nextSubId++
                    newSubs += Subcategory(
                        id = subId,
                        uuid = "fixture-sub-$subId",
                        categoryId = catId,
                        name = subName,
                        sortOrder = idx,
                        updatedAt = now,
                    )
                }
            }
        }
        snapshot = snapshot.copy(
            books = snapshot.books + book,
            categories = snapshot.categories + newCategories,
            subcategories = snapshot.subcategories + newSubs,
        )
        return book
    }

    override fun renameBook(bookId: Long, newName: String) {
        require(snapshot.books.any { it.id == bookId && it.deletedAt == null }) { "账本不存在: $bookId" }
        snapshot = snapshot.copy(
            books = snapshot.books.map {
                if (it.id == bookId) it.copy(name = newName.trim(), updatedAt = 42L) else it
            },
        )
    }

    override fun reorderBooks(orderedBookIds: List<Long>) {
        val order = orderedBookIds.withIndex().associate { it.value to it.index }
        snapshot = snapshot.copy(
            books = snapshot.books.map { book ->
                order[book.id]?.let { book.copy(sortOrder = it) } ?: book
            },
        )
    }

    override fun deleteBook(bookId: Long) {
        val active = snapshot.books.filter { it.deletedAt == null }
        if (active.size <= 1) throw IllegalStateException("至少保留一个账本")
        require(active.any { it.id == bookId }) { "账本不存在: $bookId" }
        val now = 42L
        val remainingBooks = snapshot.books.map {
            if (it.id == bookId) it.copy(deletedAt = now, updatedAt = now) else it
        }
        val removedCategoryIds = snapshot.categories.filter { it.bookId == bookId }.map { it.id }.toSet()
        val transactions = snapshot.transactions.map { tx ->
            if (tx.bookId == bookId && tx.txType != TxType.TRANSFER) {
                tx.copy(deletedAt = now, updatedAt = now)
            } else {
                tx
            }
        }
        val categories = snapshot.categories.map { cat ->
            if (cat.bookId == bookId) cat.copy(deletedAt = now, updatedAt = now) else cat
        }
        val subcategories = snapshot.subcategories.map { sub ->
            if (sub.categoryId in removedCategoryIds) sub.copy(deletedAt = now, updatedAt = now) else sub
        }
        val currentActive = snapshot.syncMeta.activeBookId
        val nextActive = if (currentActive == bookId) {
            remainingBooks.filter { it.deletedAt == null }.minByOrNull { it.sortOrder }?.id
        } else {
            currentActive
        }
        snapshot = snapshot.copy(
            books = remainingBooks,
            transactions = transactions,
            categories = categories,
            subcategories = subcategories,
            syncMeta = snapshot.syncMeta.copy(activeBookId = nextActive),
        )
    }

    override fun reorderCategories(bookId: Long, txType: TxType, orderedCategoryIds: List<Long>) {
        val order = orderedCategoryIds.withIndex().associate { it.value to it.index }
        snapshot = snapshot.copy(
            categories = snapshot.categories.map { cat ->
                if (cat.bookId == bookId && cat.txType == txType && order.containsKey(cat.id)) {
                    cat.copy(sortOrder = order.getValue(cat.id), updatedAt = 42L)
                } else {
                    cat
                }
            },
        )
    }

    override fun softDeleteCategory(categoryId: Long) {
        val target = snapshot.categories.firstOrNull { it.id == categoryId } ?: error("分类不存在: $categoryId")
        val activeCount = snapshot.categories.count {
            it.bookId == target.bookId && it.txType == target.txType && it.deletedAt == null
        }
        if (activeCount <= 1) throw IllegalStateException("每种类型至少保留一个分类")
        snapshot = snapshot.copy(
            categories = snapshot.categories.map {
                if (it.id == categoryId) it.copy(deletedAt = 42L, updatedAt = 42L) else it
            },
        )
    }

    override fun restoreDefaultCategories(bookId: Long, txType: TxType?) {
        require(snapshot.books.any { it.id == bookId && it.deletedAt == null }) { "账本不存在: $bookId" }
        var nextCatId = (snapshot.categories.maxOfOrNull { it.id } ?: 0L) + 1L
        var nextSubId = (snapshot.subcategories.maxOfOrNull { it.id } ?: 0L) + 1L
        val cats = snapshot.categories.toMutableList()
        val subs = snapshot.subcategories.toMutableList()
        for (preset in DefaultCatalog.categories.filter { txType == null || it.txType == txType }) {
            val idx = cats.indexOfFirst {
                it.bookId == bookId && it.txType == preset.txType && it.name.trim() == preset.name
            }
            val catId: Long
            if (idx < 0) {
                catId = nextCatId++
                cats += Category(
                    id = catId,
                    uuid = "fixture-cat-$catId",
                    name = preset.name,
                    txType = preset.txType,
                    iconKey = preset.iconKey,
                    colorHex = preset.colorHex,
                    sortOrder = preset.sortOrder,
                    isPreset = true,
                    updatedAt = 42L,
                    cardBgHex = preset.cardBgHex,
                    bookId = bookId,
                )
            } else {
                catId = cats[idx].id
                if (cats[idx].deletedAt != null) {
                    cats[idx] = cats[idx].copy(deletedAt = null, updatedAt = 42L)
                }
            }
            for ((subIdx, subName) in DefaultCatalog.subcategoriesFor(preset.name).withIndex()) {
                val existingIdx = subs.indexOfFirst {
                    it.categoryId == catId && it.name.trim() == subName
                }
                if (existingIdx < 0) {
                    val subId = nextSubId++
                    subs += Subcategory(
                        id = subId,
                        uuid = "fixture-sub-$subId",
                        categoryId = catId,
                        name = subName,
                        sortOrder = subIdx,
                        updatedAt = 42L,
                    )
                } else if (subs[existingIdx].deletedAt != null) {
                    subs[existingIdx] = subs[existingIdx].copy(deletedAt = null, updatedAt = 42L)
                }
            }
        }
        snapshot = snapshot.copy(categories = cats, subcategories = subs)
    }

    override fun upsertCategory(category: Category): Long {
        val existing = snapshot.categories.firstOrNull {
            (category.id > 0 && it.id == category.id) ||
                (category.uuid.isNotBlank() && it.uuid == category.uuid)
        }
        val catId = existing?.id ?: ((snapshot.categories.maxOfOrNull { it.id } ?: 0L) + 1L)
        val saved = category.copy(id = catId)
        val categories = if (existing != null) {
            snapshot.categories.map { if (it.id == catId) saved else it }
        } else {
            snapshot.categories + saved
        }
        snapshot = snapshot.copy(categories = categories)
        return catId
    }

    override fun addOrUpdateTransaction(transaction: LedgerTransaction): Long {
        val existing = snapshot.transactions.firstOrNull {
            (transaction.id > 0 && it.id == transaction.id) ||
                (transaction.uuid.isNotBlank() && it.uuid == transaction.uuid)
        }
        val txId = existing?.id ?: ((snapshot.transactions.maxOfOrNull { it.id } ?: 0L) + 1L)
        val saved = transaction.copy(id = txId)
        val transactions = if (existing != null) {
            snapshot.transactions.map { if (it.id == txId) saved else it }
        } else {
            snapshot.transactions + saved
        }
        snapshot = snapshot.copy(transactions = transactions)
        return txId
    }

    override fun softDeleteTransaction(transactionId: Long, deletedAt: Long): Int {
        var changed = 0
        snapshot = snapshot.copy(
            transactions = snapshot.transactions.map { tx ->
                if (tx.id == transactionId && tx.deletedAt == null) {
                    changed += 1
                    tx.copy(deletedAt = deletedAt, updatedAt = deletedAt)
                } else {
                    tx
                }
            },
        )
        return changed
    }

    override fun upsertSubcategory(subcategory: Subcategory): Long {
        val existing = snapshot.subcategories.firstOrNull {
            (subcategory.id > 0 && it.id == subcategory.id) ||
                (subcategory.uuid.isNotBlank() && it.uuid == subcategory.uuid)
        }
        val subId = existing?.id ?: ((snapshot.subcategories.maxOfOrNull { it.id } ?: 0L) + 1L)
        val saved = subcategory.copy(id = subId)
        val subs = if (existing != null) {
            snapshot.subcategories.map { if (it.id == subId) saved else it }
        } else {
            snapshot.subcategories + saved
        }
        snapshot = snapshot.copy(subcategories = subs)
        return subId
    }

    override fun reorderSubcategories(categoryId: Long, orderedSubcategoryIds: List<Long>) {
        val order = orderedSubcategoryIds.withIndex().associate { it.value to it.index }
        snapshot = snapshot.copy(
            subcategories = snapshot.subcategories.map { sub ->
                if (sub.categoryId == categoryId && order.containsKey(sub.id)) {
                    sub.copy(sortOrder = order.getValue(sub.id), updatedAt = 42L)
                } else {
                    sub
                }
            },
        )
    }

    override fun softDeleteSubcategory(subcategoryId: Long) {
        snapshot = snapshot.copy(
            subcategories = snapshot.subcategories.map { sub ->
                if (sub.id == subcategoryId) sub.copy(deletedAt = 42L, updatedAt = 42L) else sub
            },
        )
    }

    override fun moveAssetToStrategyGroup(assetKey: String, targetGroupId: String, orderedAssetKeys: List<String>) {
        val target = targetGroupId.trim()
        require(target == StrategyGroup.DEFAULT_ID || snapshot.strategyGroups.any { it.id == target }) {
            "未知策略分组: $target"
        }
        require(snapshot.assets.any { it.key == assetKey }) { "资产不存在: $assetKey" }
        val order = orderedAssetKeys.withIndex().associate { it.value to it.index.toDouble() }
        snapshot = snapshot.copy(
            assets = snapshot.assets.map { asset ->
                when {
                    asset.key == assetKey -> asset.copy(
                        strategyGroupId = target,
                        sortOrder = order[asset.key] ?: asset.sortOrder,
                    )
                    order.containsKey(asset.key) -> asset.copy(sortOrder = order.getValue(asset.key))
                    else -> asset
                }
            },
        )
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
