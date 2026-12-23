import XCTest
@testable import PortfolioCore

/// `Database.updateAssetName` 只更新指定 key 的资产名称，其它字段与标的保持不变。
final class DatabaseAssetNameTests: XCTestCase {
    private var tmpDir: URL!

    override func setUpWithError() throws {
        tmpDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pm-asset-name-tests-" + UUID().uuidString)
        try FileManager.default.createDirectory(at: tmpDir, withIntermediateDirectories: true)
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: tmpDir)
    }

    func testUpdateAssetNamePersistsOnlyMatchingAsset() throws {
        let db = try Database(path: tmpDir.appendingPathComponent("assets.db").path)
        let a = Asset(key: "DEMO-A", name: "虚构旧名A", ticker: "DEMOA", pool: .domestic,
                      currency: "CNY", source: "fixture", sortOrder: 1)
        let b = Asset(key: "DEMO-B", name: "虚构旧名B", ticker: "DEMOB", pool: .overseas,
                      currency: "USD", source: "fixture", sortOrder: 2)
        try db.upsertAssets([a, b])

        try db.updateAssetName(key: "DEMO-A", name: "虚构新名A")

        let rows = try db.fetchAssets()
        XCTAssertEqual(rows.first { $0.key == "DEMO-A" }?.name, "虚构新名A")
        XCTAssertEqual(rows.first { $0.key == "DEMO-B" }?.name, "虚构旧名B")
        XCTAssertEqual(rows.first { $0.key == "DEMO-A" }?.ticker, "DEMOA")
        XCTAssertEqual(rows.first { $0.key == "DEMO-A" }?.sortOrder, 1)
        XCTAssertEqual(try db.fetchAssets().count, 2)
    }

    func testUpdateAssetNameIsIdempotentAndMissingKeyIsNoOp() throws {
        let db = try Database(path: tmpDir.appendingPathComponent("assets-idempotent.db").path)
        try db.upsertAssets([Asset(key: "DEMO-A", name: "虚构旧名", pool: .domestic)])

        try db.updateAssetName(key: "DEMO-A", name: "虚构新名")
        try db.updateAssetName(key: "DEMO-A", name: "虚构新名")
        try db.updateAssetName(key: "MISSING", name: "虚构不存在")

        let rows = try db.fetchAssets()
        XCTAssertEqual(rows.count, 1)
        XCTAssertEqual(rows.first?.key, "DEMO-A")
        XCTAssertEqual(rows.first?.name, "虚构新名")
    }
}
