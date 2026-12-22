import XCTest
@testable import PortfolioCore

/// 策略分组（Schema v11 / ADR 0014）的行为测试。全部使用虚构 fixture。
final class StrategyGroupTests: XCTestCase {
    private var tmpDir: URL!

    override func setUpWithError() throws {
        tmpDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pm-group-tests-" + UUID().uuidString)
        try FileManager.default.createDirectory(at: tmpDir, withIntermediateDirectories: true)
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: tmpDir)
    }

    private func makeDB(_ name: String = "test.db") throws -> Database {
        try Database(path: tmpDir.appendingPathComponent(name).path)
    }

    func testDefaultGroupIsSeededWithFixedFields() throws {
        let db = try makeDB()
        let groups = try db.fetchStrategyGroups()
        XCTAssertEqual(groups.map(\.id), ["default"])
        let def = try XCTUnwrap(groups.first)
        XCTAssertEqual(def.name, "默认分组")
        XCTAssertEqual(def.icon, "folder")
        XCTAssertEqual(def.sortOrder, 999999)
        XCTAssertTrue(def.isDefault)
        XCTAssertEqual(StrategyGroup.defaultId, "default")
    }

    func testUpsertCustomGroupsAndReorder() throws {
        let db = try makeDB()
        // 不指定 sortOrder：默认值 0，仍排在默认分组之前。
        try db.upsertStrategyGroup(StrategyGroup(id: "growth", name: "成长策略", icon: "chart"))
        try db.upsertStrategyGroup(StrategyGroup(id: "income", name: "稳健策略", icon: "shield"))
        var groups = try db.fetchStrategyGroups()
        XCTAssertEqual(groups.map(\.id), ["growth", "income", "default"])
        XCTAssertLessThan(groups[0].sortOrder, StrategyGroup.defaultSortOrder)
        XCTAssertLessThan(groups[1].sortOrder, StrategyGroup.defaultSortOrder)

        try db.reorderStrategyGroups(ids: ["income", "growth"])
        groups = try db.fetchStrategyGroups()
        XCTAssertEqual(groups.map(\.id), ["income", "growth", "default"])
        XCTAssertEqual(groups.first?.sortOrder, 0)
        XCTAssertEqual(groups[1].sortOrder, 1)
        XCTAssertEqual(groups.last?.sortOrder, 999999)

        // 更新已有分组名称/图标
        try db.upsertStrategyGroup(StrategyGroup(id: "growth", name: "成长策略（更新）", icon: "star"))
        let updated = try XCTUnwrap(try db.fetchStrategyGroups().first { $0.id == "growth" })
        XCTAssertEqual(updated.name, "成长策略（更新）")
        XCTAssertEqual(updated.icon, "star")
    }

    func testAssignAndDeleteCustomGroupFallsBackToDefault() throws {
        let db = try makeDB()
        try db.upsertAssets([
            Asset(key: "DEMO-A", name: "虚构标的 A", pool: .domestic, currency: "CNY"),
            Asset(key: "DEMO-B", name: "虚构标的 B", pool: .domestic, currency: "CNY"),
        ])
        try db.upsertStrategyGroup(StrategyGroup(id: "custom", name: "自定义策略"))
        try db.assignAssetsToStrategyGroup(assetKeys: ["DEMO-A", "DEMO-B"], groupId: "custom")
        XCTAssertEqual(try db.fetchAssets().map(\.strategyGroupId), ["custom", "custom"])

        // 禁止删除默认分组。
        XCTAssertThrowsError(try db.deleteStrategyGroup(id: StrategyGroup.defaultId))
        XCTAssertEqual(try db.fetchStrategyGroups().map(\.id), ["custom", "default"])

        try db.deleteStrategyGroup(id: "custom")
        XCTAssertEqual(try db.fetchStrategyGroups().map(\.id), ["default"])
        XCTAssertEqual(try db.fetchAssets().map(\.strategyGroupId), ["default", "default"])
    }

    func testAssignUnknownGroupThrows() throws {
        let db = try makeDB()
        try db.upsertAssets([Asset(key: "DEMO-A", name: "虚构标的", pool: .domestic, currency: "CNY")])
        XCTAssertThrowsError(try db.assignAssetsToStrategyGroup(assetKeys: ["DEMO-A"], groupId: "missing"))
        XCTAssertEqual(try db.fetchAssets().first?.strategyGroupId, "default")
    }

    func testStrategyGroupSummariesAggregateAndExposeAssetList() throws {
        let db = try makeDB()
        let repo = Repository(db: db)
        try db.upsertStrategyGroup(StrategyGroup(id: "growth", name: "成长策略", icon: "chart"))
        try db.upsertAssets([
            Asset(key: "DEMO-A", name: "虚构标的 A", pool: .domestic, currency: "CNY",
                  sortOrder: 1, strategyGroupId: "growth"),
            Asset(key: "DEMO-B", name: "虚构标的 B", pool: .domestic, currency: "CNY",
                  sortOrder: 2, strategyGroupId: "default"),
        ])
        try db.upsertHoldings([
            Holding(assetKey: "DEMO-A", quantity: 10, costBasis: 50, currency: "CNY", asOfDate: "2026-03-31"),
            Holding(assetKey: "DEMO-B", quantity: 5, costBasis: 20, currency: "CNY", asOfDate: "2026-03-31"),
        ])
        try db.upsertQuotes([
            Quote(symbol: "DEMO-A", price: 10, currency: "CNY", date: "2026-03-31", source: "fixture"),
            Quote(symbol: "DEMO-B", price: 8, currency: "CNY", date: "2026-03-31", source: "fixture"),
        ])

        let summaries = try repo.fetchStrategyGroupSummaries()
        XCTAssertEqual(summaries.map(\.id), ["growth", "default"])
        let growth = try XCTUnwrap(summaries.first { $0.id == "growth" })
        XCTAssertEqual(growth.marketValue, 100, accuracy: 1e-9)
        XCTAssertEqual(growth.cost, 50, accuracy: 1e-9)
        XCTAssertEqual(growth.unrealizedPnl, 50, accuracy: 1e-9)
        XCTAssertEqual(growth.weight, 100.0 / 140.0, accuracy: 1e-9)
        XCTAssertEqual(growth.count, 1)
        XCTAssertEqual(growth.assetCount, 1)
        XCTAssertEqual(growth.assets.map(\.assetKey), ["DEMO-A"])
        XCTAssertEqual(growth.assets.first?.strategyGroupId, "growth")
        XCTAssertEqual(growth.assets.first?.strategyGroupName, "成长策略")
        XCTAssertEqual(growth.assets.first?.strategyGroupIcon, "chart")
        XCTAssertEqual(growth.assets.first?.valueCny ?? 0, 100, accuracy: 1e-9)

        let def = try XCTUnwrap(summaries.first { $0.id == "default" })
        XCTAssertTrue(def.isDefault)
        XCTAssertEqual(def.marketValue, 40, accuracy: 1e-9)
        XCTAssertEqual(def.cost, 20, accuracy: 1e-9)
        XCTAssertEqual(def.unrealizedPnl, 20, accuracy: 1e-9)
        XCTAssertEqual(def.weight, 40.0 / 140.0, accuracy: 1e-9)
        XCTAssertEqual(def.count, 1)
        XCTAssertEqual(def.assets.map(\.assetKey), ["DEMO-B"])
        XCTAssertEqual(summaries.reduce(0) { $0 + $1.weight }, 1.0, accuracy: 1e-9)

        let rows = try repo.fetchAssetPerspectives()
        let rowA = try XCTUnwrap(rows.first { $0.assetKey == "DEMO-A" })
        XCTAssertEqual(rowA.strategyGroupId, "growth")
        XCTAssertEqual(rowA.strategyGroupName, "成长策略")
        XCTAssertEqual(rowA.strategyGroupIcon, "chart")
    }

    func testEmptyDefaultGroupKeepsCountZeroForViewHideRule() throws {
        let db = try makeDB()
        let repo = Repository(db: db)
        try db.upsertStrategyGroup(StrategyGroup(id: "empty", name: "空分组"))
        let summaries = try repo.fetchStrategyGroupSummaries()
        let def = try XCTUnwrap(summaries.first { $0.isDefault })
        XCTAssertEqual(def.count, 0)
        XCTAssertEqual(def.marketValue, 0, accuracy: 1e-12)
        XCTAssertEqual(def.weight, 0, accuracy: 1e-12)
        XCTAssertTrue(def.assets.isEmpty)
        let empty = try XCTUnwrap(summaries.first { $0.id == "empty" })
        XCTAssertFalse(empty.isDefault)
        XCTAssertEqual(empty.count, 0)
    }
}
