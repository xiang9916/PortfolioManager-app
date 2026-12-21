package io.portfoliomanager.android.domain

import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** 一次折算的结果：金额（目标币种）与缺汇率告警币种集合。 */
data class Conversion(
    val amount: Double,
    val missingFxCurrencies: Set<String> = emptySet(),
) {
    val hasMissingFx: Boolean get() = missingFxCurrencies.isNotEmpty()
}

/** 单个账户的余额结果（原币 + 折人民币）。 */
data class AccountBalance(
    val account: Account,
    val balance: Double,
    val balanceCny: Double,
    val outstandingDebt: Double?,
    val outstandingDebtCny: Double?,
    val availableCredit: Double?,
    val missingFxCurrencies: Set<String>,
)

/** 全部账户的余额结果。 */
data class AccountBalances(
    val accounts: List<AccountBalance>,
    val missingFxCurrencies: Set<String>,
) {
    fun byAccountId(accountId: Long): AccountBalance? = accounts.firstOrNull { it.account.id == accountId }
    fun balanceOf(accountId: Long): Double? = byAccountId(accountId)?.balance
}

/** 单个持仓的估值结果。 */
data class PositionValuation(
    val assetKey: String,
    val name: String,
    val market: AssetMarket?,
    val pool: Pool,
    val currency: String,
    val quantity: Double,
    val costBasis: Double,
    val quotePrice: Double?,
    val quoteDate: String?,
    val marketValueLocal: Double,
    val marketValueCny: Double,
    val costCny: Double,
    val unrealizedPnlCny: Double,
)

/** 按市场聚合的证券市值/成本/未实现资本利得（CNY）。 */
data class MarketAggregate(
    val market: AssetMarket,
    val marketValueCny: Double,
    val costCny: Double,
    val unrealizedPnlCny: Double,
)

/** 按资金池聚合的证券市值/成本/未实现资本利得（CNY）。 */
data class PoolAggregate(
    val pool: Pool,
    val marketValueCny: Double,
    val costCny: Double,
    val unrealizedPnlCny: Double,
)

/** 证券持仓估值汇总；byMarket 始终包含五个市场，byPool 始终包含两个池。 */
data class SecuritiesValuation(
    val positions: List<PositionValuation>,
    val totalMarketValueCny: Double,
    val totalCostCny: Double,
    val unrealizedPnlCny: Double,
    val byMarket: Map<AssetMarket, MarketAggregate>,
    val byPool: Map<Pool, PoolAggregate>,
    val missingQuoteAssets: Set<String>,
    val missingAssetKeys: Set<String>,
    val missingFxCurrencies: Set<String>,
)

/** 总净资产汇总；各资产桶与总资产/净资产均为 CNY，netWorthDisplay 为展示币种。 */
data class NetWorthSummary(
    val displayCurrency: String,
    val cashCny: Double,
    val savingsCny: Double,
    val eWalletCny: Double,
    val brokerageCashCny: Double,
    val securitiesCny: Double,
    val creditCardDebtCny: Double,
    val totalAssetsCny: Double,
    val netWorthCny: Double,
    val netWorthDisplay: Double,
    val missingFxCurrencies: Set<String>,
    val accountBalances: AccountBalances,
    val securities: SecuritiesValuation,
)

/** 单日收支汇总，date 为 YYYY-MM-DD。 */
data class DaySummary(
    val date: String,
    val incomeCny: Double,
    val expenseCny: Double,
    val netCny: Double,
    val transactionCount: Int,
)

/** 分类汇总；share 是该分类在同类（收入或支出）总额中的占比（0..1）。 */
data class CategoryBreakdown(
    val categoryId: Long?,
    val name: String,
    val txType: TxType,
    val amountCny: Double,
    val share: Double,
    val transactionCount: Int,
)

