package io.portfoliomanager.android.domain

import java.time.LocalDate
import java.util.Locale

/** 每日净值快照的记录与漏记日反算（ADR 0016）。纯函数，不依赖 Android 运行时。 */
object DailyNavSnapshotEngine {

    /** 引擎输入：一次读取到的完整本地状态。 */
    data class Input(
        val accounts: List<Account> = emptyList(),
        val transactions: List<LedgerTransaction> = emptyList(),
        val assets: List<Asset> = emptyList(),
        val holdings: List<Holding> = emptyList(),
        val fxRates: List<FxRate> = emptyList(),
        val quotes: List<Quote> = emptyList(),
        val strategyGroups: List<StrategyGroup> = emptyList(),
        val prices: Map<String, List<PricePoint>> = emptyMap(),
        val existingSnapshots: List<DailyNavSnapshot> = emptyList(),
    )

    /** 引擎输出：全部快照（按日期升序）与需要覆盖写入的快照。 */
    data class Outcome(
        val snapshots: List<DailyNavSnapshot>,
        val snapshotsToWrite: List<DailyNavSnapshot>,
    )

    private data class LedgerBalances(
        val cashValue: Double,
        val creditDebt: Double,
        val receivableValue: Double,
        val payableDebt: Double,
    )

    private data class StrategyTotals(
        var name: String,
        var marketValue: Double,
        var cost: Double,
    )

    private class LiveContext(
        val fxRates: Map<String, Double>,
        val quotes: Map<String, Quote>,
        val holdingsBaseline: List<DailyHoldingBaseline>,
        val strategies: List<DailyStrategySnapshot>,
        val marketValue: Double,
        val cost: Double,
        val domesticValue: Double,
        val overseasValue: Double,
        val ledger: LedgerBalances,
    ) {
        companion object {
            fun load(input: Input): LiveContext {
                val fxRates = ValuationEngine.fxRateMap(input.fxRates)
                val normalizedFxRates = ValuationEngine.normalizeFxRates(fxRates)
                val quotes = input.quotes.associateBy { it.symbol }
                val assetsByKey = input.assets.associateBy { it.key }
                val groupsById = HashMap<String, StrategyGroup>()
                for (group in input.strategyGroups) groupsById[group.id] = group
                if (StrategyGroup.DEFAULT_ID !in groupsById) {
                    groupsById[StrategyGroup.DEFAULT_ID] = StrategyGroup.defaultGroup()
                }
                val valuation = ValuationEngine.valueSecuritiesNormalized(
                    holdings = input.holdings,
                    assets = input.assets,
                    quotes = quotes,
                    normalizedFxRates = normalizedFxRates,
                )
                val baseline = ArrayList<DailyHoldingBaseline>(valuation.positions.size)
                val strategyTotals = HashMap<String, StrategyTotals>()
                for (position in valuation.positions.sortedBy { it.assetKey }) {
                    val assignedId = assetsByKey[position.assetKey]?.strategyGroupId
                        ?.trim()?.takeIf { it.isNotEmpty() } ?: StrategyGroup.DEFAULT_ID
                    val group = groupsById[assignedId]
                        ?: groupsById[StrategyGroup.DEFAULT_ID]
                        ?: StrategyGroup.defaultGroup()
                    baseline += DailyHoldingBaseline(
                        assetKey = position.assetKey,
                        quantity = position.quantity,
                        costBasis = position.costBasis,
                        currency = position.currency,
                        pool = position.pool.wireValue,
                        strategyGroupId = group.id,
                        strategyGroupName = group.name,
                    )
                    val totals = strategyTotals.getOrPut(group.id) { StrategyTotals(group.name, 0.0, 0.0) }
                    totals.name = group.name
                    totals.marketValue += position.marketValueCny
                    totals.cost += position.costCny
                }
                val strategies = strategyTotals.map { (id, totals) ->
                    DailyStrategySnapshot(
                        groupId = id,
                        groupName = totals.name,
                        marketValue = totals.marketValue,
                        cost = totals.cost,
                    )
                }.sortedBy { it.groupId }
                val netWorth = ValuationEngine.netWorthNormalized(
                    accounts = input.accounts,
                    transactions = input.transactions,
                    holdings = input.holdings,
                    assets = input.assets,
                    quotes = quotes,
                    normalizedFxRates = normalizedFxRates,
                )
                val creditDebt = netWorth.accountBalances.accounts
                    .filter { it.account.includeInAssets && it.account.type == AccountType.CREDIT }
                    .sumOf { it.outstandingDebtCny ?: 0.0 }
                val ledger = LedgerBalances(
                    cashValue = netWorth.cashCny + netWorth.savingsCny +
                        netWorth.eWalletCny + netWorth.brokerageCashCny,
                    creditDebt = creditDebt,
                    receivableValue = netWorth.receivableCny,
                    payableDebt = netWorth.payableDebtCny,
                )
                return LiveContext(
                    fxRates = fxRates,
                    quotes = quotes,
                    holdingsBaseline = baseline,
                    strategies = strategies,
                    marketValue = valuation.totalMarketValueCny,
                    cost = valuation.totalCostCny,
                    domesticValue = valuation.byPool[Pool.DOMESTIC]?.marketValueCny ?: 0.0,
                    overseasValue = valuation.byPool[Pool.OVERSEAS]?.marketValueCny ?: 0.0,
                    ledger = ledger,
                )
            }
        }
    }

