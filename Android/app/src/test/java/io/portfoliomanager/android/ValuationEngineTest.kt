package io.portfoliomanager.android

import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.AssetMarket
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.HomePeriod
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.Pool
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.domain.ValuationEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValuationEngineTest {
    private val fx = mapOf(
        "CNY" to 1.0,
        "USD" to 7.0,
        "HKD" to 0.9,
        "JPY" to 0.05,
        "SGD" to 5.3,
    )

    private fun account(
        id: Long,
        type: AccountType,
        currency: String,
        initial: Double = 0.0,
        creditLimit: Double? = null,
    ): Account = Account(
        id = id,
        uuid = "account-uuid-$id",
        name = "Account $id",
        type = type,
        currency = currency,
        initialBalance = initial,
        creditLimit = creditLimit,
        colorHex = "#607D8B",
        sortOrder = id.toInt(),
        archived = false,
        updatedAt = 1L,
    )

    private fun tx(
        id: Long,
        txType: TxType,
        accountId: Long,
        amount: Double,
        currency: String,
        date: String = "2026-03-01",
        categoryId: Long? = null,
        toAccountId: Long? = null,
        toAmount: Double? = null,
        toCurrency: String? = null,
        deletedAt: Long? = null,
        subcategory: String? = null,
    ): LedgerTransaction = LedgerTransaction(
        id = id,
        uuid = "tx-uuid-$id",
        txType = txType,
        accountId = accountId,
        toAccountId = toAccountId,
        categoryId = categoryId,
        amount = amount,
        currency = currency,
        toAmount = toAmount,
        toCurrency = toCurrency,
        date = date,
        timestampMillis = 1000L + id,
        updatedAt = 2000L + id,
        deletedAt = deletedAt,
        subcategory = subcategory,
    )

    private fun asset(
        key: String,
        name: String,
        ticker: String?,
        market: AssetMarket?,
        pool: Pool,
        currency: String,
    ): Asset = Asset(
        key = key,
        name = name,
        ticker = ticker,
        market = market,
        pool = pool,
        currency = currency,
    )

    private fun holding(assetKey: String, quantity: Double, costBasis: Double, currency: String): Holding =
        Holding(
            assetKey = assetKey,
            quantity = quantity,
            costBasis = costBasis,
            currency = currency,
            asOfDate = "2026-03-31",
        )

    private fun quote(symbol: String, price: Double, currency: String? = null): Quote = Quote(
        symbol = symbol,
        price = price,
        currency = currency,
        date = "2026-03-31",
        source = "test",
    )

    private fun category(id: Long, name: String, txType: TxType): Category = Category(
        id = id,
        uuid = "category-uuid-$id",
        name = name,
        txType = txType,
        iconKey = "test",
        colorHex = "#607D8B",
        sortOrder = id.toInt(),
        isPreset = true,
        updatedAt = 1L,
    )

    private fun ledgerAccounts(): List<Account> = listOf(
        account(1, AccountType.CASH, "CNY", 1000.0),
        account(2, AccountType.DEBIT, "USD", 100.0),
        account(3, AccountType.CREDIT, "CNY", 0.0, creditLimit = 5000.0),
        account(4, AccountType.EWALLET, "HKD", 100.0),
        account(5, AccountType.BROKERAGE, "USD", 50.0),
    )

    private fun ledgerTransactions(): List<LedgerTransaction> = listOf(
        tx(1, TxType.INCOME, 1, 200.0, "CNY", date = "2026-03-01"),
        tx(2, TxType.EXPENSE, 1, 50.0, "CNY", date = "2026-03-02"),
        tx(3, TxType.EXPENSE, 2, 20.0, "USD", date = "2026-03-03"),
        tx(4, TxType.INCOME, 2, 10.0, "USD", date = "2026-03-04"),
        tx(5, TxType.EXPENSE, 3, 300.0, "CNY", date = "2026-03-05"),
        tx(
            6, TxType.TRANSFER, 1, 140.0, "CNY", date = "2026-03-06",
            toAccountId = 2, toAmount = 20.0, toCurrency = "USD",
        ),
        tx(7, TxType.TRANSFER, 1, 100.0, "CNY", date = "2026-03-07", toAccountId = 3),
        tx(8, TxType.EXPENSE, 4, 10.0, "HKD", date = "2026-03-08"),
        tx(9, TxType.EXPENSE, 1, 999.0, "CNY", date = "2026-03-09", deletedAt = 1L),
        tx(10, TxType.EXPENSE, 2, 70.0, "CNY", date = "2026-03-10"),
        tx(11, TxType.INCOME, 1, 10.0, "USD", date = "2026-03-11"),
    )

    private fun securitiesAssets(): List<Asset> = listOf(
        asset("MOCKUS", "Mock US", "MOCKUS", AssetMarket.US, Pool.OVERSEAS, "USD"),
        asset("TESTHK.HK", "Test HK", "TESTHK.HK", AssetMarket.HK, Pool.OVERSEAS, "HKD"),
        asset("999001.CN_FUND", "Test CN Fund", "999001.CN_FUND", AssetMarket.CN, Pool.DOMESTIC, "CNY"),
        asset("TESTJP.T", "Test JP", "TESTJP.T", null, Pool.OVERSEAS, "JPY"),
        asset("TESTSG.SI", "Test SG", "TESTSG.SI", AssetMarket.SG, Pool.OVERSEAS, "SGD"),
    )

    private fun securitiesHoldings(): List<Holding> = listOf(
        holding("MOCKUS", 10.0, 100.0, "USD"),
        holding("TESTHK.HK", 100.0, 800.0, "HKD"),
        holding("999001.CN_FUND", 50.0, 500.0, "CNY"),
        holding("TESTJP.T", 1000.0, 50000.0, "JPY"),
        holding("TESTSG.SI", 10.0, 100.0, "SGD"),
    )

    private fun securitiesQuotes(): Map<String, Quote> = mapOf(
        "MOCKUS" to quote("MOCKUS", 15.0, "USD"),
        "TESTHK.HK" to quote("TESTHK.HK", 10.0, "HKD"),
        "999001.CN_FUND" to quote("999001.CN_FUND", 12.0, "CNY"),
        "TESTJP.T" to quote("TESTJP.T", 80.0, "JPY"),
        "TESTSG.SI" to quote("TESTSG.SI", 12.0, "SGD"),
    )

    @Test
    fun toCnyAndConvertUseRatesAndSignalMissingCurrencies() {
        val toCny = ValuationEngine.toCny(100.0, "USD", fx)
        assertEquals(700.0, toCny.amount, 1e-9)
        assertTrue(toCny.missingFxCurrencies.isEmpty())

        val cny = ValuationEngine.toCny(250.0, "CNY", emptyMap())
        assertEquals(250.0, cny.amount, 1e-9)
        assertTrue(cny.missingFxCurrencies.isEmpty())

        val fallback = ValuationEngine.toCny(80.0, "MOCK", fx)
        assertEquals(80.0, fallback.amount, 1e-9)
        assertEquals(setOf("MOCK"), fallback.missingFxCurrencies)
        assertTrue(fallback.hasMissingFx)

        val converted = ValuationEngine.convert(100.0, "USD", "HKD", fx)
        assertEquals(700.0 / 0.9, converted.amount, 1e-9)
        assertTrue(converted.missingFxCurrencies.isEmpty())

        val same = ValuationEngine.convert(50.0, "MOCK", "mock", fx)
        assertEquals(50.0, same.amount, 1e-9)
        assertTrue(same.missingFxCurrencies.isEmpty())

        val missingTarget = ValuationEngine.convert(100.0, "USD", "MOCK", fx)
        assertEquals(700.0, missingTarget.amount, 1e-9)
        assertEquals(setOf("MOCK"), missingTarget.missingFxCurrencies)

        val lowerCase = ValuationEngine.toCny(10.0, "usd", mapOf("usd" to 7.0))
        assertEquals(70.0, lowerCase.amount, 1e-9)
        assertTrue(lowerCase.missingFxCurrencies.isEmpty())
    }

    @Test
    fun accountBalancesHandleMultipleCurrenciesCrossCurrencyTransferAndCreditDebt() {
        val result = ValuationEngine.accountBalances(ledgerAccounts(), ledgerTransactions(), fx)
        assertTrue(result.missingFxCurrencies.isEmpty())
        assertEquals(5, result.accounts.size)

        val cash = result.byAccountId(1)!!
        assertEquals(980.0, cash.balance, 1e-9)
        assertEquals(980.0, cash.balanceCny, 1e-9)
        assertNull(cash.outstandingDebt)
        assertNull(cash.availableCredit)

        val debit = result.byAccountId(2)!!
        assertEquals(100.0, debit.balance, 1e-9)
        assertEquals(700.0, debit.balanceCny, 1e-9)

        val credit = result.byAccountId(3)!!
        assertEquals(-200.0, credit.balance, 1e-9)
        assertEquals(200.0, credit.outstandingDebt!!, 1e-9)
        assertEquals(200.0, credit.outstandingDebtCny!!, 1e-9)
        assertEquals(4800.0, credit.availableCredit!!, 1e-9)

        val wallet = result.byAccountId(4)!!
        assertEquals(90.0, wallet.balance, 1e-9)
        assertEquals(81.0, wallet.balanceCny, 1e-9)

        val brokerage = result.byAccountId(5)!!
        assertEquals(50.0, brokerage.balance, 1e-9)
        assertEquals(350.0, brokerage.balanceCny, 1e-9)
    }

    @Test
    fun creditCardShowsDebtAvailableCreditAndNoLimitGracefully() {
        val card = account(1, AccountType.CREDIT, "CNY", initial = 0.0, creditLimit = 4000.0)
        val transactions = listOf(
            tx(1, TxType.EXPENSE, 1, 150.0, "CNY"),
            tx(2, TxType.INCOME, 1, 20.0, "CNY"),
        )
        val balance = ValuationEngine.accountBalances(listOf(card), transactions, fx).byAccountId(1)!!
        assertEquals(-130.0, balance.balance, 1e-9)
        assertEquals(130.0, balance.outstandingDebt!!, 1e-9)
        assertEquals(3870.0, balance.availableCredit!!, 1e-9)

        val noLimit = account(2, AccountType.CREDIT, "CNY", creditLimit = null)
        val noLimitBalance = ValuationEngine.accountBalances(
            listOf(noLimit),
            listOf(tx(3, TxType.EXPENSE, 2, 100.0, "CNY")),
            fx,
        ).byAccountId(2)!!
        assertEquals(100.0, noLimitBalance.outstandingDebt!!, 1e-9)
        assertNull(noLimitBalance.availableCredit)

        val overpaid = account(3, AccountType.CREDIT, "CNY", initial = 500.0, creditLimit = 4000.0)
        val overpaidBalance = ValuationEngine.accountBalances(listOf(overpaid), emptyList(), fx).byAccountId(3)!!
        assertEquals(500.0, overpaidBalance.balance, 1e-9)
        assertEquals(0.0, overpaidBalance.outstandingDebt!!, 1e-9)
        assertEquals(4000.0, overpaidBalance.availableCredit!!, 1e-9)
    }

    @Test
    fun accountBalancesSignalMissingFxAndStillFallbackToOne() {
        val wallet = account(1, AccountType.EWALLET, "MOCK", initial = 100.0)
        val result = ValuationEngine.accountBalances(listOf(wallet), emptyList(), emptyMap())
        val balance = result.accounts.single()
        assertEquals(100.0, balance.balance, 1e-9)
        assertEquals(100.0, balance.balanceCny, 1e-9)
        assertEquals(setOf("MOCK"), balance.missingFxCurrencies)
        assertEquals(setOf("MOCK"), result.missingFxCurrencies)
    }

    @Test
    fun securitiesValueAllFiveMarketsAndBothPools() {
        val result = ValuationEngine.valueSecurities(
            securitiesHoldings(), securitiesAssets(), securitiesQuotes(), fx,
        )
        assertTrue(result.missingFxCurrencies.isEmpty())
        assertTrue(result.missingQuoteAssets.isEmpty())
        assertTrue(result.missingAssetKeys.isEmpty())
        assertEquals(5, result.positions.size)

        assertEquals(7186.0, result.totalMarketValueCny, 1e-6)
        assertEquals(4950.0, result.totalCostCny, 1e-6)
        assertEquals(2236.0, result.unrealizedPnlCny, 1e-6)
        assertEquals(
            result.totalMarketValueCny - result.totalCostCny,
            result.unrealizedPnlCny,
            1e-6,
        )

        val us = result.byMarket.getValue(AssetMarket.US)
        assertEquals(1050.0, us.marketValueCny, 1e-6)
        assertEquals(700.0, us.costCny, 1e-6)
        assertEquals(350.0, us.unrealizedPnlCny, 1e-6)
        val hk = result.byMarket.getValue(AssetMarket.HK)
        assertEquals(900.0, hk.marketValueCny, 1e-6)
        assertEquals(720.0, hk.costCny, 1e-6)
        assertEquals(180.0, hk.unrealizedPnlCny, 1e-6)
        val cn = result.byMarket.getValue(AssetMarket.CN)
        assertEquals(600.0, cn.marketValueCny, 1e-6)
        assertEquals(500.0, cn.costCny, 1e-6)
        assertEquals(100.0, cn.unrealizedPnlCny, 1e-6)
        val jp = result.byMarket.getValue(AssetMarket.JP)
        assertEquals(4000.0, jp.marketValueCny, 1e-6)
        assertEquals(2500.0, jp.costCny, 1e-6)
        assertEquals(1500.0, jp.unrealizedPnlCny, 1e-6)
        val sg = result.byMarket.getValue(AssetMarket.SG)
        assertEquals(636.0, sg.marketValueCny, 1e-6)
        assertEquals(530.0, sg.costCny, 1e-6)
        assertEquals(106.0, sg.unrealizedPnlCny, 1e-6)
        assertEquals(5, result.byMarket.size)

        val domestic = result.byPool.getValue(Pool.DOMESTIC)
        assertEquals(600.0, domestic.marketValueCny, 1e-6)
        assertEquals(500.0, domestic.costCny, 1e-6)
        assertEquals(100.0, domestic.unrealizedPnlCny, 1e-6)
        val overseas = result.byPool.getValue(Pool.OVERSEAS)
        assertEquals(6586.0, overseas.marketValueCny, 1e-6)
        assertEquals(4450.0, overseas.costCny, 1e-6)
        assertEquals(2136.0, overseas.unrealizedPnlCny, 1e-6)
        assertEquals(2, result.byPool.size)

        val jpPosition = result.positions.first { it.assetKey == "TESTJP.T" }
        assertEquals(AssetMarket.JP, jpPosition.market)
        assertEquals(Pool.OVERSEAS, jpPosition.pool)
        assertEquals(80000.0, jpPosition.marketValueLocal, 1e-6)
        assertEquals(4000.0, jpPosition.marketValueCny, 1e-6)
        assertEquals(1500.0, jpPosition.unrealizedPnlCny, 1e-6)
    }

    @Test
    fun securitiesMarkMissingQuoteAsZeroAndMissingAssetFallsBackToTicker() {
        val assetUs = asset("MOCKUS", "Mock US", "MOCKUS", AssetMarket.US, Pool.OVERSEAS, "USD")
        val noQuote = ValuationEngine.valueSecurities(
            listOf(holding("MOCKUS", 2.0, 50.0, "USD")),
            listOf(assetUs),
            emptyMap(),
            fx,
        )
        assertEquals(0.0, noQuote.totalMarketValueCny, 1e-9)
        assertEquals(350.0, noQuote.totalCostCny, 1e-9)
        assertEquals(-350.0, noQuote.unrealizedPnlCny, 1e-9)
        assertEquals(setOf("MOCKUS"), noQuote.missingQuoteAssets)
        assertNull(noQuote.positions.single().quotePrice)

        val orphan = ValuationEngine.valueSecurities(
            listOf(holding("TESTJP.T", 10.0, 1000.0, "JPY")),
            emptyList(),
            mapOf("TESTJP.T" to quote("TESTJP.T", 200.0, "JPY")),
            fx,
        )
        assertEquals(setOf("TESTJP.T"), orphan.missingAssetKeys)
        val position = orphan.positions.single()
        assertEquals(AssetMarket.JP, position.market)
        assertEquals(Pool.OVERSEAS, position.pool)
        assertEquals(100.0, position.marketValueCny, 1e-9)
        assertEquals(50.0, position.costCny, 1e-9)
        assertEquals(100.0, orphan.byMarket.getValue(AssetMarket.JP).marketValueCny, 1e-9)
    }

    @Test
    fun securitiesMissingFxFallsBackToOneAndReportsCurrency() {
        val assetMock = asset("MOCKUS", "Mock US", "MOCKUS", AssetMarket.US, Pool.OVERSEAS, "MOCK")
        val result = ValuationEngine.valueSecurities(
            listOf(holding("MOCKUS", 2.0, 50.0, "MOCK")),
            listOf(assetMock),
            mapOf("MOCKUS" to quote("MOCKUS", 30.0, "MOCK")),
            emptyMap(),
        )
        assertEquals(60.0, result.totalMarketValueCny, 1e-9)
        assertEquals(50.0, result.totalCostCny, 1e-9)
        assertEquals(10.0, result.unrealizedPnlCny, 1e-9)
        assertEquals(setOf("MOCK"), result.missingFxCurrencies)
    }

    @Test
    fun netWorthSumsCashBucketsSecuritiesMinusCreditDebtAndConvertsDisplay() {
        val result = ValuationEngine.netWorth(
            accounts = ledgerAccounts(),
            transactions = ledgerTransactions(),
            holdings = securitiesHoldings(),
            assets = securitiesAssets(),
            quotes = securitiesQuotes(),
            fxRates = fx,
            displayCurrency = "USD",
        )
        assertEquals("USD", result.displayCurrency)
        assertEquals(980.0, result.cashCny, 1e-6)
        assertEquals(700.0, result.savingsCny, 1e-6)
        assertEquals(81.0, result.eWalletCny, 1e-6)
        assertEquals(350.0, result.brokerageCashCny, 1e-6)
        assertEquals(7186.0, result.securitiesCny, 1e-6)
        assertEquals(200.0, result.creditCardDebtCny, 1e-6)
        assertEquals(9297.0, result.totalAssetsCny, 1e-6)
        assertEquals(9097.0, result.netWorthCny, 1e-6)
        assertEquals(9097.0 / 7.0, result.netWorthDisplay, 1e-6)
        assertTrue(result.missingFxCurrencies.isEmpty())
        assertEquals(5, result.accountBalances.accounts.size)
        assertEquals(5, result.securities.positions.size)

        val missingDisplay = ValuationEngine.netWorth(
            accounts = ledgerAccounts(),
            transactions = ledgerTransactions(),
            holdings = securitiesHoldings(),
            assets = securitiesAssets(),
            quotes = securitiesQuotes(),
            fxRates = fx,
            displayCurrency = "MOCK",
        )
        assertEquals("MOCK", missingDisplay.displayCurrency)
        assertEquals(9097.0, missingDisplay.netWorthDisplay, 1e-6)
        assertEquals(setOf("MOCK"), missingDisplay.missingFxCurrencies)
    }

    @Test
    fun netWorthExcludesAccountsMarkedNotIncludedInAssetsButStillComputesTheirBalances() {
        val accounts = listOf(
            account(1, AccountType.CASH, "CNY", 1000.0),
            account(2, AccountType.CASH, "CNY", 500.0).copy(includeInAssets = false),
            account(3, AccountType.DEBIT, "CNY", 200.0).copy(includeInAssets = false),
            account(4, AccountType.EWALLET, "CNY", 80.0).copy(includeInAssets = false),
            account(5, AccountType.BROKERAGE, "CNY", 70.0).copy(includeInAssets = false),
            account(6, AccountType.CREDIT, "CNY", -300.0, creditLimit = 1000.0).copy(includeInAssets = false),
            account(7, AccountType.CREDIT, "CNY", -40.0, creditLimit = 2000.0),
        )
        val transactions = listOf(
            tx(1, TxType.INCOME, 1, 100.0, "CNY"),
            tx(2, TxType.INCOME, 2, 1000.0, "CNY"),
            tx(3, TxType.EXPENSE, 3, 25.0, "CNY"),
        )
        val result = ValuationEngine.netWorth(
            accounts = accounts,
            transactions = transactions,
            holdings = emptyList(),
            assets = emptyList(),
            quotes = emptyMap(),
            fxRates = fx,
        )
        // Only account 1 (cash) and account 7 (credit) participate in net worth buckets.
        assertEquals(1100.0, result.cashCny, 1e-9)
        assertEquals(0.0, result.savingsCny, 1e-9)
        assertEquals(0.0, result.eWalletCny, 1e-9)
        assertEquals(0.0, result.brokerageCashCny, 1e-9)
        assertEquals(40.0, result.creditCardDebtCny, 1e-9)
        assertEquals(1100.0, result.totalAssetsCny, 1e-9)
        assertEquals(1060.0, result.netWorthCny, 1e-9)
        // Excluded accounts still appear in accountBalances with their individual balances.
        assertEquals(7, result.accountBalances.accounts.size)
        assertEquals(1100.0, result.accountBalances.byAccountId(1)!!.balance, 1e-9)
        assertEquals(1500.0, result.accountBalances.byAccountId(2)!!.balance, 1e-9)
        assertEquals(175.0, result.accountBalances.byAccountId(3)!!.balance, 1e-9)
        assertEquals(80.0, result.accountBalances.byAccountId(4)!!.balance, 1e-9)
        assertEquals(70.0, result.accountBalances.byAccountId(5)!!.balance, 1e-9)
        assertEquals(-300.0, result.accountBalances.byAccountId(6)!!.balance, 1e-9)
        assertEquals(300.0, result.accountBalances.byAccountId(6)!!.outstandingDebt!!, 1e-9)
    }

    @Test
    fun accountIncludeInAssetsDefaultsToTrueAndStillCountsInNetWorth() {
        val account = account(1, AccountType.CASH, "CNY", 250.0)
        assertTrue(account.includeInAssets)
        val result = ValuationEngine.netWorth(
            accounts = listOf(account),
            transactions = emptyList(),
            holdings = emptyList(),
            assets = emptyList(),
            quotes = emptyMap(),
            fxRates = fx,
        )
        assertEquals(250.0, result.cashCny, 1e-9)
        assertEquals(250.0, result.netWorthCny, 1e-9)
    }

    @Test
    fun monthlySummaryAggregatesCurrencyCategoriesAndEveryCalendarDay() {
        val categories = listOf(
            category(1, "餐饮", TxType.EXPENSE),
            category(2, "交通", TxType.EXPENSE),
            category(3, "工资", TxType.INCOME),
            category(4, "奖金", TxType.INCOME),
        )
        val transactions = listOf(
            tx(1, TxType.INCOME, 1, 5000.0, "CNY", date = "2026-03-01", categoryId = 3),
            tx(2, TxType.EXPENSE, 1, 120.0, "CNY", date = "2026-03-02", categoryId = 1),
            tx(3, TxType.EXPENSE, 1, 30.0, "CNY", date = "2026-03-02", categoryId = 1),
            tx(4, TxType.INCOME, 1, 100.0, "USD", date = "2026-03-05", categoryId = 4),
            tx(5, TxType.EXPENSE, 1, 100.0, "HKD", date = "2026-03-10", categoryId = 2),
            tx(6, TxType.EXPENSE, 1, 60.0, "CNY", date = "2026-03-15", categoryId = null),
            tx(7, TxType.EXPENSE, 1, 50.0, "CNY", date = "2026-03-31", categoryId = 1),
            tx(8, TxType.TRANSFER, 1, 1000.0, "CNY", date = "2026-03-02", toAccountId = 2),
            tx(9, TxType.EXPENSE, 1, 999.0, "CNY", date = "2026-03-03", categoryId = 1, deletedAt = 1L),
            tx(10, TxType.EXPENSE, 1, 100.0, "CNY", date = "2026-04-01", categoryId = 1),
            tx(11, TxType.EXPENSE, 1, 77.0, "CNY", date = "2026-02-28", categoryId = 1),
        )
        val summary = ValuationEngine.monthlySummary(transactions, categories, 2026, 3, fx)
        assertEquals(2026, summary.year)
        assertEquals(3, summary.month)
        assertEquals("2026-03", summary.monthKey)
        assertEquals(5700.0, summary.incomeCny, 1e-6)
        assertEquals(350.0, summary.expenseCny, 1e-6)
        assertEquals(5350.0, summary.balanceCny, 1e-6)
        assertEquals(2, summary.incomeCount)
        assertEquals(5, summary.expenseCount)
        assertTrue(summary.missingFxCurrencies.isEmpty())

        assertEquals(listOf("餐饮", "交通", "未分类"), summary.expenseByCategory.map { it.name })
        assertEquals(200.0, summary.expenseByCategory[0].amountCny, 1e-9)
        assertEquals(90.0, summary.expenseByCategory[1].amountCny, 1e-9)
        assertEquals(60.0, summary.expenseByCategory[2].amountCny, 1e-9)
        assertEquals(listOf(3, 1, 1), summary.expenseByCategory.map { it.transactionCount })
        assertEquals(200.0 / 350.0, summary.expenseByCategory[0].share, 1e-9)
        assertEquals(90.0 / 350.0, summary.expenseByCategory[1].share, 1e-9)
        assertEquals(60.0 / 350.0, summary.expenseByCategory[2].share, 1e-9)
        assertNull(summary.expenseByCategory[2].categoryId)
        assertEquals(TxType.EXPENSE, summary.expenseByCategory[0].txType)
        assertEquals(1.0, summary.expenseByCategory.sumOf { it.share }, 1e-9)

        assertEquals(listOf("工资", "奖金"), summary.incomeByCategory.map { it.name })
        assertEquals(5000.0, summary.incomeByCategory[0].amountCny, 1e-9)
        assertEquals(700.0, summary.incomeByCategory[1].amountCny, 1e-9)
        assertEquals(5000.0 / 5700.0, summary.incomeByCategory[0].share, 1e-9)
        assertEquals(700.0 / 5700.0, summary.incomeByCategory[1].share, 1e-9)
        assertEquals(1.0, summary.incomeByCategory.sumOf { it.share }, 1e-9)

        assertEquals(31, summary.daily.size)
        assertEquals("2026-03-01", summary.daily.keys.first())
        assertEquals("2026-03-31", summary.daily.keys.last())
        val firstDay = summary.daily.getValue("2026-03-01")
        assertEquals(5000.0, firstDay.incomeCny, 1e-9)
        assertEquals(0.0, firstDay.expenseCny, 1e-9)
        assertEquals(5000.0, firstDay.netCny, 1e-9)
        assertEquals(1, firstDay.transactionCount)

        val secondDay = summary.daily.getValue("2026-03-02")
        assertEquals(0.0, secondDay.incomeCny, 1e-9)
        assertEquals(150.0, secondDay.expenseCny, 1e-9)
        assertEquals(-150.0, secondDay.netCny, 1e-9)
        assertEquals(2, secondDay.transactionCount)

        val deletedOnlyDay = summary.daily.getValue("2026-03-03")
        assertEquals(0.0, deletedOnlyDay.expenseCny, 1e-9)
        assertEquals(0, deletedOnlyDay.transactionCount)

        val bonusDay = summary.daily.getValue("2026-03-05")
        assertEquals(700.0, bonusDay.incomeCny, 1e-9)
        assertEquals(1, bonusDay.transactionCount)
        assertEquals(90.0, summary.daily.getValue("2026-03-10").expenseCny, 1e-9)
        assertEquals(60.0, summary.daily.getValue("2026-03-15").expenseCny, 1e-9)
        assertEquals(50.0, summary.daily.getValue("2026-03-31").expenseCny, 1e-9)
        assertEquals(25, summary.daily.values.count { it.transactionCount == 0 })
        assertEquals(5700.0, summary.daily.values.sumOf { it.incomeCny }, 1e-6)
        assertEquals(350.0, summary.daily.values.sumOf { it.expenseCny }, 1e-6)
        assertEquals(
            summary.daily.values.sumOf { it.netCny },
            summary.balanceCny,
            1e-6,
        )
    }

    @Test
    fun monthlySummaryMarksMissingFxAndKeepsUncategorizedGroup() {
        val transactions = listOf(
            tx(1, TxType.EXPENSE, 1, 40.0, "MOCK", date = "2026-03-08"),
        )
        val summary = ValuationEngine.monthlySummary(transactions, emptyList(), 2026, 3, emptyMap())
        assertEquals(40.0, summary.expenseCny, 1e-9)
        assertEquals(-40.0, summary.balanceCny, 1e-9)
        assertEquals(0.0, summary.incomeCny, 1e-9)
        assertEquals(setOf("MOCK"), summary.missingFxCurrencies)
        val breakdown = summary.expenseByCategory.single()
        assertNull(breakdown.categoryId)
        assertEquals("未分类", breakdown.name)
        assertEquals(40.0, breakdown.amountCny, 1e-9)
        assertEquals(1.0, breakdown.share, 1e-9)
        assertEquals(1, breakdown.transactionCount)
        val day = summary.daily.getValue("2026-03-08")
        assertEquals(40.0, day.expenseCny, 1e-9)
        assertEquals(-40.0, day.netCny, 1e-9)
        assertEquals(1, day.transactionCount)
    }

    @Test
    fun computeCategoryTotalsForPeriodReturnsDayMonthYear() {
        val categories = listOf(
            category(1, "虚构餐饮", TxType.EXPENSE),
            category(2, "虚构工资", TxType.INCOME),
            category(3, "虚构日用", TxType.EXPENSE),
            category(4, "虚构已删", TxType.EXPENSE).copy(deletedAt = 9L),
        )
        val transactions = listOf(
            tx(1, TxType.EXPENSE, 1, 120.0, "CNY", date = "2026-03-10", categoryId = 1),
            tx(2, TxType.EXPENSE, 1, 80.0, "CNY", date = "2026-03-15", categoryId = 1),
            tx(3, TxType.EXPENSE, 1, 100.0, "HKD", date = "2026-03-10", categoryId = 1),
            tx(4, TxType.EXPENSE, 1, 50.0, "CNY", date = "2026-02-20", categoryId = 1),
            tx(5, TxType.EXPENSE, 1, 30.0, "CNY", date = "2026-03-10", categoryId = 1),
            tx(6, TxType.INCOME, 1, 5000.0, "CNY", date = "2026-03-10", categoryId = 2),
            tx(7, TxType.INCOME, 1, 1000.0, "CNY", date = "2025-12-31", categoryId = 2),
            tx(8, TxType.EXPENSE, 1, 20.0, "USD", date = "2026-03-11", categoryId = 3),
            tx(9, TxType.EXPENSE, 1, 999.0, "CNY", date = "2026-03-10", categoryId = 1, deletedAt = 3L),
            tx(10, TxType.EXPENSE, 1, 40.0, "CNY", date = "2026-01-05", categoryId = 1),
        )

        val day = ValuationEngine.computeCategoryTotalsForPeriod(
            HomePeriod.DAY, "2026-03-10", categories, transactions, fx,
        )
        assertEquals(listOf(1L, 2L, 3L), day.map { it.category.id })
        assertEquals(240.0, day[0].amountCny, 1e-9)
        assertEquals(5000.0, day[1].amountCny, 1e-9)
        assertEquals(0.0, day[2].amountCny, 1e-9)

        val month = ValuationEngine.computeCategoryTotalsForPeriod(
            HomePeriod.MONTH, "2026-03-10", categories, transactions, fx,
        )
        assertEquals(320.0, month[0].amountCny, 1e-9)
        assertEquals(5000.0, month[1].amountCny, 1e-9)
        assertEquals(140.0, month[2].amountCny, 1e-9)

        val year = ValuationEngine.computeCategoryTotalsForPeriod(
            HomePeriod.YEAR, "2026-03-10", categories, transactions, fx,
        )
        assertEquals(410.0, year[0].amountCny, 1e-9)
        assertEquals(5000.0, year[1].amountCny, 1e-9)
        assertEquals(140.0, year[2].amountCny, 1e-9)
    }

    @Test
    fun accountAmountOverridesFxConversionForExpenseAndIncomeOnly() {
        val usdAccount = account(1, AccountType.DEBIT, "USD", 100.0)
        val transactions = listOf(
            tx(1, TxType.EXPENSE, 1, 720.0, "CNY", date = "2026-03-01").copy(accountAmount = 90.0),
            tx(2, TxType.INCOME, 1, 72.0, "CNY", date = "2026-03-02").copy(accountAmount = 5.0),
            tx(3, TxType.EXPENSE, 1, 720.0, "CNY", date = "2026-03-03"),
            // Non-positive accountAmount falls back to FX conversion.
            tx(4, TxType.EXPENSE, 1, 72.0, "CNY", date = "2026-03-04").copy(accountAmount = 0.0),
        )
        val result = ValuationEngine.accountBalances(listOf(usdAccount), transactions, fx)
        val balance = result.byAccountId(1)!!
        // 100 - 90 + 5 - (720/7=102.857...) - (72/7=10.285...)
        assertEquals(100.0 - 90.0 + 5.0 - 720.0 / 7.0 - 72.0 / 7.0, balance.balance, 1e-9)
        assertTrue(result.missingFxCurrencies.isEmpty())

        // Explicit accountAmount avoids missing-FX warnings for foreign currency edges.
        val missing = ValuationEngine.accountBalances(
            listOf(usdAccount),
            listOf(tx(5, TxType.EXPENSE, 1, 100.0, "MOCK").copy(accountAmount = 25.0)),
            mapOf("USD" to 7.0),
        )
        assertEquals(75.0, missing.byAccountId(1)!!.balance, 1e-9)
        assertTrue(missing.missingFxCurrencies.isEmpty())
    }

    @Test
    fun monthlyAndCategoryTotalsFilterByBookIdWhileTransfersStayExcluded() {
        val categories = listOf(
            category(1, "虚构餐饮", TxType.EXPENSE).copy(bookId = 1L),
            category(2, "虚构餐饮二", TxType.EXPENSE).copy(bookId = 2L),
        )
        val transactions = listOf(
            tx(1, TxType.EXPENSE, 1, 100.0, "CNY", date = "2026-03-01", categoryId = 1).copy(bookId = 1L),
            tx(2, TxType.EXPENSE, 1, 200.0, "CNY", date = "2026-03-02", categoryId = 2).copy(bookId = 2L),
            tx(3, TxType.TRANSFER, 1, 900.0, "CNY", date = "2026-03-03", toAccountId = 2).copy(bookId = null),
            tx(4, TxType.EXPENSE, 1, 50.0, "CNY", date = "2026-03-04", categoryId = 1).copy(bookId = 1L, deletedAt = 1L),
        )
        val book1 = ValuationEngine.monthlySummary(transactions, categories, 2026, 3, fx, bookId = 1L)
        assertEquals(100.0, book1.expenseCny, 1e-9)
        assertEquals(0.0, book1.incomeCny, 1e-9)
        val book2 = ValuationEngine.monthlySummaryNormalized(
            transactions, categories, 2026, 3, ValuationEngine.normalizeFxRates(fx), bookId = 2L,
        )
        assertEquals(200.0, book2.expenseCny, 1e-9)
        val allBooks = ValuationEngine.monthlySummary(transactions, categories, 2026, 3, fx)
        assertEquals(300.0, allBooks.expenseCny, 1e-9)

        val totalsBook2 = ValuationEngine.computeCategoryTotalsForPeriod(
            HomePeriod.MONTH, "2026-03-10", categories, transactions, fx, bookId = 2L,
        )
        assertEquals(0.0, totalsBook2.first { it.category.id == 1L }.amountCny, 1e-9)
        assertEquals(200.0, totalsBook2.first { it.category.id == 2L }.amountCny, 1e-9)
    }
}
