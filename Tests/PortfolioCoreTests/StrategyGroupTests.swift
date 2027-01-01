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

    // MARK: 拖放跨策略分组移动（moveAssetToStrategyGroup）

    private func seedThreeAssets(_ db: Database) throws {
        try db.upsertStrategyGroup(StrategyGroup(id: "growth", name: "成长策略"))
        try db.upsertStrategyGroup(StrategyGroup(id: "empty", name: "空分组"))
        try db.upsertAssets([
            Asset(key: "MOCK_A", name: "虚构标的 A", pool: .domestic, currency: "CNY",
                  sortOrder: 0, strategyGroupId: "default"),
            Asset(key: "MOCK_B", name: "虚构标的 B", pool: .domestic, currency: "CNY",
                  sortOrder: 1, strategyGroupId: "default"),
            Asset(key: "MOCK_C", name: "虚构标的 C", pool: .domestic, currency: "CNY",
                  sortOrder: 2, strategyGroupId: "default"),
        ])
        try db.upsertHoldings([
            Holding(assetKey: "MOCK_A", quantity: 10, costBasis: 100, currency: "CNY", asOfDate: "2027-01-01"),
            Holding(assetKey: "MOCK_B", quantity: 20, costBasis: 200, currency: "CNY", asOfDate: "2027-01-01"),
            Holding(assetKey: "MOCK_C", quantity: 30, costBasis: 300, currency: "CNY", asOfDate: "2027-01-01"),
        ])
        try db.upsertQuotes([
            Quote(symbol: "MOCK_A", price: 10, currency: "CNY", date: "2027-01-01", source: "fixture"),
            Quote(symbol: "MOCK_B", price: 8, currency: "CNY", date: "2027-01-01", source: "fixture"),
            Quote(symbol: "MOCK_C", price: 6, currency: "CNY", date: "2027-01-01", source: "fixture"),
        ])
    }

    func testMoveAssetToStrategyGroupUpdatesGroupAndGlobalSortOrder() throws {
        let db = try makeDB()
        let repo = Repository(db: db)
        try seedThreeAssets(db)

        try repo.moveAssetToStrategyGroup(
            assetKey: "MOCK_A", targetGroupId: "growth",
            orderedKeys: ["MOCK_B", "MOCK_A", "MOCK_C"])

        let assets = try db.fetchAssets()
        XCTAssertEqual(assets.map(\.key), ["MOCK_B", "MOCK_A", "MOCK_C"])
        let a = try XCTUnwrap(assets.first { $0.key == "MOCK_A" })
        let b = try XCTUnwrap(assets.first { $0.key == "MOCK_B" })
        let c = try XCTUnwrap(assets.first { $0.key == "MOCK_C" })
        XCTAssertEqual(a.strategyGroupId, "growth")
        XCTAssertEqual(a.sortOrder ?? -1, 1, accuracy: 1e-9)
        XCTAssertEqual(b.strategyGroupId, "default")
        XCTAssertEqual(b.sortOrder ?? -1, 0, accuracy: 1e-9)
        XCTAssertEqual(c.strategyGroupId, "default")
        XCTAssertEqual(c.sortOrder ?? -1, 2, accuracy: 1e-9)
    }

    func testMoveAssetIntoEmptyCustomStrategyGroup() throws {
        let db = try makeDB()
        let repo = Repository(db: db)
        try seedThreeAssets(db)

        try repo.moveAssetToStrategyGroup(
            assetKey: "MOCK_A", targetGroupId: "empty",
            orderedKeys: ["MOCK_B", "MOCK_C", "MOCK_A"])

        let summaries = try repo.fetchStrategyGroupSummaries()
        let empty = try XCTUnwrap(summaries.first { $0.id == "empty" })
        XCTAssertEqual(empty.assets.map(\.assetKey), ["MOCK_A"])
        XCTAssertEqual(empty.assetCount, 1)
    }

    func testMoveAssetFromCustomGroupBackToDefault() throws {
        let db = try makeDB()
        let repo = Repository(db: db)
        try seedThreeAssets(db)
        try db.assignAssetsToStrategyGroup(assetKeys: ["MOCK_A"], groupId: "growth")

        try repo.moveAssetToStrategyGroup(
            assetKey: "MOCK_A", targetGroupId: StrategyGroup.defaultId,
            orderedKeys: ["MOCK_B", "MOCK_C", "MOCK_A"])

        let a = try XCTUnwrap(try db.fetchAssets().first { $0.key == "MOCK_A" })
        XCTAssertEqual(a.strategyGroupId, StrategyGroup.defaultId)
        XCTAssertEqual(a.sortOrder ?? -1, 2, accuracy: 1e-9)
    }

    func testSameGroupReorderKeepsStrategyGroupId() throws {
        let db = try makeDB()
        let repo = Repository(db: db)
        try seedThreeAssets(db)
        try db.assignAssetsToStrategyGroup(assetKeys: ["MOCK_A", "MOCK_B"], groupId: "growth")

        try repo.moveAssetToStrategyGroup(
            assetKey: "MOCK_A", targetGroupId: "growth",
            orderedKeys: ["MOCK_B", "MOCK_A", "MOCK_C"])

        let assets = try db.fetchAssets()
        XCTAssertEqual(assets.map(\.key), ["MOCK_B", "MOCK_A", "MOCK_C"])
        for key in ["MOCK_A", "MOCK_B"] {
            let asset = try XCTUnwrap(assets.first { $0.key == key })
            XCTAssertEqual(asset.strategyGroupId, "growth")
        }
        let c = try XCTUnwrap(assets.first { $0.key == "MOCK_C" })
        XCTAssertEqual(c.strategyGroupId, "default")
    }

    func testMoveAssetToUnknownGroupThrowsAndRollsBackAtomically() throws {
        let db = try makeDB()
        let repo = Repository(db: db)
        try seedThreeAssets(db)
        try db.assignAssetsToStrategyGroup(assetKeys: ["MOCK_A"], groupId: "growth")

        let before = try db.fetchAssets()
        XCTAssertThrowsError(try repo.moveAssetToStrategyGroup(
            assetKey: "MOCK_A", targetGroupId: "missing-group",
            orderedKeys: ["MOCK_C", "MOCK_B", "MOCK_A"]))

        let after = try db.fetchAssets()
        XCTAssertEqual(after.map(\.key), before.map(\.key))
        for (old, new) in zip(before, after) {
            XCTAssertEqual(new.strategyGroupId, old.strategyGroupId)
            XCTAssertEqual(new.sortOrder, old.sortOrder)
        }
        let a = try XCTUnwrap(after.first { $0.key == "MOCK_A" })
        XCTAssertEqual(a.strategyGroupId, "growth")
    }

    func testMoveAssetToStrategyGroupLeavesDailyNavSnapshotsUnchanged() throws {
        let db = try makeDB()
        let repo = Repository(db: db)
        try seedThreeAssets(db)
        let snapshot = DailyNavSnapshot(
            date: "2027-01-01",
            investMarketValue: 1000,
            investCost: 800,
            investUnrealizedGain: 200,
            domesticValue: 600,
            overseasValue: 400,
            strategies: [
                DailyStrategySnapshot(groupId: StrategyGroup.defaultId, groupName: "默认分组",
                                      marketValue: 1000, cost: 800)
            ],
            holdingsBaseline: [
                DailyHoldingBaseline(assetKey: "MOCK_A", quantity: 10, costBasis: 100,
                                     currency: "CNY", pool: "domestic",
                                     strategyGroupId: StrategyGroup.defaultId,
                                     strategyGroupName: "默认分组")
            ])
        try db.upsertDailyNavSnapshot(snapshot)
        let before = try db.fetchDailyNavSnapshots()
        XCTAssertEqual(before, [snapshot])

        try repo.moveAssetToStrategyGroup(
            assetKey: "MOCK_A", targetGroupId: "growth",
            orderedKeys: ["MOCK_B", "MOCK_A", "MOCK_C"])

        let after = try db.fetchDailyNavSnapshots()
        XCTAssertEqual(after, before)
        XCTAssertEqual(after, [snapshot])
    }
}