/** 单月收支统计；daily 覆盖当月每一天（含零值日），可直接供日历与图表消费。 */
data class MonthlySummary(
    val year: Int,
    val month: Int,
    val monthKey: String,
    val incomeCny: Double,
    val expenseCny: Double,
    val balanceCny: Double,
    val expenseByCategory: List<CategoryBreakdown>,
    val incomeByCategory: List<CategoryBreakdown>,
    val daily: Map<String, DaySummary>,
    val expenseCount: Int,
    val incomeCount: Int,
    val missingFxCurrencies: Set<String>,
)

/** 主页分类卡片网格中单个分类在选定周期内的汇总。 */
data class CategoryPeriodTotal(
    val category: Category,
    val amountCny: Double,
) {
    val categoryId: Long get() = category.id
    val name: String get() = category.name
}

/** 纯 Kotlin 估值引擎：所有方法不依赖 android.*，可直接 JVM 单测。 */
object ValuationEngine {
    /** 金额折人民币；缺汇率按 1.0 并标记币种。 */
    fun toCny(amount: Double, currency: String, fxRates: Map<String, Double>): Conversion =
        FxResolver(fxRates).toCny(amount, currency)

    /** 任意币种间折算（经 CNY 交叉）；缺少的汇率按 1.0 并标记币种。 */
    fun convert(
        amount: Double,
        fromCurrency: String,
        toCurrency: String,
        fxRates: Map<String, Double>,
    ): Conversion = FxResolver(fxRates).convert(amount, fromCurrency, toCurrency)

    /** 把 FxRate 列表转成规范化后的 currency -> rateToCny 映射。 */
    fun fxRateMap(rates: List<FxRate>): Map<String, Double> =
        rates.associate { normalizeCurrency(it.currency) to it.rateToCny }

    /**
     * 当前余额 = initialBalance + 收入 - 支出 + 转入 - 转出。
     * 已删除账户/交易不参与；归档账户仍参与。信用卡的 balance 为负表示欠款，
     * outstandingDebt 取欠款绝对值，availableCredit = creditLimit - 欠款（不低于 0）。
     */
    fun accountBalances(
        accounts: List<Account>,
        transactions: List<LedgerTransaction>,
        fxRates: Map<String, Double>,
    ): AccountBalances {
        val fx = FxResolver(fxRates)
        val activeAccounts = accounts.filter { it.deletedAt == null }
        val balances = HashMap<Long, Double>()
        val accountsById = HashMap<Long, Account>()
        for (account in activeAccounts) {
            balances[account.id] = account.initialBalance
            accountsById[account.id] = account
        }
        val missingByAccount = HashMap<Long, LinkedHashSet<String>>()
        val allMissing = LinkedHashSet<String>()

        fun recordMissing(accountId: Long, currencies: Set<String>) {
            if (currencies.isEmpty()) return
            allMissing.addAll(currencies)
            val bucket = missingByAccount.getOrPut(accountId) { LinkedHashSet() }
            bucket.addAll(currencies)
        }

        fun adjust(account: Account, deltaLocal: Double) {
            balances[account.id] = (balances[account.id] ?: 0.0) + deltaLocal
        }

        for (tx in transactions) {
            if (tx.deletedAt != null) continue
            when (tx.txType) {
                TxType.EXPENSE -> {
                    val account = accountsById[tx.accountId] ?: continue
                    val converted = fx.convert(tx.amount, tx.currency, account.currency)
                    recordMissing(account.id, converted.missingFxCurrencies)
                    adjust(account, -converted.amount)
                }
                TxType.INCOME -> {
                    val account = accountsById[tx.accountId] ?: continue
                    val converted = fx.convert(tx.amount, tx.currency, account.currency)
                    recordMissing(account.id, converted.missingFxCurrencies)
                    adjust(account, converted.amount)
                }
                TxType.TRANSFER -> {
                    accountsById[tx.accountId]?.let { from ->
                        val converted = fx.convert(tx.amount, tx.currency, from.currency)
                        recordMissing(from.id, converted.missingFxCurrencies)
                        adjust(from, -converted.amount)
                    }
                    tx.toAccountId?.let { toId ->
                        accountsById[toId]?.let { to ->
                            val toAmount = tx.toAmount ?: tx.amount
                            val toCurrency = tx.toCurrency ?: tx.currency
                            val converted = fx.convert(toAmount, toCurrency, to.currency)
                            recordMissing(to.id, converted.missingFxCurrencies)
                            adjust(to, converted.amount)
                        }
                    }
                }
            }
        }

        val results = mutableListOf<AccountBalance>()
        for (account in activeAccounts) {
            val balance = balances[account.id] ?: account.initialBalance
            val balanceInCny = fx.toCny(balance, account.currency)
            val isCredit = account.type == AccountType.CREDIT
            val debtLocal: Double? = if (isCredit) maxOf(0.0, -balance) else null
            val debtInCny: Conversion? = debtLocal?.let { fx.toCny(it, account.currency) }
            val availableCredit: Double? = if (isCredit && account.creditLimit != null) {
                maxOf(0.0, account.creditLimit - (debtLocal ?: 0.0))
            } else {
                null
            }
            val accountMissing = LinkedHashSet<String>()
            missingByAccount[account.id]?.let { accountMissing.addAll(it) }
            accountMissing.addAll(balanceInCny.missingFxCurrencies)
            debtInCny?.let { accountMissing.addAll(it.missingFxCurrencies) }
            allMissing.addAll(accountMissing)
            results += AccountBalance(
                account = account,
                balance = balance,
                balanceCny = balanceInCny.amount,
                outstandingDebt = debtLocal,
                outstandingDebtCny = debtInCny?.amount,
                availableCredit = availableCredit,
                missingFxCurrencies = accountMissing.toSet(),
            )
        }
        return AccountBalances(results, allMissing.toSet())
    }

