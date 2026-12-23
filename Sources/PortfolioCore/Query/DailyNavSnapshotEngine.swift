import Foundation

/// 每日净值快照的记录与漏记日反算（ADR 0016）。
public enum DailyNavSnapshotEngine {

    /// 补齐 firstSnapshotDate ..< today 的缺失自然日，并覆盖写入今日快照。
    /// 返回按 date ASC 排序的完整快照列表。
    public static func recordAndBackfill(db: Database, today: String) throws -> [DailyNavSnapshot] {
        let existing = try db.fetchDailyNavSnapshots()
        guard today >= DailyNavSnapshot.firstSnapshotDate else { return existing }
        guard parseDay(today) != nil else {
            throw DatabaseError.exec("invalid daily nav snapshot date: \(today)")
        }

        let live = try LiveContext.load(db: db)
        var snapshots = existing
        var knownDates = Set(snapshots.map { $0.date })
        var pending: [DailyNavSnapshot] = []

        for day in naturalDays(from: DailyNavSnapshot.firstSnapshotDate, toExclusive: today) {
            guard !knownDates.contains(day) else { continue }
            let baseline = latestBaseline(before: day, in: snapshots) ?? live.holdingsBaseline
            let snapshot = try backfilledSnapshot(db: db, date: day, baseline: baseline, live: live)
            pending.append(snapshot)
            snapshots.append(snapshot)
            knownDates.insert(day)
        }

        pending.append(todaySnapshot(live: live, date: today))
        try db.upsertDailyNavSnapshots(pending)
        return try db.fetchDailyNavSnapshots()
    }

    // MARK: - 日期

    private static func dayFormatter() -> DateFormatter {
        let formatter = DateFormatter()
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(identifier: "UTC") ?? TimeZone.current
        formatter.dateFormat = "yyyy-MM-dd"
        formatter.isLenient = false
        return formatter
    }

    private static func parseDay(_ value: String) -> Date? {
        let formatter = dayFormatter()
        guard let date = formatter.date(from: value), formatter.string(from: date) == value else {
            return nil
        }
        return date
    }

    /// 所有自然日：start <= d < end（ISO yyyy-MM-dd 字符串可直接按字典序比较）。
    private static func naturalDays(from start: String, toExclusive end: String) -> [String] {
        guard let startDate = parseDay(start), let endDate = parseDay(end), startDate < endDate else {
            return []
        }
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC") ?? TimeZone.current
        let formatter = dayFormatter()
        var result: [String] = []
        var cursor = startDate
        while cursor < endDate {
            result.append(formatter.string(from: cursor))
            guard let next = calendar.date(byAdding: .day, value: 1, to: cursor) else { break }
            cursor = next
        }
        return result
    }

    // MARK: - 基线

    private static func latestBaseline(before day: String,
                                       in snapshots: [DailyNavSnapshot]) -> [DailyHoldingBaseline]? {
        snapshots
            .filter { $0.date < day && !$0.holdingsBaseline.isEmpty }
            .max { $0.date < $1.date }?
            .holdingsBaseline
    }

    /// 当前实时持仓与实时估值（复用 PortfolioValuation 的 quote → rawClose → close 口径）。
    private struct LiveContext {
        let fxRates: [String: Double]
        let quotes: [String: Quote]
        let holdingsBaseline: [DailyHoldingBaseline]
        let strategies: [DailyStrategySnapshot]
        let marketValue: Double
        let cost: Double
        let domesticValue: Double
        let overseasValue: Double

