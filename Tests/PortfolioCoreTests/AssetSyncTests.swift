import XCTest
@testable import PortfolioCore

/// Schema v12 备份 + 资产专用同步（ADR 0015 / 0016）测试。所有标的/数字均为虚构 fixture。
final class AssetSyncTests: XCTestCase {
    private var tmpDir: URL!

    override func setUpWithError() throws {
        tmpDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pm-sync-tests-" + UUID().uuidString)
        try FileManager.default.createDirectory(at: tmpDir, withIntermediateDirectories: true)
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: tmpDir)
    }

    private func makeDB(_ name: String = "test.db") throws -> Database {
        try Database(path: tmpDir.appendingPathComponent(name).path)
    }

    private func populateSource(_ db: Database) throws {
        try db.upsertStrategyGroup(StrategyGroup(id: "growth", name: "成长策略", icon: "chart"))
        try db.upsertAssets([
            Asset(key: "DEMO-A", name: "虚构标的 A", ticker: "DEMOA",
                  assetClass: "fiction", pool: .overseas, currency: "USD",
                  source: "fixture", feeRate: 0.001, sortOrder: 1,
                  strategyGroupId: "growth"),
            Asset(key: "DEMO-B", name: "虚构标的 B", ticker: "DEMOB",
                  assetClass: "fiction", pool: .domestic, currency: "CNY",
                  source: "fixture", sortOrder: 2),
        ])
        try db.upsertHoldings([
            Holding(assetKey: "DEMO-A", quantity: 10, costBasis: 50,
                    currency: "USD", asOfDate: "2026-03-31"),
            Holding(assetKey: "DEMO-B", quantity: 5, costBasis: 20,
                    currency: "CNY", asOfDate: "2026-03-31"),
        ])
        try db.upsertFxRates([FxRate(currency: "USD", rateToCny: 7, asOfDate: "2026-03-31",
                                    source: "fixture")])
        try db.upsertQuotes([
            Quote(symbol: "DEMO-A", price: 10, currency: "USD",
                  date: "2026-03-31", source: "fixture"),
            Quote(symbol: "DEMO-B", price: 8, currency: "CNY",
                  date: "2026-03-31", source: "fixture"),
        ])
        try db.replaceDividends(
            assetKey: "DEMO-A",
            records: [DividendRecord(assetKey: "DEMO-A", exDate: "2025-01-15",
                                     amount: 0.25, currency: "USD", source: "fixture")],
            meta: DividendFetchMeta(assetKey: "DEMO-A", status: .ok,
                                    source: "fixture", fetchedAt: "2026-01-01 00:00:00"))
        try db.replaceDividends(
            assetKey: "DEMO-B", records: [],
            meta: DividendFetchMeta(assetKey: "DEMO-B", status: .unavailable,
                                    source: "fixture", fetchedAt: "2026-01-01 00:00:00"))
    }

    private func rootObject(_ data: Data) throws -> [String: Any] {
        try XCTUnwrap(try JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    func testExportJSONIsV12WithStrategyGroupsAndDailyNavSnapshots() throws {
        let src = try makeDB("export-full.db")
        try populateSource(src)
        let url = tmpDir.appendingPathComponent("full.json")
        try BackupManager(db: src, backupDir: tmpDir).exportJSON(to: url)
        let root = try rootObject(try Data(contentsOf: url))
        XCTAssertEqual(root["schema_version"] as? Int, 12)
        let groupRows = try XCTUnwrap(root["strategy_groups"] as? [[String: Any]])
        XCTAssertEqual(Set(groupRows.compactMap { $0["id"] as? String }), ["growth", "default"])
        let assetRows = try XCTUnwrap(root["assets"] as? [[String: Any]])
        let a = try XCTUnwrap(assetRows.first { ($0["key"] as? String) == "DEMO-A" })
        XCTAssertEqual(a["strategy_group_id"] as? String, "growth")
        let b = try XCTUnwrap(assetRows.first { ($0["key"] as? String) == "DEMO-B" })
        XCTAssertEqual(b["strategy_group_id"] as? String, "default")

        // clearAssets 恢复：自定义分组与默认分组都被保留/导入，资产分组不丢。
        let dst = try makeDB("restore-full.db")
        try dst.upsertStrategyGroup(StrategyGroup(id: "local-only", name: "本机旧分组"))
        try BackupManager(db: dst, backupDir: tmpDir)
            .importJSON(from: url, clearAssets: true, clearFinancials: true)
        XCTAssertEqual(try dst.fetchStrategyGroups().map(\.id).sorted(), ["default", "growth"])
        let assets = try dst.fetchAssets()
        XCTAssertEqual(assets.map(\.key).sorted(), ["DEMO-A", "DEMO-B"])
        XCTAssertEqual(assets.first { $0.key == "DEMO-A" }?.strategyGroupId, "growth")
        XCTAssertEqual(assets.first { $0.key == "DEMO-B" }?.strategyGroupId, "default")
    }

    func testImportLegacyV10JSONFallsBackToDefaultGroup() throws {
        let fixture = tmpDir.appendingPathComponent("v10.json")
        try """
        {
          "schema_version": 10,
          "assets": [
            {"key":"DEMO-A","name":"虚构标的 A","ticker":"DEMOA","pool":"overseas",
             "currency":"USD","sort_order":1}
          ],
          "holdings": [
            {"asset_key":"DEMO-A","quantity":10,"cost_basis":50,
             "currency":"USD","as_of_date":"2026-03-31"}
          ]
        }
        """.write(to: fixture, atomically: true, encoding: .utf8)

        let db = try makeDB("v10-import.db")
        try BackupManager(db: db, backupDir: tmpDir).importJSON(from: fixture)
        XCTAssertEqual(try db.fetchAssets().first?.strategyGroupId, "default")
        let groups = try db.fetchStrategyGroups()
        XCTAssertEqual(groups.map(\.id), ["default"])
        XCTAssertTrue(groups.first?.isDefault ?? false)
        XCTAssertEqual(try db.fetchHoldings().count, 1)
    }

    func testExportAssetOnlyHasSevenTablesAndMetadataOnly() throws {
        let src = try makeDB("asset-only-export.db")
        try populateSource(src)
        try src.upsertQuarterlyReports([QuarterlyReport(periodEnd: "2026-03-31", marketValue: 100)])
        try src.upsertIncomeSummaries([IncomeSummary(period: .quarter, periodEnd: "2026-03-31",
                                                       dividends: 5, realizedPnl: 2)])
        try src.insertSnapshot(Snapshot(date: "2026-03-31", totalValue: 100,
                                        domesticValue: 40, overseasValue: 60))
        let bm = BackupManager(db: src, backupDir: tmpDir)
        let data = try bm.exportAssetOnlyJSON()
        let root = try rootObject(data)
        XCTAssertEqual(Set(root.keys), [
            "schema_version", "exported_at", "device_name", "strategy_groups",
            "assets", "holdings", "quotes", "fx_rates", "dividends", "dividend_fetch_meta",
            "daily_nav_snapshots"
        ])
        XCTAssertEqual(root["schema_version"] as? Int, 12)
        XCTAssertFalse(try XCTUnwrap(root["exported_at"] as? String).isEmpty)
        XCTAssertFalse(try XCTUnwrap(root["device_name"] as? String).isEmpty)
        let assetRows = try XCTUnwrap(root["assets"] as? [[String: Any]])
        XCTAssertEqual(assetRows.first { ($0["key"] as? String) == "DEMO-A" }?["strategy_group_id"] as? String,
                       "growth")

        let preview = try bm.inspectAssetOnlyJSON(data)
        XCTAssertEqual(preview.deviceName, root["device_name"] as? String)
        XCTAssertEqual(preview.exportedAt, root["exported_at"] as? String)
        XCTAssertEqual(preview.assetCount, 2)
        XCTAssertEqual(preview.holdingCount, 2)
        XCTAssertEqual(preview.strategyGroupCount, 2)
    }

    func testImportAssetOnlyOverwritesSevenTablesAndPreservesFinancialTables() throws {
        let src = try makeDB("asset-sync-src.db")
        try populateSource(src)
        let srcBM = BackupManager(db: src, backupDir: tmpDir)
        let payload = try srcBM.exportAssetOnlyJSON()
        let preview = try srcBM.inspectAssetOnlyJSON(payload)
        XCTAssertEqual(preview.assetCount, 2)
        XCTAssertEqual(preview.holdingCount, 2)
        XCTAssertEqual(preview.strategyGroupCount, 2)

        // 目标库本机有旧资产 / 旧分组 + 必须保留的财务分析 / 快照。
        let dstDir = tmpDir.appendingPathComponent("dst-backups", isDirectory: true)
        try FileManager.default.createDirectory(at: dstDir, withIntermediateDirectories: true)
        let dst = try makeDB("asset-sync-dst.db")
        try dst.upsertStrategyGroup(StrategyGroup(id: "local-old", name: "旧分组"))
        try dst.upsertAssets([
            Asset(key: "OLD-A", name: "旧虚构标的", pool: .domestic, currency: "CNY",
                  strategyGroupId: "local-old")
        ])
        try dst.upsertHoldings([Holding(assetKey: "OLD-A", quantity: 1, costBasis: 1,
                                         currency: "CNY", asOfDate: "2026-01-01")])
        try dst.upsertQuotes([Quote(symbol: "OLD-A", price: 2, currency: "CNY",
                                   date: "2026-01-01", source: "fixture")])
        try dst.upsertFxRates([FxRate(currency: "USD", rateToCny: 1, asOfDate: "2026-01-01",
                                      source: "old")])
        try dst.upsertQuarterlyReports([
            QuarterlyReport(periodEnd: "2026-03-31", marketValue: 1000,
                            totalCost: 900, interestDomestic: 12)])
        try dst.upsertIncomeSummaries([
            IncomeSummary(period: .quarter, periodEnd: "2026-03-31",
                          dividends: 30, realizedPnl: 4, source: "local")])
        try dst.insertSnapshot(Snapshot(date: "2026-03-31", totalValue: 1000,
                                        domesticValue: 400, overseasValue: 600))

        let dstBM = BackupManager(db: dst, backupDir: dstDir)
        let summary = try dstBM.importAssetOnlyJSON(payload, autoBackup: true)
        XCTAssertEqual(summary.assetCount, 2)
        XCTAssertEqual(summary.holdingCount, 2)
        XCTAssertEqual(summary.strategyGroupCount, 2)
        XCTAssertEqual(summary.quoteCount, 2)
        XCTAssertEqual(summary.fxRateCount, 1)
        XCTAssertEqual(summary.dividendCount, 1)
        XCTAssertEqual(summary.dividendFetchMetaCount, 2)
        let backupPath = try XCTUnwrap(summary.backupPath)
        XCTAssertTrue(FileManager.default.fileExists(atPath: backupPath))
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: dstDir.path)
                       .filter { $0.hasSuffix(".db") }.count, 1)

        // 7 张投资资产表全量覆盖。
        XCTAssertEqual(try dst.fetchAssets().map(\.key).sorted(), ["DEMO-A", "DEMO-B"])
        XCTAssertEqual(try dst.fetchAssets().first { $0.key == "DEMO-A" }?.strategyGroupId, "growth")
        XCTAssertEqual(try dst.fetchStrategyGroups().map(\.id).sorted(), ["default", "growth"])
        XCTAssertEqual(try dst.fetchHoldings().count, 2)
        XCTAssertEqual(try dst.fetchLatestQuotes().keys.sorted(), ["DEMO-A", "DEMO-B"])
        XCTAssertEqual(try dst.fetchFxRates().count, 1)
        XCTAssertEqual(try dst.fetchFxRates().first?.rateToCny ?? 0, 7, accuracy: 1e-9)
        XCTAssertEqual(try dst.fetchDividends().count, 1)
        XCTAssertEqual(try dst.fetchDividends().first?.amount ?? 0, 0.25, accuracy: 1e-9)
        let metas = try dst.fetchDividendFetchMetas()
        XCTAssertEqual(metas["DEMO-A"]?.status, .ok)
        XCTAssertEqual(metas["DEMO-B"]?.status, .unavailable)

        // 财务分析 / 快照保持不动。
        let reports = try dst.fetchQuarterlyReports()
        XCTAssertEqual(reports.map(\.periodEnd), ["2026-03-31"])
        XCTAssertEqual(reports.first?.marketValue ?? 0, 1000, accuracy: 1e-9)
        XCTAssertEqual(reports.first?.interestDomestic ?? 0, 12, accuracy: 1e-9)
        let incomes = try dst.fetchIncomeSummaries()
        XCTAssertEqual(incomes.count, 1)
        XCTAssertEqual(incomes.first?.dividends ?? 0, 30, accuracy: 1e-9)
        let snapshots = try dst.fetchSnapshots()
        XCTAssertEqual(snapshots.count, 1)
        XCTAssertEqual(snapshots.first?.totalValue ?? 0, 1000, accuracy: 1e-9)

        // autoBackup == false 不再新建快照。
        let before = try FileManager.default.contentsOfDirectory(atPath: dstDir.path)
            .filter { $0.hasSuffix(".db") }.count
        let summary2 = try dstBM.importAssetOnlyJSON(payload, autoBackup: false)
        XCTAssertNil(summary2.backupPath)
        let after = try FileManager.default.contentsOfDirectory(atPath: dstDir.path)
            .filter { $0.hasSuffix(".db") }.count
        XCTAssertEqual(before, after)
    }

    func testInspectAssetOnlyJSONRejectsInvalidPayload() throws {
        let bm = BackupManager(db: try makeDB("invalid.db"), backupDir: tmpDir)
        XCTAssertThrowsError(try bm.inspectAssetOnlyJSON(Data("not-json".utf8)))
        XCTAssertThrowsError(try bm.inspectAssetOnlyJSON(Data("{}".utf8)))
        XCTAssertThrowsError(try bm.inspectAssetOnlyJSON(
            Data("{\"schema_version\":12,\"assets\":\"nope\"}".utf8)))
        XCTAssertThrowsError(try bm.importAssetOnlyJSON(Data("not-json".utf8), autoBackup: false))
    }
}