    /**
     * 证券持仓估值：marketValue = quantity * quotePrice（原币），折 CNY 后
     * 未实现资本利得 = 市值 - 成本。市场/池经 AssetIdentity 派生，不读落库 pool 缓存。
     * 缺报价按 0 计并记入 missingQuoteAssets；缺汇率按 1.0 并记入 missingFxCurrencies。
     */
    fun valueSecurities(
        holdings: List<Holding>,
        assets: List<Asset>,
        quotes: Map<String, Quote>,
        fxRates: Map<String, Double>,
    ): SecuritiesValuation {
        val fx = FxResolver(fxRates)
        val assetsByKey = assets.associateBy { it.key }
        val missingQuotes = LinkedHashSet<String>()
        val missingAssets = LinkedHashSet<String>()
        val allMissingFx = LinkedHashSet<String>()
        val positions = mutableListOf<PositionValuation>()

        for (holding in holdings) {
            val asset = assetsByKey[holding.assetKey]
            val identity = if (asset != null) {
                AssetIdentity.from(asset)
            } else {
                missingAssets += holding.assetKey
                AssetIdentity(
                    key = holding.assetKey,
                    ticker = holding.assetKey,
                    marketRaw = null,
                    currency = holding.currency,
                )
            }
            val quote = quotes[holding.assetKey]
            val quotePrice = quote?.price?.takeIf { it.isFinite() && it > 0.0 }
            if (quotePrice == null) missingQuotes += holding.assetKey
            val valueLocal = holding.quantity * (quotePrice ?: 0.0)
            val currency = normalizeCurrency(holding.currency)
            val valueInCny = fx.toCny(valueLocal, currency)
            val costInCny = fx.toCny(holding.costBasis, currency)
            allMissingFx.addAll(valueInCny.missingFxCurrencies)
            allMissingFx.addAll(costInCny.missingFxCurrencies)
            positions += PositionValuation(
                assetKey = holding.assetKey,
                name = asset?.name ?: holding.assetKey,
                market = identity.resolvedMarket,
                pool = identity.resolvedPool,
                currency = currency,
                quantity = holding.quantity,
                costBasis = holding.costBasis,
                quotePrice = quotePrice,
                quoteDate = if (quotePrice != null) quote?.date else null,
                marketValueLocal = valueLocal,
                marketValueCny = valueInCny.amount,
                costCny = costInCny.amount,
                unrealizedPnlCny = valueInCny.amount - costInCny.amount,
            )
        }

        val totalMarketValue = positions.sumOf { it.marketValueCny }
        val totalCost = positions.sumOf { it.costCny }
        val totalPnl = positions.sumOf { it.unrealizedPnlCny }
        val byMarket = AssetMarket.entries.associateWith { market ->
            val rows = positions.filter { it.market == market }
            MarketAggregate(
                market = market,
                marketValueCny = rows.sumOf { it.marketValueCny },
                costCny = rows.sumOf { it.costCny },
                unrealizedPnlCny = rows.sumOf { it.unrealizedPnlCny },
            )
        }
        val byPool = Pool.entries.associateWith { pool ->
            val rows = positions.filter { it.pool == pool }
            PoolAggregate(
                pool = pool,
                marketValueCny = rows.sumOf { it.marketValueCny },
                costCny = rows.sumOf { it.costCny },
                unrealizedPnlCny = rows.sumOf { it.unrealizedPnlCny },
            )
        }
        return SecuritiesValuation(
            positions = positions,
            totalMarketValueCny = totalMarketValue,
            totalCostCny = totalCost,
            unrealizedPnlCny = totalPnl,
            byMarket = byMarket,
            byPool = byPool,
            missingQuoteAssets = missingQuotes,
            missingAssetKeys = missingAssets,
            missingFxCurrencies = allMissingFx.toSet(),
        )
    }

