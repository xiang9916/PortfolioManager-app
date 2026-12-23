/// 每日净值快照（ADR 0016）：人民币绝对金额口径，双端共有的投资层 + 策略层。
/// 某一策略分组在当日的市值与成本（折人民币）。
public struct DailyStrategySnapshot: Codable, Equatable, Sendable {
    public let groupId: String
    public let groupName: String
    public let marketValue: Double
    public let cost: Double

    public init(groupId: String, groupName: String, marketValue: Double, cost: Double) {
        self.groupId = groupId
        self.groupName = groupName
        self.marketValue = marketValue
        self.cost = cost
    }
}

/// 反算漏记日时使用的持仓基线：份额 / 成本（原币）/ 币种 / 池 / 策略分组。
public struct DailyHoldingBaseline: Codable, Equatable, Sendable {
    public let assetKey: String
    public let quantity: Double
    public let costBasis: Double
    public let currency: String
    public let pool: String
    public let strategyGroupId: String
    public let strategyGroupName: String

    public init(assetKey: String, quantity: Double, costBasis: Double, currency: String,
                pool: String, strategyGroupId: String, strategyGroupName: String) {
        self.assetKey = assetKey
        self.quantity = quantity
        self.costBasis = costBasis
        self.currency = currency
        self.pool = pool
        self.strategyGroupId = strategyGroupId
        self.strategyGroupName = strategyGroupName
    }
}

/// 某一自然日的组合净值快照。
public struct DailyNavSnapshot: Codable, Equatable, Sendable {
    /// 正式每日净值快照的首个记录日（ADR 0016）。
    public static let firstSnapshotDate = "2027-01-01"

    public let date: String
    public let investMarketValue: Double
    public let investCost: Double
    public let investUnrealizedGain: Double
    public let domesticValue: Double
    public let overseasValue: Double
    public let strategies: [DailyStrategySnapshot]
    public let holdingsBaseline: [DailyHoldingBaseline]

    public init(date: String, investMarketValue: Double, investCost: Double,
                investUnrealizedGain: Double, domesticValue: Double, overseasValue: Double,
                strategies: [DailyStrategySnapshot] = [],
                holdingsBaseline: [DailyHoldingBaseline] = []) {
        self.date = date
        self.investMarketValue = investMarketValue
        self.investCost = investCost
        self.investUnrealizedGain = investUnrealizedGain
        self.domesticValue = domesticValue
        self.overseasValue = overseasValue
        self.strategies = strategies
        self.holdingsBaseline = holdingsBaseline
    }
}
