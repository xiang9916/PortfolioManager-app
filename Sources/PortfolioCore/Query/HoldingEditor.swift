import Foundation

/// 资产明细的「编辑持仓」草稿集：唯一改动来源，视图只经 store 的 binding 写入。
///
/// 抽成 Core 的纯结构体（无 SwiftUI、无 I/O）：脏判定与字段规范以前写在
/// `AppStore.hasUnsavedChanges` 里，只能在真机上肉眼验证（ADR 0011）。
public struct HoldingEditor: Sendable {

    public private(set) var drafts: [String: HoldingDraft]

    public init(drafts: [String: HoldingDraft] = [:]) {
        self.drafts = drafts
    }

    /// 用当前行重建草稿（`loadAll()` 时调用）。
    public mutating func seed(_ rows: [AssetPerspectiveRow]) {
        drafts = Dictionary(uniqueKeysWithValues: rows.map {
            ($0.assetKey, HoldingDraft(name: $0.name,
                                       quantity: $0.quantity,
                                       costBasis: $0.costBasis,
                                       currency: $0.currency))
        })
    }

    public func draft(_ key: String) -> HoldingDraft {
        drafts[key] ?? HoldingDraft()
    }

    /// 原样恢复草稿（拖动排序后 `loadAll()` 会重播种，不能把未保存的编辑冲掉）。
    public mutating func restore(_ drafts: [String: HoldingDraft]) {
        self.drafts = drafts
    }

    public mutating func setQuantity(_ key: String, _ value: Double) {
        updateDraft(key) { $0.quantity = value }
    }

    public mutating func setName(_ key: String, _ value: String) {
        updateDraft(key) { $0.name = value }
    }

    public mutating func setCostBasis(_ key: String, _ value: Double) {
        updateDraft(key) { $0.costBasis = value }
    }

    public mutating func setCurrency(_ key: String, _ value: String) {
        updateDraft(key) { $0.currency = value }
    }

    private mutating func updateDraft(_ key: String, _ mutate: (inout HoldingDraft) -> Void) {
        var draft = self.draft(key)
        mutate(&draft)
        drafts[key] = draft
    }

    /// 单只标的是否有未保存的修改：名称（忽略首尾空白）与持仓字段逐项比较。
    /// 行已不存在时不计脏。
    public func isDirty(key: String, against rows: [AssetPerspectiveRow]) -> Bool {
        guard let row = rows.first(where: { $0.assetKey == key }) else { return false }
        return differs(draft(key), from: row)
    }

    /// 所有仍有未保存修改的标的 key；行已不存在的草稿不计。
    public func dirtyKeys(against rows: [AssetPerspectiveRow]) -> Set<String> {
        let byKey = Dictionary(uniqueKeysWithValues: rows.map { ($0.assetKey, $0) })
        return Set(drafts.compactMap { key, draft in
            guard let row = byKey[key], differs(draft, from: row) else { return nil }
            return key
        })
    }

    /// 是否有未保存的修改：以当前行逐字段比较，行已不存在的草稿不计。
    public func isDirty(against rows: [AssetPerspectiveRow]) -> Bool {
        !dirtyKeys(against: rows).isEmpty
    }

    /// 将单只标的草稿还原为当前行的值（名称 / 份额 / 成本 / 币种）。
    public mutating func reset(_ key: String, against row: AssetPerspectiveRow) {
        drafts[key] = HoldingDraft(name: row.name,
                                   quantity: row.quantity,
                                   costBasis: row.costBasis,
                                   currency: row.currency)
    }

    private func differs(_ draft: HoldingDraft, from row: AssetPerspectiveRow) -> Bool {
        draft.name.trimmingCharacters(in: .whitespacesAndNewlines) != row.name
            || draft.quantity != row.quantity
            || draft.costBasis != row.costBasis
            || draft.currency != row.currency
    }
}