    /**
     * 补齐 FIRST_DAILY_NAV_SNAPSHOT_DATE ..< today 的缺失自然日，并覆盖写入 today。
     * today 早于首日时不计算、不产生任何写入项，直接返回现有快照。
     */
    fun recordAndBackfill(input: Input, today: String): Outcome {
        val existing = input.existingSnapshots
        if (today < FIRST_DAILY_NAV_SNAPSHOT_DATE) {
            return Outcome(existing.sortedBy { it.date }, emptyList())
        }
        require(parseDay(today) != null) { "invalid daily nav snapshot date: $today" }
        val live = LiveContext.load(input)
        val snapshots = ArrayList<DailyNavSnapshot>(existing.size + 16)
        snapshots.addAll(existing)
        val knownDates = snapshots.mapTo(HashSet()) { it.date }
        val pending = ArrayList<DailyNavSnapshot>()

        for (day in naturalDays(FIRST_DAILY_NAV_SNAPSHOT_DATE, today)) {
            if (day in knownDates) continue
            val baseline = latestBaseline(before = day, snapshots = snapshots) ?: live.holdingsBaseline
            val ledger = latestLedger(before = day, snapshots = snapshots) ?: live.ledger
            val snapshot = backfilledSnapshot(day, baseline, ledger, live, input.prices)
            pending += snapshot
            snapshots += snapshot
            knownDates += day
        }

        val todaySnapshot = todaySnapshot(today, live)
        pending += todaySnapshot

        val finalByDate = LinkedHashMap<String, DailyNavSnapshot>()
        for (snapshot in existing) finalByDate[snapshot.date] = snapshot
        for (snapshot in pending) finalByDate[snapshot.date] = snapshot
        return Outcome(
            snapshots = finalByDate.values.sortedBy { it.date },
            snapshotsToWrite = pending,
        )
    }

    /**
     * 局域网同步合并：只覆盖双端共有的投资/策略/基线字段；
     * 本机同日期已有账本列（cashValue 非空）时保留账本列并重算整体资产层。
     */
    fun mergeSyncedSnapshot(incoming: DailyNavSnapshot, local: DailyNavSnapshot?): DailyNavSnapshot {
        val localCash = local?.cashValue ?: return incoming
        val creditDebt = local.creditDebt ?: 0.0
        val receivableValue = local.receivableValue ?: 0.0
        val payableDebt = local.payableDebt ?: 0.0
        val totalAssets = incoming.investMarketValue + localCash + receivableValue
        val totalLiabilities = creditDebt + payableDebt
        return incoming.copy(
            netWorth = totalAssets - totalLiabilities,
            totalAssets = totalAssets,
            totalLiabilities = totalLiabilities,
            cashValue = localCash,
            creditDebt = creditDebt,
            receivableValue = receivableValue,
            payableDebt = payableDebt,
        )
    }

    private fun todaySnapshot(date: String, live: LiveContext): DailyNavSnapshot {
        val ledger = live.ledger
        val totalAssets = live.marketValue + ledger.cashValue + ledger.receivableValue
        val totalLiabilities = ledger.creditDebt + ledger.payableDebt
        return DailyNavSnapshot(
            date = date,
            investMarketValue = live.marketValue,
            investCost = live.cost,
            investUnrealizedGain = live.marketValue - live.cost,
            domesticValue = live.domesticValue,
            overseasValue = live.overseasValue,
            strategies = live.strategies,
            holdingsBaseline = live.holdingsBaseline,
            netWorth = totalAssets - totalLiabilities,
            totalAssets = totalAssets,
            totalLiabilities = totalLiabilities,
            cashValue = ledger.cashValue,
            creditDebt = ledger.creditDebt,
            receivableValue = ledger.receivableValue,
            payableDebt = ledger.payableDebt,
        )
    }

