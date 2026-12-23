import XCTest
@testable import PortfolioCore

/// 每日净值快照（Schema v12 / ADR 0016）行为测试。所有标的与数字均为虚构 fixture。
final class DailyNavSnapshotTests: XCTestCase {
    private var tmpDir: URL!

    override func setUpWithError() throws {
        tmpDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pm-daily-nav-tests-" + UUID().uuidString)
        try FileManager.default.createDirectory(at: tmpDir, withIntermediateDirectories: true)
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: tmpDir)
    }

    private func makeDB(_ name: String = "test.db") throws -> Database {
        try Database(path: tmpDir.appendingPathComponent(name).path)
    }

    private func seedPortfolio(_ db: Database) throws {
        try db.upsertStrategyGroup(StrategyGroup(id: "growth", name: "成长策略", icon: "chart"))
        try db.upsertAssets([
            Asset(key: "DEMO-A", name: "虚构标的 A", ticker: "DEMOA",
                  assetClass: "fiction", pool: .overseas, currency: "USD",
                  source: "fixture", strategyGroupId: "growth"),
            Asset(key: "DEMO-B", name: "虚构标的 B", ticker: "DEMOB",
                  market: .cn, assetClass: "fiction", pool: .domestic, currency: "CNY",
                  source: "fixture"),
        ])
        try db.upsertHoldings([
            Holding(assetKey: "DEMO-A", quantity: 10, costBasis: 50,
                    currency: "USD", asOfDate: "2026-12-31"),
            Holding(assetKey: "DEMO-B", quantity: 5, costBasis: 20,
                    currency: "CNY", asOfDate: "2026-12-31"),
        ])
        try db.upsertFxRates([FxRate(currency: "USD", rateToCny: 7,
                                    asOfDate: "2026-12-31", source: "fixture")])
        try db.upsertQuotes([
            Quote(symbol: "DEMO-A", price: 13, currency: "USD",
                  date: "2027-01-01", source: "fixture"),
            Quote(symbol: "DEMO-B", price: 9, currency: "CNY",
                  date: "2027-01-01", source: "fixture"),
        ])
    }

    private func assertTotals(_ s: DailyNavSnapshot,
                              marketValue: Double, cost: Double,
                              domestic: Double, overseas: Double,
                              file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertEqual(s.investMarketValue, marketValue, accuracy: 1e-9, file: file, line: line)
        XCTAssertEqual(s.investCost, cost, accuracy: 1e-9, file: file, line: line)
        XCTAssertEqual(s.investUnrealizedGain, marketValue - cost, accuracy: 1e-9, file: file, line: line)
        XCTAssertEqual(s.domesticValue, domestic, accuracy: 1e-9, file: file, line: line)
        XCTAssertEqual(s.overseasValue, overseas, accuracy: 1e-9, file: file, line: line)
    }

    private func sampleSnapshots() -> [DailyNavSnapshot] {
        [
            DailyNavSnapshot(
                date: "2027-01-01",
                investMarketValue: 101.5,
                investCost: 80,
                investUnrealizedGain: 21.5,
                domesticValue: 31.5,
                overseasValue: 70,
                strategies: [
                    DailyStrategySnapshot(groupId: "default", groupName: "默认分组",
                                          marketValue: 31.5, cost: 20),
                    DailyStrategySnapshot(groupId: "growth", groupName: "成长策略",
                                          marketValue: 70, cost: 60),
                ],
                holdingsBaseline: [
                    DailyHoldingBaseline(assetKey: "DEMO-A", quantity: 10, costBasis: 6,
                                         currency: "USD", pool: "overseas",
                                         strategyGroupId: "growth", strategyGroupName: "成长策略"),
                ]),
            DailyNavSnapshot(
                date: "2027-01-02",
                investMarketValue: 102.5,
                investCost: 80,
                investUnrealizedGain: 22.5,
                domesticValue: 32.5,
                overseasValue: 70,
                strategies: [
                    DailyStrategySnapshot(groupId: "growth", groupName: "成长策略",
                                          marketValue: 70, cost: 60),
                ],
                holdingsBaseline: [
                    DailyHoldingBaseline(assetKey: "DEMO-A", quantity: 10, costBasis: 6,
                                         currency: "USD", pool: "overseas",
                                         strategyGroupId: "growth", strategyGroupName: "成长策略"),
                ]),
        ]
    }

    // MARK: - 模型 / 数据库

    func testDatabaseUpsertOverwritesSameDateAndFetchesOrderedAscending() throws {
        let db = try makeDB("db.db")
        let samples = sampleSnapshots()
        try db.upsertDailyNavSnapshot(samples[1])
        try db.upsertDailyNavSnapshot(samples[0])
        XCTAssertEqual(try db.fetchDailyNavSnapshots(), samples)

        let updated = DailyNavSnapshot(
            date: "2027-01-01",
            investMarketValue: 7, investCost: 5, investUnrealizedGain: 2,
            domesticValue: 3, overseasValue: 4,
            strategies: [], holdingsBaseline: [])
        try db.upsertDailyNavSnapshot(updated)
        let rows = try db.fetchDailyNavSnapshots()
        XCTAssertEqual(rows.count, 2)
        XCTAssertEqual(rows[0], updated)
        XCTAssertEqual(rows[1], samples[1])
    }

    func testUpgradeFromV11CreatesDailyNavSnapshotsTableAndClearWorks() throws {
        let file = tmpDir.appendingPathComponent("upgrade-v11.db").path
        do {
            let db = try Database(path: file)
            try db.exec("DROP TABLE daily_nav_snapshots")
            try db.exec("UPDATE schema_meta SET value='11' WHERE key='version'")
        }
        let upgraded = try Database(path: file)
        XCTAssertEqual(Schema.version, 12)
        XCTAssertEqual(upgraded.currentSchemaVersion(), 12)
        XCTAssertEqual(try upgraded.fetchDailyNavSnapshots(), [])

        let snapshots = sampleSnapshots()
        try upgraded.upsertDailyNavSnapshots(snapshots)
        XCTAssertEqual(try upgraded.fetchDailyNavSnapshots(), snapshots)

        try upgraded.clearDailyNavSnapshots()
        XCTAssertEqual(try upgraded.fetchDailyNavSnapshots(), [])

        try upgraded.upsertDailyNavSnapshots(snapshots)
        try upgraded.clearAssetsData()
        XCTAssertEqual(try upgraded.fetchDailyNavSnapshots(), [])
    }

    // MARK: - 记录与反算引擎

    func testBeforeFirstSnapshotDateDoesNotWriteAndReturnsExisting() throws {
        let db = try makeDB()
        try seedPortfolio(db)
        let existing = DailyNavSnapshot(
            date: "2026-06-01", investMarketValue: 1, investCost: 1,
            investUnrealizedGain: 0, domesticValue: 1, overseasValue: 0,
            strategies: [], holdingsBaseline: [])
        try db.upsertDailyNavSnapshot(existing)

        let result = try DailyNavSnapshotEngine.recordAndBackfill(db: db, today: "2026-12-31")
        XCTAssertEqual(result, [existing])
        XCTAssertEqual(try db.fetchDailyNavSnapshots(), [existing])
    }

    func testFirstSnapshotOn20270101UsesLiveValuationAndStrategies() throws {
        let db = try makeDB()
        try seedPortfolio(db)

        let result = try DailyNavSnapshotEngine.recordAndBackfill(db: db, today: "2027-01-01")
        XCTAssertEqual(result.map(\.date), ["2027-01-01"])
        let s = result[0]
        assertTotals(s, marketValue: 955, cost: 370, domestic: 45, overseas: 910)
        XCTAssertEqual(s.strategies, [
            DailyStrategySnapshot(groupId: "default", groupName: "默认分组",
                                  marketValue: 45, cost: 20),
            DailyStrategySnapshot(groupId: "growth", groupName: "成长策略",
                                  marketValue: 910, cost: 350),
        ])
        XCTAssertEqual(s.holdingsBaseline, [
            DailyHoldingBaseline(assetKey: "DEMO-A", quantity: 10, costBasis: 50,
                                 currency: "USD", pool: "overseas",
                                 strategyGroupId: "growth", strategyGroupName: "成长策略"),
            DailyHoldingBaseline(assetKey: "DEMO-B", quantity: 5, costBasis: 20,
                                 currency: "CNY", pool: "domestic",
                                 strategyGroupId: "default", strategyGroupName: "默认分组"),
        ])
    }

    func testRepeatedRecordOnSameDayOverwrites() throws {
        let db = try makeDB()
        try seedPortfolio(db)
        _ = try DailyNavSnapshotEngine.recordAndBackfill(db: db, today: "2027-01-01")

        try db.upsertQuotes([Quote(symbol: "DEMO-A", price: 14, currency: "USD",
                                   date: "2027-01-01", source: "fixture")])
        let result = try DailyNavSnapshotEngine.recordAndBackfill(db: db, today: "2027-01-01")
        XCTAssertEqual(result.count, 1)
        assertTotals(result[0], marketValue: 1025, cost: 370, domestic: 45, overseas: 980)
        XCTAssertEqual(try db.fetchDailyNavSnapshots().count, 1)
        XCTAssertEqual(try db.fetchDailyNavSnapshots()[0], result[0])
    }

    func testBackfillsMissingDaysUsingPriorBaselineHistoricalPricesAndCurrentFX() throws {
        let db = try makeDB()
        try seedPortfolio(db)
        // 2027-01-01 是周五，01-02/01-03 是周末；01-04 有新的历史价。
        try db.upsertPrices([
            PricePoint(assetKey: "DEMO-A", date: "2027-01-01", close: 99,
                       rawClose: 11, currency: "USD"),
            PricePoint(assetKey: "DEMO-A", date: "2027-01-04", close: 15,
                       rawClose: nil, currency: "USD"),
            PricePoint(assetKey: "DEMO-B", date: "2027-01-01", close: 8,
                       rawClose: nil, currency: "CNY"),
            PricePoint(assetKey: "DEMO-B", date: "2027-01-04", close: 99,
                       rawClose: 9.5, currency: "CNY"),
        ])
        _ = try DailyNavSnapshotEngine.recordAndBackfill(db: db, today: "2027-01-01")

        // 之后发生交易且行情、汇率变化：漏记日仍用 01-01 旧基线 + 当前汇率 + 历史价。
        try db.updateHolding(assetKey: "DEMO-A", quantity: 20, costBasis: 100, currency: "USD")
        try db.updateHolding(assetKey: "DEMO-B", quantity: 10, costBasis: 30, currency: "CNY")
        try db.upsertFxRates([FxRate(currency: "USD", rateToCny: 8,
                                    asOfDate: "2027-01-05", source: "fixture")])
        try db.upsertQuotes([
            Quote(symbol: "DEMO-A", price: 20, currency: "USD",
                  date: "2027-01-05", source: "fixture"),
            Quote(symbol: "DEMO-B", price: 12, currency: "CNY",
                  date: "2027-01-05", source: "fixture"),
        ])

        let result = try DailyNavSnapshotEngine.recordAndBackfill(db: db, today: "2027-01-05")
        XCTAssertEqual(result.map(\.date),
                       ["2027-01-01", "2027-01-02", "2027-01-03", "2027-01-04", "2027-01-05"])

        // 已有的 01-01 快照保持不变（旧汇率 7、旧行情）。
        assertTotals(result[0], marketValue: 955, cost: 370, domestic: 45, overseas: 910)

        let oldBaseline = result[0].holdingsBaseline
        XCTAssertEqual(oldBaseline.map(\.quantity), [10, 5])

        // 01-02（周六）与 01-03（周日）前向填充 01-01 的价格。
        for i in 1...2 {
            assertTotals(result[i], marketValue: 920, cost: 420, domestic: 40, overseas: 880)
            XCTAssertEqual(result[i].holdingsBaseline, oldBaseline)
            XCTAssertEqual(result[i].strategies, [
                DailyStrategySnapshot(groupId: "default", groupName: "默认分组",
                                      marketValue: 40, cost: 20),
                DailyStrategySnapshot(groupId: "growth", groupName: "成长策略",
                                      marketValue: 880, cost: 400),
            ])
        }

        // 01-04：DEMO-A rawClose 为 nil → close 15；DEMO-B 优先 rawClose 9.5。
        assertTotals(result[3], marketValue: 1247.5, cost: 420, domestic: 47.5, overseas: 1200)
        XCTAssertEqual(result[3].holdingsBaseline, oldBaseline)
        XCTAssertEqual(result[3].strategies, [
            DailyStrategySnapshot(groupId: "default", groupName: "默认分组",
                                  marketValue: 47.5, cost: 20),
            DailyStrategySnapshot(groupId: "growth", groupName: "成长策略",
                                  marketValue: 1200, cost: 400),
        ])

        // 今日使用当前实时持仓与实时估值。
        assertTotals(result[4], marketValue: 3320, cost: 830, domestic: 120, overseas: 3200)
        XCTAssertEqual(result[4].holdingsBaseline.map(\.quantity), [20, 10])
    }

    func testBackfillFallsBackToLiveHoldingsAndCurrentQuotesWithoutHistory() throws {
        let db = try makeDB()
        try seedPortfolio(db)
        // 历史价只从 01-05 开始；01-01..01-04 都没有 date <= d 的价格。
        try db.upsertPrices([
            PricePoint(assetKey: "DEMO-A", date: "2027-01-05", close: 50,
                       rawClose: 50, currency: "USD"),
        ])

        let result = try DailyNavSnapshotEngine.recordAndBackfill(db: db, today: "2027-01-04")
        XCTAssertEqual(result.map(\.date),
                       ["2027-01-01", "2027-01-02", "2027-01-03", "2027-01-04"])
        for snap in result {
            assertTotals(snap, marketValue: 955, cost: 370, domestic: 45, overseas: 910)
        }
        XCTAssertEqual(result[0].holdingsBaseline.map(\.quantity), [10, 5])
        XCTAssertEqual(result[3].strategies.first { $0.groupId == "growth" }?.marketValue ?? 0,
                       910, accuracy: 1e-9)
    }

    func testTodayFollowsValuationPricePreference() throws {
        let db = try makeDB()
        try db.upsertAssets([Asset(key: "DEMO-C", name: "虚构标的 C", ticker: "DEMOC",
                                   market: .cn, assetClass: "fiction", pool: .domestic,
                                   currency: "CNY")])
        try db.upsertHoldings([Holding(assetKey: "DEMO-C", quantity: 2, costBasis: 5,
                                       currency: "CNY", asOfDate: "2026-12-31")])
        try db.upsertPrices([PricePoint(assetKey: "DEMO-C", date: "2027-01-01",
                                        close: 9, rawClose: nil, currency: "CNY")])

        var result = try DailyNavSnapshotEngine.recordAndBackfill(db: db, today: "2027-01-01")
        XCTAssertEqual(result.count, 1)
        XCTAssertEqual(result[0].investMarketValue, 18, accuracy: 1e-9)   // close 兜底

        try db.upsertPrices([PricePoint(assetKey: "DEMO-C", date: "2027-01-01",
                                        close: 9, rawClose: 7, currency: "CNY")])
        result = try DailyNavSnapshotEngine.recordAndBackfill(db: db, today: "2027-01-01")
        XCTAssertEqual(result.count, 1)
        XCTAssertEqual(result[0].investMarketValue, 14, accuracy: 1e-9)   // 优先 rawClose

        try db.upsertQuotes([Quote(symbol: "DEMO-C", price: 11, currency: "CNY",
                                   date: "2027-01-01", source: "fixture")])
        result = try DailyNavSnapshotEngine.recordAndBackfill(db: db, today: "2027-01-01")
        XCTAssertEqual(result.count, 1)
        assertTotals(result[0], marketValue: 22, cost: 5, domestic: 22, overseas: 0)
    }

    func testBackfillSkipsSnapshotsWithEmptyBaselineAndKeepsExistingSnapshots() throws {
        let db = try makeDB()
        try seedPortfolio(db)
        let oldBaseline = [
            DailyHoldingBaseline(assetKey: "DEMO-A", quantity: 4, costBasis: 30,
                                 currency: "USD", pool: "overseas",
                                 strategyGroupId: "growth", strategyGroupName: "成长策略"),
            DailyHoldingBaseline(assetKey: "DEMO-B", quantity: 2, costBasis: 10,
                                 currency: "CNY", pool: "domestic",
                                 strategyGroupId: "default", strategyGroupName: "默认分组"),
        ]
        try db.upsertDailyNavSnapshots([
            DailyNavSnapshot(date: "2027-01-01", investMarketValue: 1, investCost: 1,
                             investUnrealizedGain: 0, domesticValue: 1, overseasValue: 0,
                             strategies: [], holdingsBaseline: oldBaseline),
            DailyNavSnapshot(date: "2027-01-03", investMarketValue: 2, investCost: 2,
                             investUnrealizedGain: 0, domesticValue: 2, overseasValue: 0,
                             strategies: [], holdingsBaseline: []),
        ])
        try db.upsertPrices([
            PricePoint(assetKey: "DEMO-A", date: "2027-01-01", close: 99,
                       rawClose: 10, currency: "USD"),
            PricePoint(assetKey: "DEMO-B", date: "2027-01-01", close: 5,
                       rawClose: nil, currency: "CNY"),
        ])

        let result = try DailyNavSnapshotEngine.recordAndBackfill(db: db, today: "2027-01-05")
        XCTAssertEqual(result.map(\.date),
                       ["2027-01-01", "2027-01-02", "2027-01-03", "2027-01-04", "2027-01-05"])
        // 01-02 与 01-04 的最近非空基线都是 01-01 的旧基线（跳过 01-03 的空基线）。
        XCTAssertEqual(result[1].holdingsBaseline, oldBaseline)
        XCTAssertEqual(result[3].holdingsBaseline, oldBaseline)
        XCTAssertEqual(result[1].investMarketValue, 4 * 10 * 7 + 2 * 5, accuracy: 1e-9)
        XCTAssertEqual(result[3].investMarketValue, 4 * 10 * 7 + 2 * 5, accuracy: 1e-9)
        // 已有快照（含空基线那天）不被补算覆盖。
        XCTAssertEqual(result[0].investMarketValue, 1, accuracy: 1e-9)
        XCTAssertEqual(result[2].investMarketValue, 2, accuracy: 1e-9)
    }

    func testMissingFXDefaultsToOneAndMissingPriceIsZero() throws {
        let db = try makeDB()
        try db.upsertAssets([
            Asset(key: "DEMO-D", name: "虚构标的 D", ticker: "DEMOD",
                  assetClass: "fiction", pool: .overseas, currency: "EUR", source: "fixture"),
            Asset(key: "DEMO-E", name: "虚构标的 E", ticker: "DEMOE",
                  assetClass: "fiction", pool: .overseas, currency: "USD", source: "fixture"),
        ])
        try db.upsertHoldings([
            Holding(assetKey: "DEMO-D", quantity: 2, costBasis: 4,
                    currency: "EUR", asOfDate: "2026-12-31"),
            Holding(assetKey: "DEMO-E", quantity: 1, costBasis: 3,
                    currency: "USD", asOfDate: "2026-12-31"),
        ])
        try db.upsertQuotes([Quote(symbol: "DEMO-D", price: 10, currency: "EUR",
                                   date: "2027-01-01", source: "fixture")])

        let result = try DailyNavSnapshotEngine.recordAndBackfill(db: db, today: "2027-01-01")
        XCTAssertEqual(result.count, 1)
        // 缺汇率按 1:1；DEMO-E 无报价/历史价 → 市值 0，成本仍计入。
        assertTotals(result[0], marketValue: 20, cost: 7, domestic: 0, overseas: 20)
    }

    // MARK: - JSON 备份 / 局域网 AssetOnly 往返

    func testJSONBackupRoundTripsDailyNavSnapshots() throws {
        let src = try makeDB("json-src.db")
        let snapshots = sampleSnapshots()
        try src.upsertDailyNavSnapshots(snapshots)
        let url = tmpDir.appendingPathComponent("backup.json")
        try BackupManager(db: src, backupDir: tmpDir).exportJSON(to: url)
        let root = try XCTUnwrap(try JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        XCTAssertEqual(root["schema_version"] as? Int, 12)
        let rows = try XCTUnwrap(root["daily_nav_snapshots"] as? [[String: Any]])
        XCTAssertEqual(rows.compactMap { $0["date"] as? String }, ["2027-01-01", "2027-01-02"])

        let dst = try makeDB("json-dst.db")
        try BackupManager(db: dst, backupDir: tmpDir).importJSON(from: url)
        XCTAssertEqual(try dst.fetchDailyNavSnapshots(), snapshots)

        // clearAssets 全量恢复：本机独有快照被清掉，与备份一致。
        let extra = DailyNavSnapshot(
            date: "2027-02-01", investMarketValue: 1, investCost: 1,
            investUnrealizedGain: 0, domesticValue: 0, overseasValue: 1,
            strategies: [], holdingsBaseline: [])
        try dst.upsertDailyNavSnapshot(extra)
        try BackupManager(db: dst, backupDir: tmpDir)
            .importJSON(from: url, clearAssets: true)
        XCTAssertEqual(try dst.fetchDailyNavSnapshots(), snapshots)

        // 旧备份没有 daily_nav_snapshots 键：不报错。
        let legacy = tmpDir.appendingPathComponent("legacy.json")
        try """
        {"schema_version": 11, "assets": [], "holdings": []}
        """.write(to: legacy, atomically: true, encoding: .utf8)
        let legacyDB = try makeDB("legacy.db")
        XCTAssertNoThrow(try BackupManager(db: legacyDB, backupDir: tmpDir).importJSON(from: legacy))
        XCTAssertEqual(try legacyDB.fetchDailyNavSnapshots(), [])
    }

    func testAssetOnlyJSONCodecRoundTripsDailyNavSnapshots() throws {
        let src = try makeDB("asset-src.db")
        try seedPortfolio(src)
        let snapshots = sampleSnapshots()
        try src.upsertDailyNavSnapshots(snapshots)
        let bm = BackupManager(db: src, backupDir: tmpDir)
        let data = try bm.exportAssetOnlyJSON()
        let root = try XCTUnwrap(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        XCTAssertEqual(root["schema_version"] as? Int, 12)
        XCTAssertEqual((root["daily_nav_snapshots"] as? [[String: Any]])?.count, 2)

        let parsed = try AssetOnlyJSONCodec.parse(data)
        XCTAssertEqual(parsed.dailyNavSnapshots, snapshots)

        let dstDir = tmpDir.appendingPathComponent("dst-backups", isDirectory: true)
        try FileManager.default.createDirectory(at: dstDir, withIntermediateDirectories: true)
        let dst = try makeDB("asset-dst.db")
        try dst.upsertDailyNavSnapshot(DailyNavSnapshot(
            date: "2027-02-01", investMarketValue: 9, investCost: 9,
            investUnrealizedGain: 0, domesticValue: 9, overseasValue: 0,
            strategies: [], holdingsBaseline: []))
        let summary = try BackupManager(db: dst, backupDir: dstDir)
            .importAssetOnlyJSON(data, autoBackup: false)
        XCTAssertNil(summary.backupPath)
        XCTAssertEqual(try dst.fetchDailyNavSnapshots(), snapshots)

        // 旧 payload（无 daily_nav_snapshots 键）仍可解析/导入。
        var legacyRoot = root
        legacyRoot.removeValue(forKey: "daily_nav_snapshots")
        let legacyData = try JSONSerialization.data(withJSONObject: legacyRoot)
        XCTAssertNoThrow(try AssetOnlyJSONCodec.parse(legacyData))
        let legacyDB = try makeDB("asset-legacy.db")
        XCTAssertNoThrow(try BackupManager(db: legacyDB, backupDir: dstDir)
            .importAssetOnlyJSON(legacyData, autoBackup: false))
    }

    func testParseDailyNavSnapshotsAcceptsNestedArraysAndSnakeCase() throws {
        let rows: [[String: Any]] = [[
            "date": "2027-01-01",
            "invest_market_value": 12.5,
            "invest_cost": 8.0,
            "invest_unrealized_gain": 4.5,
            "domestic_value": 0.0,
            "overseas_value": 12.5,
            "strategies": [[
                "group_id": "growth",
                "group_name": "成长策略",
                "market_value": 12.5,
                "cost": 8.0,
            ]],
            "holdings_baseline": [[
                "asset_key": "DEMO-A",
                "quantity": 2.0,
                "cost_basis": 8.0,
                "currency": "USD",
                "pool": "overseas",
                "strategy_group_id": "growth",
                "strategy_group_name": "成长策略",
            ]],
        ]]
        let parsed = AssetOnlyJSONCodec.parseDailyNavSnapshots(rows)
        XCTAssertEqual(parsed, [DailyNavSnapshot(
            date: "2027-01-01",
            investMarketValue: 12.5,
            investCost: 8,
            investUnrealizedGain: 4.5,
            domesticValue: 0,
            overseasValue: 12.5,
            strategies: [DailyStrategySnapshot(
                groupId: "growth", groupName: "成长策略", marketValue: 12.5, cost: 8)],
            holdingsBaseline: [DailyHoldingBaseline(
                assetKey: "DEMO-A", quantity: 2, costBasis: 8, currency: "USD",
                pool: "overseas", strategyGroupId: "growth", strategyGroupName: "成长策略")])])
    }
}