        static func load(db: Database) throws -> LiveContext {
            let valuation = try Repository(db: db).loadValuation()
            let assets = try db.fetchAssets()
            let assetsByKey = Dictionary(uniqueKeysWithValues: assets.map { ($0.key, $0) })
            let groups = try db.fetchStrategyGroups()
            var groupsByID = Dictionary(uniqueKeysWithValues: groups.map { ($0.id, $0) })
            if groupsByID[StrategyGroup.defaultId] == nil {
                groupsByID[StrategyGroup.defaultId] = StrategyGroup.defaultGroup
            }

            var fxRates: [String: Double] = ["CNY": 1.0]
            for rate in try db.fetchFxRates() where rate.rateToCny.isFinite && rate.rateToCny > 0 {
                fxRates[rate.currency] = rate.rateToCny
            }

            var baseline: [DailyHoldingBaseline] = []
            var strategyTotals: [String: (name: String, marketValue: Double, cost: Double)] = [:]
            for position in valuation.positions.sorted(by: { $0.assetKey < $1.assetKey }) {
                let assignedId = assetsByKey[position.assetKey]?.strategyGroupId ?? StrategyGroup.defaultId
                let group = groupsByID[assignedId]
                    ?? groupsByID[StrategyGroup.defaultId]
                    ?? StrategyGroup.defaultGroup
                baseline.append(DailyHoldingBaseline(
                    assetKey: position.assetKey,
                    quantity: position.quantity,
                    costBasis: position.costBasis,
                    currency: position.currency,
                    pool: position.pool.rawValue,
                    strategyGroupId: group.id,
                    strategyGroupName: group.name))
                var totals = strategyTotals[group.id]
                    ?? (name: group.name, marketValue: 0, cost: 0)
                totals.name = group.name
                totals.marketValue += position.valueCny
                totals.cost += position.costCny
                strategyTotals[group.id] = totals
            }

            let strategies = strategyTotals.map { id, totals in
                DailyStrategySnapshot(groupId: id, groupName: totals.name,
                                      marketValue: totals.marketValue, cost: totals.cost)
            }.sorted { $0.groupId < $1.groupId }

            return LiveContext(
                fxRates: fxRates,
                quotes: try db.fetchLatestQuotes(),
                holdingsBaseline: baseline,
                strategies: strategies,
                marketValue: valuation.totalValueCny,
                cost: valuation.totalCostCny,
                domesticValue: valuation.domesticValueCny,
                overseasValue: valuation.overseasValueCny)
        }
    }

    // MARK: - 快照计算

    private static func todaySnapshot(live: LiveContext, date: String) -> DailyNavSnapshot {
        DailyNavSnapshot(
            date: date,
            investMarketValue: live.marketValue,
            investCost: live.cost,
            investUnrealizedGain: live.marketValue - live.cost,
            domesticValue: live.domesticValue,
            overseasValue: live.overseasValue,
            strategies: live.strategies,
            holdingsBaseline: live.holdingsBaseline)
    }

    private static func backfilledSnapshot(db: Database, date: String,
                                           baseline: [DailyHoldingBaseline],
                                           live: LiveContext) throws -> DailyNavSnapshot {
        var barsByAsset: [String: [PricePoint]] = [:]
        for item in baseline where barsByAsset[item.assetKey] == nil {
            barsByAsset[item.assetKey] = try db.fetchPrices(assetKey: item.assetKey)
        }

        var marketValue = 0.0
        var cost = 0.0
        var domesticValue = 0.0
        var overseasValue = 0.0
        var strategyTotals: [String: (name: String, marketValue: Double, cost: Double)] = [:]

        for item in baseline {
            let rawRate = live.fxRates[item.currency]
            let fxRate = rawRate.map { $0.isFinite && $0 > 0 ? $0 : 1.0 } ?? 1.0
            let price = price(for: item.assetKey, onOrBefore: date,
                              bars: barsByAsset[item.assetKey] ?? [], quotes: live.quotes)
            let valueCny = item.quantity * (price ?? 0) * fxRate
            let costCny = item.costBasis * fxRate

            marketValue += valueCny
            cost += costCny
            if item.pool == Pool.domestic.rawValue {
                domesticValue += valueCny
            } else {
                overseasValue += valueCny
            }

            var totals = strategyTotals[item.strategyGroupId]
                ?? (name: item.strategyGroupName, marketValue: 0, cost: 0)
            totals.name = item.strategyGroupName
            totals.marketValue += valueCny
            totals.cost += costCny
            strategyTotals[item.strategyGroupId] = totals
        }

        let strategies = strategyTotals.map { id, totals in
            DailyStrategySnapshot(groupId: id, groupName: totals.name,
                                  marketValue: totals.marketValue, cost: totals.cost)
        }.sorted { $0.groupId < $1.groupId }

        return DailyNavSnapshot(
            date: date,
            investMarketValue: marketValue,
            investCost: cost,
            investUnrealizedGain: marketValue - cost,
            domesticValue: domesticValue,
            overseasValue: overseasValue,
            strategies: strategies,
            holdingsBaseline: baseline)
    }

    /// prices 中 date <= d 的最近一条：优先 rawClose，nil 则 close；无历史价回退当前 quote。
    private static func price(for assetKey: String, onOrBefore date: String,
                              bars: [PricePoint], quotes: [String: Quote]) -> Double? {
        var low = 0
        var high = bars.count - 1
        var matched: PricePoint?
        while low <= high {
            let mid = (low + high) / 2
            if bars[mid].date <= date {
                matched = bars[mid]
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        if let bar = matched {
            if let raw = bar.rawClose, raw.isFinite, raw > 0 { return raw }
            if bar.close.isFinite, bar.close > 0 { return bar.close }
        }
        if let quote = quotes[assetKey], quote.price.isFinite, quote.price > 0 {
            return quote.price
        }
        return nil
    }
}
