package io.portfoliomanager.android.ui

import io.portfoliomanager.android.data.AppSnapshot
import io.portfoliomanager.android.data.CsvImportReport
import io.portfoliomanager.android.data.JsonImportReport
import io.portfoliomanager.android.data.LedgerStore
import io.portfoliomanager.android.data.XlsxImportReport
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.AssetMarket
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.HomePeriod
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.Pool
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.domain.SyncMeta
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.domain.ValuationEngine
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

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
    @Volatile var closed: Boolean = false
    @Volatile var closeThreadName: String? = null

    override fun loadSnapshot(): AppSnapshot {
        loadSnapshotCalls += 1
        return snapshot
    }

    override fun setThemeId(themeId: String) {
        setThemeCalls += 1
        persistedThemeId = themeId
        snapshot = snapshot.copy(syncMeta = snapshot.syncMeta.copy(themeId = themeId))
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
    override fun upsertSecurityHolding(asset: Asset, holding: Holding, quote: Quote?): Long = error("unused")
    override fun deleteSecurityHolding(assetKey: String): Int = error("unused")
    override fun upsertQuote(quote: Quote): Long = error("unused")
    override fun upsertFxRate(rate: FxRate): Long = error("unused")
    override fun exportBackupJson(): String = error("unused")
    override fun importBackupJson(jsonText: String, clearPortfolio: Boolean, clearLedger: Boolean): JsonImportReport = error("unused")
    override fun exportTransactionsCsv(): String = error("unused")
    override fun exportHoldingsCsv(): String = error("unused")
    override fun importCsvBytes(bytes: ByteArray, defaultAccountId: Long): CsvImportReport = error("unused")
    override fun importBudgetXlsxBytes(bytes: ByteArray, clearLedger: Boolean): XlsxImportReport = error("unused")
}