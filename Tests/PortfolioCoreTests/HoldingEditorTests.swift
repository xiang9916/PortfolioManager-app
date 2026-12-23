import XCTest
@testable import PortfolioCore

/// `HoldingEditor`：草稿写入与脏判定（以前写在 App 层，无法单测）。
final class HoldingEditorTests: XCTestCase {

    func testSeedFromRowsIsNotDirty() {
        var editor = HoldingEditor()
        editor.seed([row("A", quantity: 10, cost: 100, currency: "USD")])
        XCTAssertEqual(editor.drafts["A"], HoldingDraft(name: "name-A", quantity: 10, costBasis: 100, currency: "USD"))
        XCTAssertFalse(editor.isDirty(against: [row("A", quantity: 10, cost: 100, currency: "USD")]))
    }

    func testSetNameMarksDirtyAndTrimmedSameNameIsClean() {
        var editor = HoldingEditor()
        let rows = [row("A", name: "虚构资产A", quantity: 10, cost: 100, currency: "USD")]
        editor.seed(rows)
        XCTAssertEqual(editor.draft("A").name, "虚构资产A")

        editor.setName("A", " 虚构资产A \n")
        XCTAssertFalse(editor.isDirty(key: "A", against: rows), "名称首尾空白不算改动")
        XCTAssertFalse(editor.isDirty(against: rows))

        editor.setName("A", "虚构资产B")
        XCTAssertEqual(editor.draft("A").name, "虚构资产B")
        XCTAssertTrue(editor.isDirty(key: "A", against: rows))
        XCTAssertTrue(editor.isDirty(against: rows))

        editor.setName("A", "虚构资产A")
        XCTAssertFalse(editor.isDirty(key: "A", against: rows))
        XCTAssertTrue(editor.dirtyKeys(against: rows).isEmpty)
    }

    func testSingleKeyDirtyAndDirtyKeysTrackOnlyChangedAssets() {
        var editor = HoldingEditor()
        let rows = [
            row("A", name: "虚构甲", quantity: 10, cost: 100, currency: "USD"),
            row("B", name: "虚构乙", quantity: 20, cost: 200, currency: "HKD"),
        ]
        editor.seed(rows)
        XCTAssertFalse(editor.isDirty(key: "A", against: rows))
        XCTAssertFalse(editor.isDirty(key: "B", against: rows))

        editor.setQuantity("A", 11)
        XCTAssertTrue(editor.isDirty(key: "A", against: rows))
        XCTAssertFalse(editor.isDirty(key: "B", against: rows))
        XCTAssertEqual(editor.dirtyKeys(against: rows), ["A"])

        editor.setCostBasis("B", 201)
        editor.setCurrency("B", "USD")
        XCTAssertEqual(editor.dirtyKeys(against: rows), ["A", "B"])

        editor.setQuantity("A", 10)
        XCTAssertFalse(editor.isDirty(key: "A", against: rows))
        XCTAssertEqual(editor.dirtyKeys(against: rows), ["B"])
        XCTAssertFalse(editor.isDirty(key: "GHOST", against: rows), "不存在的行不计脏")
        XCTAssertTrue(editor.isDirty(against: rows))
    }

    func testResetRestoresOnlyOneAssetDraftToCurrentRowValues() {
        var editor = HoldingEditor()
        let rows = [
            row("A", name: "虚构甲", quantity: 10, cost: 100, currency: "USD"),
            row("B", name: "虚构乙", quantity: 20, cost: 200, currency: "HKD"),
        ]
        editor.seed(rows)
        editor.setName("A", "虚构甲-改")
        editor.setQuantity("A", 99)
        editor.setCostBasis("A", 88)
        editor.setCurrency("A", "CNY")
        editor.setName("B", "虚构乙-改")

        editor.reset("A", against: rows[0])
        XCTAssertEqual(editor.draft("A"), HoldingDraft(name: "虚构甲", quantity: 10, costBasis: 100, currency: "USD"))
        XCTAssertFalse(editor.isDirty(key: "A", against: rows))
        XCTAssertTrue(editor.isDirty(key: "B", against: rows), "其余标的草稿保持未保存状态")
        XCTAssertEqual(editor.draft("B").name, "虚构乙-改")
        XCTAssertEqual(editor.dirtyKeys(against: rows), ["B"])
    }

    func testQuantityChangeMarksDirty() {
        var editor = HoldingEditor()
        let rows = [row("A", quantity: 10, cost: 100, currency: "USD")]
        editor.seed(rows)
        editor.setQuantity("A", 11)
        XCTAssertTrue(editor.isDirty(against: rows))
    }

    func testCostChangeMarksDirty() {
        var editor = HoldingEditor()
        let rows = [row("A", quantity: 10, cost: 100, currency: "USD")]
        editor.seed(rows)
        editor.setCostBasis("A", 101)
        XCTAssertTrue(editor.isDirty(against: rows))
    }

    func testCurrencyChangeAndRevert() {
        var editor = HoldingEditor()
        let rows = [row("A", quantity: 10, cost: 100, currency: "USD")]
        editor.seed(rows)
        editor.setCurrency("A", "HKD")
        XCTAssertTrue(editor.isDirty(against: rows))
        editor.setCurrency("A", "USD")
        XCTAssertFalse(editor.isDirty(against: rows), "改回原值后不再算脏")
    }

    func testDraftForMissingRowIsIgnored() {
        var editor = HoldingEditor()
        let rows = [row("A", quantity: 10, cost: 100, currency: "USD")]
        editor.seed(rows)
        editor.setQuantity("GHOST", 5)
        XCTAssertFalse(editor.isDirty(against: rows), "行已不存在的草稿不计")
    }

    func testSettingOnUnknownKeyCreatesDefaultDraft() {
        var editor = HoldingEditor()
        editor.setQuantity("NEW", 3)
        XCTAssertEqual(editor.draft("NEW"), HoldingDraft(quantity: 3, costBasis: 0, currency: "CNY"))
        XCTAssertEqual(editor.draft("MISSING"), HoldingDraft())
    }

    private func row(_ key: String, name: String? = nil, quantity: Double, cost: Double,
                     currency: String) -> AssetPerspectiveRow {
        AssetPerspectiveRow(assetKey: key, name: name ?? "name-" + key, assetClass: "us_equity",
                            market: .us, pool: .overseas, currency: currency,
                            value: 1, valueCny: 1, costCny: cost, unrealizedPnl: 0,
                            returnRate: 0, quantity: quantity, costBasis: cost, weight: 0,
                            latestPrice: nil, latestDate: nil, sortOrder: 0, dividend: nil)
    }
}