    /**
     * 总净资产 = 现金/储蓄/电子钱包/券商现金 + 证券持仓市值 - 信用卡负债，
     * 统一折 CNY，并按 fxRates 再折成 displayCurrency。
     */
    fun netWorth(
        accounts: List<Account>,
        transactions: List<LedgerTransaction>,
        holdings: List<Holding>,
        assets: List<Asset>,
        quotes: Map<String, Quote>,
        fxRates: Map<String, Double>,
        displayCurrency: String = "CNY",
    ): NetWorthSummary {
        val fx = FxResolver(fxRates)
        val balanceResult = accountBalances(accounts, transactions, fxRates)
        val securitiesResult = valueSecurities(holdings, assets, quotes, fxRates)
        var cash = 0.0
        var savings = 0.0
        var eWallet = 0.0
        var brokerageCash = 0.0
        var creditDebt = 0.0
        for (balance in balanceResult.accounts) {
            if (!balance.account.includeInAssets) continue
            when (balance.account.type) {
                AccountType.CASH -> cash += balance.balanceCny
                AccountType.DEBIT -> savings += balance.balanceCny
                AccountType.EWALLET -> eWallet += balance.balanceCny
                AccountType.BROKERAGE -> brokerageCash += balance.balanceCny
                AccountType.CREDIT -> creditDebt += balance.outstandingDebtCny ?: 0.0
            }
        }
        val totalAssets = cash + savings + eWallet + brokerageCash + securitiesResult.totalMarketValueCny
        val netWorthCny = totalAssets - creditDebt
        val display = normalizeCurrency(displayCurrency).ifEmpty { "CNY" }
        val displayConversion = fx.convert(netWorthCny, "CNY", display)
        val missing = LinkedHashSet<String>()
        missing.addAll(balanceResult.missingFxCurrencies)
        missing.addAll(securitiesResult.missingFxCurrencies)
        missing.addAll(displayConversion.missingFxCurrencies)
        return NetWorthSummary(
            displayCurrency = display,
            cashCny = cash,
            savingsCny = savings,
            eWalletCny = eWallet,
            brokerageCashCny = brokerageCash,
            securitiesCny = securitiesResult.totalMarketValueCny,
            creditCardDebtCny = creditDebt,
            totalAssetsCny = totalAssets,
            netWorthCny = netWorthCny,
            netWorthDisplay = displayConversion.amount,
            missingFxCurrencies = missing.toSet(),
            accountBalances = balanceResult,
            securities = securitiesResult,
        )
    }

