import Foundation

/// 策略分组：用户自定义的投资持仓逻辑分组（ADR 0014）。
/// 每只标的只归属唯一一个分组；系统内置的默认分组不可删除。
public struct StrategyGroup: Codable, Identifiable, Hashable, Sendable {
    public static let defaultId = "default"
    public static let defaultSortOrder: Double = 999999
    public static let defaultName = "默认分组"
    public static let defaultIcon = "folder"
    public static let defaultGroup = StrategyGroup(
        id: defaultId, name: defaultName, icon: defaultIcon,
        sortOrder: defaultSortOrder, isDefault: true)

    public var id: String
    public var name: String
    public var icon: String
    public var sortOrder: Double
    public var isDefault: Bool

    public init(id: String, name: String, icon: String = "folder",
                sortOrder: Double = 0, isDefault: Bool = false) {
        self.id = id
        self.name = name
        self.icon = icon
        self.sortOrder = sortOrder
        self.isDefault = isDefault || id == Self.defaultId
    }
}

/// 每个策略分组按当前估值汇总的展示数据。
/// 无持仓的默认分组由视图按 `count == 0 && isDefault` 隐藏。
public struct StrategyGroupSummary: Codable, Hashable, Identifiable {
    public let id: String
    public let name: String
    public let icon: String
    public let sortOrder: Double
    public let isDefault: Bool
    /// 市值（折人民币）。
    public let marketValue: Double
    /// 成本（折人民币）。
    public let cost: Double
    /// 未实现资本利得（折人民币）。
    public let unrealizedPnl: Double
    /// 组合权重占比（0...1）。
    public let weight: Double
    /// 持仓标的数量。
    public let assetCount: Int
    /// 组内持仓标的。
    public let assets: [AssetPerspectiveRow]

    public init(id: String, name: String, icon: String, sortOrder: Double,
                isDefault: Bool, marketValue: Double, cost: Double,
                unrealizedPnl: Double, weight: Double, assetCount: Int,
                assets: [AssetPerspectiveRow]) {
        self.id = id; self.name = name; self.icon = icon
        self.sortOrder = sortOrder; self.isDefault = isDefault
        self.marketValue = marketValue; self.cost = cost
        self.unrealizedPnl = unrealizedPnl; self.weight = weight
        self.assetCount = assetCount; self.assets = assets
    }

    public var count: Int { assetCount }
    public var group: StrategyGroup {
        StrategyGroup(id: id, name: name, icon: icon,
                      sortOrder: sortOrder, isDefault: isDefault)
    }
    public var totalValueCny: Double { marketValue }
    public var totalCostCny: Double { cost }
    public var totalCost: Double { cost }
    public var unrealizedPnlCny: Double { unrealizedPnl }
    public var totalValue: Double { marketValue }
    public var value: Double { marketValue }
    public var valueCny: Double { marketValue }
    public var costCny: Double { cost }
    public var returnRate: Double { cost > 0 ? unrealizedPnl / cost : 0 }
    public var assetKeys: [String] { assets.map(\.assetKey) }
}

/// 局域网资产同步：导入前预览（来源设备 / 导出时间 / 各表数量）。
public struct AssetSyncPreview: Codable, Hashable, Sendable {
    public let deviceName: String
    public let exportedAt: String
    public let assetCount: Int
    public let holdingCount: Int
    public let strategyGroupCount: Int

    public init(deviceName: String, exportedAt: String, assetCount: Int,
                holdingCount: Int, strategyGroupCount: Int) {
        self.deviceName = deviceName
        self.exportedAt = exportedAt
        self.assetCount = assetCount
        self.holdingCount = holdingCount
        self.strategyGroupCount = strategyGroupCount
    }

    public var sourceDeviceName: String { deviceName }
    public var device: String { deviceName }
}

/// 局域网资产同步：一次全量覆盖导入后的结果摘要。
public struct AssetSyncSummary: Codable, Hashable, Sendable {
    public let assetCount: Int
    public let holdingCount: Int
    public let strategyGroupCount: Int
    public let quoteCount: Int
    public let fxRateCount: Int
    public let dividendCount: Int
    public let dividendFetchMetaCount: Int
    /// 自动备份落盘路径；未开启自动备份时为 nil。
    public let backupPath: String?

    public init(assetCount: Int, holdingCount: Int, strategyGroupCount: Int,
                quoteCount: Int = 0, fxRateCount: Int = 0,
                dividendCount: Int = 0, dividendFetchMetaCount: Int = 0,
                backupPath: String? = nil) {
        self.assetCount = assetCount; self.holdingCount = holdingCount
        self.strategyGroupCount = strategyGroupCount
        self.quoteCount = quoteCount; self.fxRateCount = fxRateCount
        self.dividendCount = dividendCount
        self.dividendFetchMetaCount = dividendFetchMetaCount
        self.backupPath = backupPath
    }

    public var backupCreated: Bool { backupPath != nil }
    public var backupURL: URL? { backupPath.map { URL(fileURLWithPath: $0) } }
}