    private fun backfilledSnapshot(
        date: String,
        baseline: List<DailyHoldingBaseline>,
        ledger: LedgerBalances,
        live: LiveContext,
        priceSeries: Map<String, List<PricePoint>>,
    ): DailyNavSnapshot {
        var marketValue = 0.0
        var cost = 0.0
        var domesticValue = 0.0
        var overseasValue = 0.0
        val strategyTotals = HashMap<String, StrategyTotals>()
        val barsCache = HashMap<String, List<PricePoint>>()
        for (item in baseline) {
            val fxRate = fxRateFor(item.currency, live.fxRates)
            val bars = barsCache.getOrPut(item.assetKey) {
                priceSeries[item.assetKey].orEmpty().sortedBy { it.date }
            }
            val price = priceFor(item.assetKey, date, bars, live.quotes)
            val valueCny = item.quantity * (price ?: 0.0) * fxRate
            val costCny = item.costBasis * fxRate
            marketValue += valueCny
            cost += costCny
            if (item.pool == Pool.DOMESTIC.wireValue) {
                domesticValue += valueCny
            } else {
                overseasValue += valueCny
            }
            val totals = strategyTotals.getOrPut(item.strategyGroupId) {
                StrategyTotals(item.strategyGroupName, 0.0, 0.0)
            }
            totals.name = item.strategyGroupName
            totals.marketValue += valueCny
            totals.cost += costCny
        }
        val strategies = strategyTotals.map { (id, totals) ->
            DailyStrategySnapshot(
                groupId = id,
                groupName = totals.name,
                marketValue = totals.marketValue,
                cost = totals.cost,
            )
        }.sortedBy { it.groupId }
        val totalAssets = marketValue + ledger.cashValue + ledger.receivableValue
        val totalLiabilities = ledger.creditDebt + ledger.payableDebt
        return DailyNavSnapshot(
            date = date,
            investMarketValue = marketValue,
            investCost = cost,
            investUnrealizedGain = marketValue - cost,
            domesticValue = domesticValue,
            overseasValue = overseasValue,
            strategies = strategies,
            holdingsBaseline = baseline,
            netWorth = totalAssets - totalLiabilities,
            totalAssets = totalAssets,
            totalLiabilities = totalLiabilities,
            cashValue = ledger.cashValue,
            creditDebt = ledger.creditDebt,
            receivableValue = ledger.receivableValue,
            payableDebt = ledger.payableDebt,
        )
    }

    private fun fxRateFor(currency: String, rates: Map<String, Double>): Double {
        val code = currency.trim().uppercase(Locale.ROOT)
        if (code == "CNY") return 1.0
        val rate = rates[code] ?: return 1.0
        return if (rate.isFinite() && rate > 0.0) rate else 1.0
    }

    /** prices 中 date <= d 的最近一条：优先 rawClose，无效则 close；无历史价回退当前 quote。 */
    private fun priceFor(
        assetKey: String,
        date: String,
        bars: List<PricePoint>,
        quotes: Map<String, Quote>,
    ): Double? {
        var low = 0
        var high = bars.size - 1
        var matched: PricePoint? = null
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (bars[mid].date <= date) {
                matched = bars[mid]
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        if (matched != null) {
            val raw = matched.rawClose
            if (raw != null && raw.isFinite() && raw > 0.0) return raw
            if (matched.close.isFinite() && matched.close > 0.0) return matched.close
        }
        val quote = quotes[assetKey]
        if (quote != null && quote.price.isFinite() && quote.price > 0.0) return quote.price
        return null
    }

    private fun latestBaseline(before: String, snapshots: List<DailyNavSnapshot>): List<DailyHoldingBaseline>? =
        snapshots.filter { it.date < before && it.holdingsBaseline.isNotEmpty() }
            .maxByOrNull { it.date }?.holdingsBaseline

    private fun latestLedger(before: String, snapshots: List<DailyNavSnapshot>): LedgerBalances? {
        val snapshot = snapshots.filter { it.date < before && it.cashValue != null }
            .maxByOrNull { it.date } ?: return null
        return LedgerBalances(
            cashValue = snapshot.cashValue ?: 0.0,
            creditDebt = snapshot.creditDebt ?: 0.0,
            receivableValue = snapshot.receivableValue ?: 0.0,
            payableDebt = snapshot.payableDebt ?: 0.0,
        )
    }

    private fun parseDay(value: String): LocalDate? {
        val date = runCatching { LocalDate.parse(value) }.getOrNull() ?: return null
        return date.takeIf { it.toString() == value }
    }

    /** start <= d < end 的全部自然日；ISO yyyy-MM-dd 可直接按字典序比较。 */
    private fun naturalDays(start: String, endExclusive: String): List<String> {
        val startDate = parseDay(start) ?: return emptyList()
        val endDate = parseDay(endExclusive) ?: return emptyList()
        if (startDate >= endDate) return emptyList()
        val result = ArrayList<String>()
        var cursor = startDate
        while (cursor < endDate) {
            result += cursor.toString()
            cursor = cursor.plusDays(1)
        }
        return result
    }
}