    /**
     * 月度收支统计：只统计当月未删除的 EXPENSE/INCOME（转账不计收支），
     * 金额统一折 CNY。按分类给出金额与占比，daily 覆盖当月每一天。
     */
    fun monthlySummary(
        transactions: List<LedgerTransaction>,
        categories: List<Category>,
        year: Int,
        month: Int,
        fxRates: Map<String, Double>,
    ): MonthlySummary {
        val yearMonth = YearMonth.of(year, month)
        val monthKey = yearMonth.toString()
        val prefix = "$monthKey-"
        val fx = FxResolver(fxRates)
        val categoryNames = categories.associate { it.id to it.name }
        val missing = LinkedHashSet<String>()
        val expenseTotals = LinkedHashMap<Long?, CategoryAccumulator>()
        val incomeTotals = LinkedHashMap<Long?, CategoryAccumulator>()
        val days = LinkedHashMap<String, DayAccumulator>()
        for (day in 1..yearMonth.lengthOfMonth()) {
            val date = yearMonth.atDay(day).toString()
            days[date] = DayAccumulator(date)
        }
        var incomeTotal = 0.0
        var expenseTotal = 0.0
        var incomeCount = 0
        var expenseCount = 0

        for (tx in transactions) {
            if (tx.deletedAt != null) continue
            if (tx.txType == TxType.TRANSFER) continue
            if (!tx.date.startsWith(prefix)) continue
            val day = days[tx.date] ?: continue
            val converted = fx.toCny(tx.amount, tx.currency)
            missing.addAll(converted.missingFxCurrencies)
            when (tx.txType) {
                TxType.EXPENSE -> {
                    expenseTotal += converted.amount
                    expenseCount += 1
                    day.expenseCny += converted.amount
                    day.count += 1
                    val bucket = expenseTotals.getOrPut(tx.categoryId) { CategoryAccumulator() }
                    bucket.amountCny += converted.amount
                    bucket.count += 1
                }
                TxType.INCOME -> {
                    incomeTotal += converted.amount
                    incomeCount += 1
                    day.incomeCny += converted.amount
                    day.count += 1
                    val bucket = incomeTotals.getOrPut(tx.categoryId) { CategoryAccumulator() }
                    bucket.amountCny += converted.amount
                    bucket.count += 1
                }
                TxType.TRANSFER -> Unit
            }
        }

        fun breakdown(
            totals: Map<Long?, CategoryAccumulator>,
            txType: TxType,
            total: Double,
        ): List<CategoryBreakdown> = totals.map { (categoryId, bucket) ->
            CategoryBreakdown(
                categoryId = categoryId,
                name = categoryId?.let { categoryNames[it] } ?: "未分类",
                txType = txType,
                amountCny = bucket.amountCny,
                share = if (total > 0.0) bucket.amountCny / total else 0.0,
                transactionCount = bucket.count,
            )
        }.sortedWith(
            compareByDescending<CategoryBreakdown> { it.amountCny }
                .thenBy { it.name }
                .thenBy { it.categoryId ?: Long.MAX_VALUE },
        )

        val daily = LinkedHashMap<String, DaySummary>()
        for ((date, accumulator) in days) {
            daily[date] = DaySummary(
                date = date,
                incomeCny = accumulator.incomeCny,
                expenseCny = accumulator.expenseCny,
                netCny = accumulator.incomeCny - accumulator.expenseCny,
                transactionCount = accumulator.count,
            )
        }
        return MonthlySummary(
            year = yearMonth.year,
            month = yearMonth.monthValue,
            monthKey = monthKey,
            incomeCny = incomeTotal,
            expenseCny = expenseTotal,
            balanceCny = incomeTotal - expenseTotal,
            expenseByCategory = breakdown(expenseTotals, TxType.EXPENSE, expenseTotal),
            incomeByCategory = breakdown(incomeTotals, TxType.INCOME, incomeTotal),
            daily = daily,
            expenseCount = expenseCount,
            incomeCount = incomeCount,
            missingFxCurrencies = missing.toSet(),
        )
    }

