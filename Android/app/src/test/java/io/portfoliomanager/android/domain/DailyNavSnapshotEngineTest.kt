package io.portfoliomanager.android.domain

import android.database.sqlite.SQLiteDatabase
import io.portfoliomanager.android.data.LedgerDatabaseHelper
import io.portfoliomanager.android.data.LedgerRepository
import io.portfoliomanager.android.data.PortfolioBackupBundle
import io.portfoliomanager.android.data.PortfolioBackupCodec
import io.portfoliomanager.android.data.SimpleJson
import io.portfoliomanager.android.data.arr
import io.portfoliomanager.android.data.dbl
import io.portfoliomanager.android.data.lng
import io.portfoliomanager.android.data.obj
import io.portfoliomanager.android.data.str
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** 每日净值快照（ADR 0016）：纯引擎口径、Schema v12 备份与 LAN 同步合并回归。全部为虚构 fixture。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DailyNavSnapshotEngineTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun cleanBefore() = clearStorage()

    @After
    fun cleanAfter() = clearStorage()

    private fun clearStorage() {
        context.deleteDatabase(LedgerDatabaseHelper.DB_NAME)
        File(context.filesDir, "auto_backups").deleteRecursively()
    }

    private fun newRepository(): LedgerRepository = LedgerRepository(LedgerDatabaseHelper(context))

    private fun assets() = listOf(
        Asset(
            key = "DEMO-A", name = "虚构美股 A", ticker = "DEMOA", market = AssetMarket.US,
            assetClass = "equity", pool = Pool.OVERSEAS, currency = "USD", strategyGroupId = "growth",
        ),
        Asset(
            key = "DEMO-B", name = "虚构境内 B", ticker = "DEMOB", market = AssetMarket.CN,
            assetClass = "fund", pool = Pool.DOMESTIC, currency = "CNY", strategyGroupId = "default",
        ),
    )

    private fun groups() = listOf(
        StrategyGroup.defaultGroup(),
        StrategyGroup(id = "growth", name = "成长策略", icon = "chart", sortOrder = 1.0),
    )

    private fun holdingsA(quantity: Double = 10.0, costBasis: Double = 50.0) = Holding(
        assetKey = "DEMO-A", quantity = quantity, costBasis = costBasis,
        currency = "USD", asOfDate = "2026-12-31",
    )

    private fun holdingsB(quantity: Double = 5.0, costBasis: Double = 20.0) = Holding(
        assetKey = "DEMO-B", quantity = quantity, costBasis = costBasis,
        currency = "CNY", asOfDate = "2026-12-31",
    )

    private fun ledgerAccounts(
        cash: Double = 1000.0,
        creditDebt: Double = 200.0,
        receivable: Double = 300.0,
        payable: Double = 100.0,
    ) = listOf(
        Account(id = 1, uuid = "u-cash", name = "虚构现金", type = AccountType.CASH, currency = "CNY", initialBalance = cash),
        Account(id = 2, uuid = "u-credit", name = "虚构信用卡", type = AccountType.CREDIT, currency = "CNY", initialBalance = -creditDebt, creditLimit = 5000.0),
        Account(id = 3, uuid = "u-rec", name = "虚构应收", type = AccountType.RECEIVABLE, currency = "CNY", initialBalance = receivable),
        Account(id = 4, uuid = "u-pay", name = "虚构应付", type = AccountType.PAYABLE, currency = "CNY", initialBalance = -payable),
    )

    private fun baseInput(
        quotes: List<Quote> = listOf(
            Quote("DEMO-A", 12.0, "USD", "2026-12-31", "fixture"),
            Quote("DEMO-B", 9.0, "CNY", "2026-12-31", "fixture"),
        ),
        holdings: List<Holding> = listOf(holdingsA(), holdingsB()),
        accounts: List<Account> = ledgerAccounts(),
        fxRates: List<FxRate> = listOf(FxRate("USD", 7.0, "2026-12-31", "fixture")),
        prices: Map<String, List<PricePoint>> = emptyMap(),
        existing: List<DailyNavSnapshot> = emptyList(),
    ) = DailyNavSnapshotEngine.Input(
        accounts = accounts,
        transactions = emptyList(),
        assets = assets(),
        holdings = holdings,
        fxRates = fxRates,
        quotes = quotes,
        strategyGroups = groups(),
        prices = prices,
        existingSnapshots = existing,
    )

    private fun assertSnapshotTotals(
        snapshot: DailyNavSnapshot,
        market: Double,
        cost: Double,
        domestic: Double,
        overseas: Double,
        cash: Double = 1000.0,
        credit: Double = 200.0,
        receivable: Double = 300.0,
        payable: Double = 100.0,
    ) {
        assertEquals(market, snapshot.investMarketValue, 1e-9)
        assertEquals(cost, snapshot.investCost, 1e-9)
        assertEquals(market - cost, snapshot.investUnrealizedGain, 1e-9)
        assertEquals(domestic, snapshot.domesticValue, 1e-9)
        assertEquals(overseas, snapshot.overseasValue, 1e-9)
        val totalAssets = market + cash + receivable
        val totalLiabilities = credit + payable
        assertEquals(cash, snapshot.cashValue!!, 1e-9)
        assertEquals(credit, snapshot.creditDebt!!, 1e-9)
        assertEquals(receivable, snapshot.receivableValue!!, 1e-9)
        assertEquals(payable, snapshot.payableDebt!!, 1e-9)
        assertEquals(totalAssets, snapshot.totalAssets!!, 1e-9)
        assertEquals(totalLiabilities, snapshot.totalLiabilities!!, 1e-9)
        assertEquals(totalAssets - totalLiabilities, snapshot.netWorth!!, 1e-9)
    }

    @Test
    fun before20270101WritesNothingAndReturnsExisting() {
        val existing = DailyNavSnapshot(
            date = "2026-06-01", investMarketValue = 1.0, investCost = 1.0,
            investUnrealizedGain = 0.0, domesticValue = 0.0, overseasValue = 1.0,
            strategies = emptyList(), holdingsBaseline = emptyList(),
        )
        val outcome = DailyNavSnapshotEngine.recordAndBackfill(
            baseInput(existing = listOf(existing)), "2026-12-31",
        )
        assertEquals(listOf(existing), outcome.snapshots)
        assertTrue(outcome.snapshotsToWrite.isEmpty())
    }

    @Test
    fun firstSnapshotOn20270101ContainsAllThreeLayers() {
        val outcome = DailyNavSnapshotEngine.recordAndBackfill(baseInput(), "2027-01-01")
        assertEquals(listOf("2027-01-01"), outcome.snapshotsToWrite.map { it.date })
        val snapshot = outcome.snapshots.single()
        assertSnapshotTotals(snapshot, market = 885.0, cost = 370.0, domestic = 45.0, overseas = 840.0)
        assertEquals(
            listOf(
                DailyStrategySnapshot("default", "默认分组", 45.0, 20.0),
                DailyStrategySnapshot("growth", "成长策略", 840.0, 350.0),
            ),
            snapshot.strategies,
        )
        assertEquals(
            listOf(
                DailyHoldingBaseline("DEMO-A", 10.0, 50.0, "USD", "overseas", "growth", "成长策略"),
                DailyHoldingBaseline("DEMO-B", 5.0, 20.0, "CNY", "domestic", "default", "默认分组"),
            ),
            snapshot.holdingsBaseline,
        )
    }

    @Test
    fun repeatedRecordOnSameDayOverwritesTodaySnapshot() {
        val first = DailyNavSnapshotEngine.recordAndBackfill(baseInput(), "2027-01-01")
        val updatedQuotes = listOf(
            Quote("DEMO-A", 14.0, "USD", "2027-01-01", "fixture"),
            Quote("DEMO-B", 9.0, "CNY", "2027-01-01", "fixture"),
        )
        val second = DailyNavSnapshotEngine.recordAndBackfill(
            baseInput(quotes = updatedQuotes, existing = first.snapshots), "2027-01-01",
        )
        assertEquals(1, second.snapshots.size)
        assertEquals(1, second.snapshotsToWrite.size)
        assertEquals("2027-01-01", second.snapshotsToWrite.single().date)
        assertEquals(second.snapshots.single(), second.snapshotsToWrite.single())
        assertSnapshotTotals(second.snapshots.single(), market = 1025.0, cost = 370.0, domestic = 45.0, overseas = 980.0)
    }

    @Test
    fun backfillsMissingDaysIncludingWeekendUsingOldBaselineHistoricalPricesAndCurrentFx() {
        val prices = mapOf(
            "DEMO-A" to listOf(
                PricePoint("DEMO-A", "2027-01-01", 99.0, 11.0, "USD"),
                PricePoint("DEMO-A", "2027-01-04", 15.0, null, "USD"),
                PricePoint("DEMO-A", "2027-01-05", 16.0, 12.0, "USD"),
            ),
            "DEMO-B" to listOf(
                PricePoint("DEMO-B", "2027-01-01", 8.0, null, "CNY"),
                PricePoint("DEMO-B", "2027-01-04", 99.0, 9.5, "CNY"),
                PricePoint("DEMO-B", "2027-01-05", 10.0, null, "CNY"),
            ),
        )
        val day1 = DailyNavSnapshotEngine.recordAndBackfill(baseInput(prices = prices), "2027-01-01")
        assertEquals("2027-01-01", day1.snapshots.single().date)

        // 之后发生交易且行情、汇率、账本余额变化：漏记日仍沿用 01-01 基线、当前汇率与旧账本余额。
        val newHoldings = listOf(holdingsA(quantity = 20.0, costBasis = 100.0), holdingsB(quantity = 10.0, costBasis = 30.0))
        val newQuotes = listOf(
            Quote("DEMO-A", 20.0, "USD", "2027-01-05", "fixture"),
            Quote("DEMO-B", 12.0, "CNY", "2027-01-05", "fixture"),
        )
        val newAccounts = ledgerAccounts(cash = 2000.0, creditDebt = 250.0, receivable = 300.0, payable = 100.0)
        val result = DailyNavSnapshotEngine.recordAndBackfill(
            baseInput(
                quotes = newQuotes,
                holdings = newHoldings,
                accounts = newAccounts,
                fxRates = listOf(FxRate("USD", 8.0, "2027-01-05", "fixture")),
                prices = prices,
                existing = day1.snapshots,
            ),
            "2027-01-05",
        )
        assertEquals(
            listOf("2027-01-01", "2027-01-02", "2027-01-03", "2027-01-04", "2027-01-05"),
            result.snapshots.map { it.date },
        )
        // 已有 01-01 快照保持不变（旧汇率、旧估值、旧账本）。
        assertSnapshotTotals(result.snapshots[0], market = 885.0, cost = 370.0, domestic = 45.0, overseas = 840.0)
        val oldBaseline = result.snapshots[0].holdingsBaseline
        // 01-02（周六）、01-03（周日）前向填充 01-01 价格：DEMO-A rawClose 11、DEMO-B close 8。
        for (index in 1..2) {
            val snap = result.snapshots[index]
            assertSnapshotTotals(snap, market = 920.0, cost = 420.0, domestic = 40.0, overseas = 880.0)
            assertEquals(oldBaseline, snap.holdingsBaseline)
            assertEquals(
                listOf(
                    DailyStrategySnapshot("default", "默认分组", 40.0, 20.0),
                    DailyStrategySnapshot("growth", "成长策略", 880.0, 400.0),
                ),
                snap.strategies,
            )
        }
        // 01-04：DEMO-A rawClose 缺失回退 close 15；DEMO-B 优先 rawClose 9.5。
        assertSnapshotTotals(result.snapshots[3], market = 1247.5, cost = 420.0, domestic = 47.5, overseas = 1200.0)
        assertEquals(oldBaseline, result.snapshots[3].holdingsBaseline)
        assertEquals(
            listOf(
                DailyStrategySnapshot("default", "默认分组", 47.5, 20.0),
                DailyStrategySnapshot("growth", "成长策略", 1200.0, 400.0),
            ),
            result.snapshots[3].strategies,
        )
        // 今日使用实时持仓、实时行情、实时汇率与实时账本余额。
        val today = result.snapshots[4]
        assertSnapshotTotals(
            today, market = 3320.0, cost = 830.0, domestic = 120.0, overseas = 3200.0,
            cash = 2000.0, credit = 250.0, receivable = 300.0, payable = 100.0,
        )
        assertEquals(listOf(20.0, 10.0), today.holdingsBaseline.map { it.quantity })
    }

    @Test
    fun marketSyncPersistsLatestPriceAndHistoryPricesForBackfill() {
        val helper = LedgerDatabaseHelper(context)
        val repo = LedgerRepository(helper)
        try {
            repo.saveStrategyGroup(StrategyGroup(id = "growth", name = "成长策略", sortOrder = 1.0))
            repo.upsertFxRate(FxRate("USD", 7.0, "2026-12-31", "fixture"))
            repo.upsertSecurityHolding(
                assets()[0],
                holdingsA(),
                Quote("DEMO-A", 12.0, "USD", "2027-01-01", "fixture"),
            )
            repo.upsertSecurityHolding(
                assets()[1],
                holdingsB(),
                Quote("DEMO-B", 9.0, "CNY", "2027-01-01", "fixture"),
            )
            // applyMarketSync 至少把最新价对应日期写入 prices。
            repo.applyMarketSync(
                quotes = listOf(Quote("DEMO-B", 9.5, "CNY", "2027-01-02", "fixture")),
                fxRates = emptyList(),
                assetNames = emptyMap(),
            )
            // 带历史日线的行情刷新一并写入多日 prices。
            repo.applyMarketSyncWithPrices(
                quotes = listOf(Quote("DEMO-A", 12.0, "USD", "2027-01-04", "fixture")),
                fxRates = emptyList(),
                assetNames = emptyMap(),
                prices = listOf(
                    PricePoint("DEMO-A", "2027-01-01", 99.0, 11.0, "USD"),
                    PricePoint("DEMO-A", "2027-01-04", 15.0, null, "USD"),
                ),
            )
            val prices = ArrayList<String>()
            helper.readableDatabase.rawQuery(
                "SELECT asset_key, date, close, raw_close, currency FROM prices ORDER BY asset_key ASC, date ASC",
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val raw = if (cursor.isNull(3)) "null" else cursor.getDouble(3).toString()
                    prices += "${cursor.getString(0)}|${cursor.getString(1)}|${cursor.getDouble(2)}|$raw|${cursor.getString(4)}"
                }
            }
            assertEquals(
                listOf(
                    "DEMO-A|2027-01-01|99.0|11.0|USD",
                    "DEMO-A|2027-01-04|15.0|null|USD",
                    "DEMO-B|2027-01-02|9.5|9.5|CNY",
                ),
                prices,
            )
            // 01-03 缺失：用 01-01 基线 × 历史价 × 当前汇率反算。
            val snapshots = repo.recordAndBackfillDailyNav("2027-01-04")
            assertEquals(
                listOf("2027-01-01", "2027-01-02", "2027-01-03", "2027-01-04"),
                snapshots.map { it.date },
            )
            val backfilled = snapshots.first { it.date == "2027-01-03" }
            // DEMO-A 10*11*7=770，DEMO-B 5*8=40（DEMO-B 01-02 价格 9.5 在 01-03 前可用 → 5*9.5=47.5）。
            assertEquals(770.0 + 47.5, backfilled.investMarketValue, 1e-9)
        } finally {
            repo.close()
        }
    }

    private fun seedRepositoryForSync(repo: LedgerRepository) {
        repo.saveStrategyGroup(StrategyGroup(id = "growth", name = "成长策略", icon = "chart", sortOrder = 1.0))
        repo.upsertFxRate(FxRate("USD", 7.0, "2026-12-31", "fixture"))
        repo.upsertAccount(Account(id = 0, uuid = "u-cash", name = "虚构现金", type = AccountType.CASH, currency = "CNY", initialBalance = 1000.0, updatedAt = 1L))
        repo.upsertAccount(Account(id = 0, uuid = "u-credit", name = "虚构信用卡", type = AccountType.CREDIT, currency = "CNY", initialBalance = -200.0, creditLimit = 5000.0, updatedAt = 1L))
        repo.upsertAccount(Account(id = 0, uuid = "u-rec", name = "虚构应收", type = AccountType.RECEIVABLE, currency = "CNY", initialBalance = 300.0, updatedAt = 1L))
        repo.upsertAccount(Account(id = 0, uuid = "u-pay", name = "虚构应付", type = AccountType.PAYABLE, currency = "CNY", initialBalance = -100.0, updatedAt = 1L))
        repo.upsertSecurityHolding(
            assets()[0],
            holdingsA(),
            Quote("DEMO-A", 12.0, "USD", "2026-12-31", "fixture"),
        )
        repo.upsertSecurityHolding(
            assets()[1],
            holdingsB(),
            Quote("DEMO-B", 9.0, "CNY", "2026-12-31", "fixture"),
        )
    }

    @Test
    fun jsonBackupRoundTripsDailyNavSnapshotsWithAndroidLedgerLayerAndAcceptsLegacyV11() {
        val repo = newRepository()
        val original = try {
            seedRepositoryForSync(repo)
            val snapshots = repo.recordAndBackfillDailyNav("2027-01-01")
            assertEquals(1, snapshots.size)
            assertSnapshotTotals(snapshots.single(), market = 885.0, cost = 370.0, domestic = 45.0, overseas = 840.0)
            val json = repo.exportBackupJson()
            val root = SimpleJson.parse(json).obj()!!
            assertEquals(12L, root.lng("schema_version"))
            val row = root.arr("daily_nav_snapshots")!!.items.single().obj()!!
            assertEquals(
                setOf(
                    "date", "invest_market_value", "invest_cost", "invest_unrealized_gain",
                    "domestic_value", "overseas_value", "strategy_breakdown_json", "holdings_baseline_json",
                    "net_worth", "total_assets", "total_liabilities", "cash_value",
                    "credit_debt", "receivable_value", "payable_debt",
                ),
                row.entries.keys,
            )
            assertEquals(885.0, row.dbl("invest_market_value")!!, 1e-9)
            val strategiesJson = row.str("strategy_breakdown_json")!!
            val strategies = SimpleJson.parse(strategiesJson).arr()!!.items
            assertTrue(strategies.first().obj()!!.entries.keys.containsAll(setOf("groupId", "groupName", "marketValue", "cost")))
            val baselineJson = row.str("holdings_baseline_json")!!
            val baseline = SimpleJson.parse(baselineJson).arr()!!.items.first().obj()!!
            assertTrue(baseline.entries.keys.containsAll(setOf("assetKey", "quantity", "costBasis", "currency", "pool", "strategyGroupId", "strategyGroupName")))
            json to snapshots
        } finally {
            repo.close()
        }

        context.deleteDatabase(LedgerDatabaseHelper.DB_NAME)
        val restoredRepo = newRepository()
        try {
            val (json, snapshots) = original
            restoredRepo.importBackupJson(json, clearPortfolio = true, clearLedger = true)
            assertEquals(snapshots, restoredRepo.loadSnapshot().dailyNavSnapshots)
        } finally {
            restoredRepo.close()
        }

        // 旧版 v11 备份（无 daily_nav_snapshots 字段）仍可导入。
        context.deleteDatabase(LedgerDatabaseHelper.DB_NAME)
        val legacyRepo = newRepository()
        try {
            legacyRepo.importBackupJson(
                "{\"schema_version\":11,\"assets\":[],\"holdings\":[]}",
                clearPortfolio = false, clearLedger = false,
            )
            assertTrue(legacyRepo.loadSnapshot().dailyNavSnapshots.isEmpty())
        } finally {
            legacyRepo.close()
        }
    }

    @Test
    fun lanSyncFromMacOverwritesInvestmentAndStrategiesButPreservesAndroidLedgerColumns() {
        val repo = newRepository()
        try {
            seedRepositoryForSync(repo)
            val local = repo.recordAndBackfillDailyNav("2027-01-01").single()
            assertEquals(1000.0, local.cashValue!!, 1e-9)

            // Android 导出的资产专用 JSON 与 macOS AssetOnlyJSONCodec 字段口径一致：只含共有 8 列。
            val exported = repo.exportAssetOnlyJson()
            val exportedRoot = SimpleJson.parse(String(exported, Charsets.UTF_8)).obj()!!
            assertEquals(12L, exportedRoot.lng("schema_version"))
            val exportedRow = exportedRoot.arr("daily_nav_snapshots")!!.items.single().obj()!!
            assertEquals(
                setOf(
                    "date", "invest_market_value", "invest_cost", "invest_unrealized_gain",
                    "domestic_value", "overseas_value", "strategy_breakdown_json", "holdings_baseline_json",
                ),
                exportedRow.entries.keys,
            )
            val macReadable = PortfolioBackupCodec.decodeAssetOnlyJson(exported)
            assertEquals(1, macReadable.dailyNavSnapshots.size)
            assertEquals(local.investMarketValue, macReadable.dailyNavSnapshots.single().investMarketValue, 1e-9)
            assertEquals(local.strategies, macReadable.dailyNavSnapshots.single().strategies)
            assertEquals(local.holdingsBaseline, macReadable.dailyNavSnapshots.single().holdingsBaseline)
            assertNull(macReadable.dailyNavSnapshots.single().cashValue)

            // Mac 端推来的同日期快照只有投资/策略/基线字段，没有 Android 账本列。
            val macSnapshot = DailyNavSnapshot(
                date = "2027-01-01",
                investMarketValue = 2000.0,
                investCost = 500.0,
                investUnrealizedGain = 1500.0,
                domesticValue = 100.0,
                overseasValue = 1900.0,
                strategies = listOf(DailyStrategySnapshot("growth", "成长策略", 1900.0, 500.0)),
                holdingsBaseline = listOf(
                    DailyHoldingBaseline("DEMO-A", 20.0, 50.0, "USD", "overseas", "growth", "成长策略"),
                ),
            )
            val macPayload = PortfolioBackupCodec.encodeAssetOnlyJson(
                PortfolioBackupBundle(dailyNavSnapshots = listOf(macSnapshot)),
                deviceName = "虚构 Mac",
                exportedAt = "2027-01-05T00:00:00Z",
            ).toByteArray(Charsets.UTF_8)
            repo.overwriteAssetsFromSyncJson(macPayload, createAutoBackup = false)

            val merged = repo.loadSnapshot().dailyNavSnapshots.single { it.date == "2027-01-01" }
            // 投资/策略/基线采用 Mac 端数据。
            assertEquals(2000.0, merged.investMarketValue, 1e-9)
            assertEquals(500.0, merged.investCost, 1e-9)
            assertEquals(1500.0, merged.investUnrealizedGain, 1e-9)
            assertEquals(100.0, merged.domesticValue, 1e-9)
            assertEquals(1900.0, merged.overseasValue, 1e-9)
            assertEquals(macSnapshot.strategies, merged.strategies)
            assertEquals(macSnapshot.holdingsBaseline, merged.holdingsBaseline)
            // Android 账本列保留，并基于新的投资市值重算整体资产层。
            assertEquals(1000.0, merged.cashValue!!, 1e-9)
            assertEquals(200.0, merged.creditDebt!!, 1e-9)
            assertEquals(300.0, merged.receivableValue!!, 1e-9)
            assertEquals(100.0, merged.payableDebt!!, 1e-9)
            assertEquals(2000.0 + 1000.0 + 300.0, merged.totalAssets!!, 1e-9)
            assertEquals(200.0 + 100.0, merged.totalLiabilities!!, 1e-9)
            assertEquals(3000.0, merged.netWorth!!, 1e-9)
        } finally {
            repo.close()
        }
    }

    @Test
    fun frontendPriceLookupFallsBackToLiveQuoteWhenNoHistoryExists() {
        val outcome = DailyNavSnapshotEngine.recordAndBackfill(
            baseInput(quotes = listOf(Quote("DEMO-A", 30.0, "USD", "2027-01-04", "fixture"))),
            "2027-01-04",
        )
        // 01-01..01-03 无历史价：DEMO-A 用当前 quote 30，DEMO-B 无报价按 0。
        val first = outcome.snapshots.first { it.date == "2027-01-01" }
        assertEquals(10.0 * 30.0 * 7.0, first.investMarketValue, 1e-9)
        assertEquals(370.0, first.investCost, 1e-9)
        assertEquals(0.0, first.domesticValue, 1e-9)
    }
}