    /**
     * 主页 3 列马卡龙分类卡片网格的数据源：按 DAY / MONTH / YEAR 汇总每个未删除分类
     * 在锚定日期对应周期的折 CNY 总额。已删除交易与转账不计入。
     */
    fun computeCategoryTotalsForPeriod(
        period: HomePeriod,
        anchorDate: String,
        categories: List<Category>,
        transactions: List<LedgerTransaction>,
        fxRates: Map<String, Double>,
    ): List<CategoryPeriodTotal> {
        val anchor = runCatching { LocalDate.parse(anchorDate.trim()) }.getOrNull()
        val dayKey = anchor?.toString() ?: anchorDate.trim()
        val monthKey = anchor?.let { YearMonth.from(it).toString() } ?: anchorDate.trim().take(7)
        val yearKey = anchor?.year?.toString() ?: anchorDate.trim().take(4)
        val inPeriod: (String) -> Boolean = when (period) {
            HomePeriod.DAY -> { date -> date == dayKey }
            HomePeriod.MONTH -> { date -> date.startsWith("$monthKey-") }
            HomePeriod.YEAR -> { date -> date.startsWith("$yearKey-") }
        }
        val fx = FxResolver(fxRates)
        val periodTotals = LinkedHashMap<Long, Double>()
        for (tx in transactions) {
            if (tx.deletedAt != null || tx.txType == TxType.TRANSFER) continue
            val categoryId = tx.categoryId ?: continue
            val amountCny = fx.toCny(tx.amount, tx.currency).amount
            if (inPeriod(tx.date)) {
                periodTotals[categoryId] = (periodTotals[categoryId] ?: 0.0) + amountCny
            }
        }
        return categories.filter { it.deletedAt == null }.map { category ->
            CategoryPeriodTotal(
                category = category,
                amountCny = periodTotals[category.id] ?: 0.0,
            )
        }
    }
}

private fun normalizeCurrency(code: String): String = code.trim().uppercase(Locale.ROOT)

private fun normalizeRates(fxRates: Map<String, Double>): Map<String, Double> {
    val normalized = HashMap<String, Double>(fxRates.size)
    for ((code, rate) in fxRates) {
        val key = normalizeCurrency(code)
        if (key.isNotEmpty()) normalized[key] = rate
    }
    return normalized
}

/** 一次解析好的汇率上下文，避免在循环里重复规范化。 */
private class FxResolver(fxRates: Map<String, Double>) {
    private val rates: Map<String, Double> = normalizeRates(fxRates)

    fun toCny(amount: Double, currency: String): Conversion {
        val code = normalizeCurrency(currency)
        if (code == "CNY") return Conversion(amount)
        val rate = rates[code]
        if (rate == null || !rate.isFinite() || rate <= 0.0) {
            return Conversion(amount, setOf(code))
        }
        return Conversion(amount * rate)
    }

    fun convert(amount: Double, fromCurrency: String, toCurrency: String): Conversion {
        val from = normalizeCurrency(fromCurrency)
        val to = normalizeCurrency(toCurrency)
        if (from == to) return Conversion(amount)
        val missing = LinkedHashSet<String>()
        fun rate(code: String): Double {
            if (code == "CNY") return 1.0
            val raw = rates[code]
            if (raw == null || !raw.isFinite() || raw <= 0.0) {
                missing += code
                return 1.0
            }
            return raw
        }
        val amountInCny = amount * rate(from)
        val result = amountInCny / rate(to)
        return Conversion(result, missing.toSet())
    }
}

private class DayAccumulator(val date: String) {
    var incomeCny: Double = 0.0
    var expenseCny: Double = 0.0
    var count: Int = 0
}

private class CategoryAccumulator {
    var amountCny: Double = 0.0
    var count: Int = 0
}
