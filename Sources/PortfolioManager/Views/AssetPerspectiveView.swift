import SwiftUI
import PortfolioCore

/// 模块2：资产明细 — 单个资产状态 + 数据更新 + 标的增删 + 策略分组。
public struct AssetPerspectiveView: View {
    private enum ViewMode: String, CaseIterable, Identifiable {
        case byStrategy = "按策略分组"
        case byMarket = "按地区市场"
        case flat = "平铺展示"
        var id: String { rawValue }
    }

    @Bindable var store: AppStore
    @State private var selectedKey: String?
    @State private var showAddAsset = false
    @State private var showFxRates = false
    @State private var showGroupManager = false
    @State private var showStrategyAssign = false
    @State private var collapsedGroups: Set<String> = []
    @AppStorage("perspective.viewMode") private var viewMode: ViewMode = .byStrategy

    public var body: some View {
        NavigationSplitView {
            VStack(spacing: 0) {
                Picker("", selection: $viewMode) {
                    ForEach(ViewMode.allCases) { mode in
                        Text(mode.rawValue).tag(mode)
                    }
                }
                .pickerStyle(.segmented)
                .labelsHidden()
                .padding(.horizontal, 10)
                .padding(.top, 8)
                .padding(.bottom, 6)

                if viewMode == .byStrategy {
                    HStack {
                        Button { showGroupManager = true } label: {
                            Label("分组管理", systemImage: "slider.horizontal.3")
                                .font(.caption)
                        }
                        .buttonStyle(.borderless)
                        Spacer()
                        Button { showStrategyAssign = true } label: {
                            Label("策略配置", systemImage: "gearshape")
                                .font(.caption)
                        }
                        .buttonStyle(.borderless)
                    }
                    .padding(.horizontal, 12)
                    .padding(.bottom, 6)
                    Divider()
                }

                List(selection: $selectedKey) {
                    switch viewMode {
                    case .byStrategy:
                        strategyGroupedList
                    case .byMarket:
                        marketGroupedList
                    case .flat:
                        ForEach(store.perspectives) { row in
                            rowCell(row).tag(row.assetKey)
                                .contextMenu { moveGroupMenu(for: row) }
                        }
                        .onMove { source, destination in
                            store.moveAsset(from: source, to: destination)
                        }
                    }
                }
            }
            .navigationTitle("资产明细")
            .help("列表行可直接拖动调整顺序，排序自动保存")
        } detail: {
            Group {
                if let key = selectedKey, let row = store.perspectives.first(where: { $0.assetKey == key }) {
                    AssetDetailView(row: row, store: store)
                } else {
                    ContentUnavailableView("选择一项资产", systemImage: "list.bullet.rectangle")
                }
            }
            // 右上角: 模块专属按钮 ｜ 全局按钮.
            // 工具栏挂在 detail 上 (而不是侧边栏 List), 这样左上角只留侧边栏按钮.
            .toolbar {
                ToolbarItemGroup(placement: .primaryAction) {
                    Button { showAddAsset = true } label: { Label("添加标的", systemImage: "plus") }
                        .help("新增一个标的")
                    Button { showFxRates = true } label: { Label("汇率", systemImage: "dollarsign.arrow.circlepath") }
                        .help("查看 / 编辑各币种兑人民币汇率")
                    ToolbarDivider()
                }
                GlobalToolbarContent(store: store)
            }
        }
        .sheet(isPresented: $showAddAsset) { AddAssetSheet(store: store) }
        .sheet(isPresented: $showFxRates) { FxRatesSheet(store: store) }
        .sheet(isPresented: $showGroupManager) { StrategyGroupManagementSheet(store: store) }
        .sheet(isPresented: $showStrategyAssign) { StrategyAssignSheet(store: store) }
        // 「特别关注」的小图点击 → 选中对应标的（一次性意图，消费后清空）。
        .onAppear { consumePendingSelection() }
        .onChange(of: store.pendingAssetSelection) { _, _ in consumePendingSelection() }
    }

    @ViewBuilder
    private var strategyGroupedList: some View {
        let visibleSummaries = store.strategyGroupSummaries.filter { !($0.isDefault && $0.assetCount == 0) }
        ForEach(visibleSummaries) { summary in
            let isExpanded = Binding<Bool>(
                get: { !collapsedGroups.contains(summary.id) },
                set: { expanded in
                    if expanded { collapsedGroups.remove(summary.id) }
                    else { collapsedGroups.insert(summary.id) }
                }
            )
            Section {
                if isExpanded.wrappedValue {
                    if summary.assets.isEmpty {
                        Text("暂无标的，可在「策略配置」或右键标的移入")
                            .font(.caption)
                            .foregroundStyle(.tertiary)
                    } else {
                        ForEach(summary.assets) { row in
                            rowCell(row).tag(row.assetKey)
                                .contextMenu { moveGroupMenu(for: row) }
                        }
                        .onMove { source, destination in
                            store.moveAssetsInGroup(groupId: summary.id, from: source, to: destination)
                        }
                    }
                }
            } header: {
                Button {
                    isExpanded.wrappedValue.toggle()
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: StrategyGroupStyle.symbol(for: summary.icon))
                            .foregroundStyle(StrategyGroupStyle.color(for: summary.icon))
                            .font(.caption)
                        VStack(alignment: .leading, spacing: 1) {
                            Text("【\(summary.name)】（\(summary.assetCount)个资产）")
                                .font(.caption).fontWeight(.semibold)
                                .foregroundStyle(.primary)
                            Text(store.hideNumbers
                                 ? "市值 \(PrivacyStyle.masked) · 占比 \(PrivacyStyle.masked)"
                                 : "市值 ¥\(money(summary.marketValue)) · 占比 \(pct(summary.weight))")
                                .font(.caption2).monospacedDigit()
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        Image(systemName: isExpanded.wrappedValue ? "chevron.down" : "chevron.right")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
    }

    @ViewBuilder
    private var marketGroupedList: some View {
        let grouped = Dictionary(grouping: store.perspectives) { $0.market?.rawValue ?? "UNSET" }
        let orderedMarkets: [(key: String, label: String)] = [
            ("US", "美国 (US)"), ("HK", "香港 (HK)"), ("CN", "中国内地 (CN)"),
            ("JP", "日本 (JP)"), ("SG", "新加坡 (SG)"), ("UNSET", "未设置市场"),
        ]
        let totalVal = store.perspectives.reduce(0.0) { $0 + $1.valueCny }
        ForEach(orderedMarkets, id: \.key) { item in
            if let rows = grouped[item.key], !rows.isEmpty {
                let sumVal = rows.reduce(0.0) { $0 + $1.valueCny }
                let share = totalVal > 0 ? sumVal / totalVal : 0
                Section {
                    ForEach(rows) { row in
                        rowCell(row).tag(row.assetKey)
                            .contextMenu { moveGroupMenu(for: row) }
                    }
                } header: {
                    HStack {
                        Text("\(item.label)（\(rows.count)）")
                            .font(.caption).fontWeight(.semibold)
                        Spacer()
                        Text(store.hideNumbers ? PrivacyStyle.masked : "¥\(money(sumVal)) · \(pct(share))")
                            .font(.caption2).monospacedDigit()
                            .foregroundStyle(.secondary)
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func moveGroupMenu(for row: AssetPerspectiveRow) -> some View {
        Menu("移动到策略分组") {
            ForEach(store.strategyGroups) { grp in
                Button {
                    store.assignAssetsToStrategyGroup(assetKeys: [row.assetKey], groupId: grp.id)
                } label: {
                    if grp.id == row.strategyGroupId {
                        Label(grp.name, systemImage: "checkmark")
                    } else {
                        Text(grp.name)
                    }
                }
            }
        }
    }

    private func consumePendingSelection() {
        guard let key = store.pendingAssetSelection else { return }
        // 标的可能已被删除：仍清空意图，但不改当前选中，避免选中一个不存在的行。
        if store.perspectives.contains(where: { $0.assetKey == key }) {
            selectedKey = key
        }
        store.pendingAssetSelection = nil
    }

    private func rowCell(_ row: AssetPerspectiveRow) -> some View {
        HStack {
            Circle().fill(AssetClassStyle.color(row.assetClass)).frame(width: 10, height: 10)
            VStack(alignment: .leading, spacing: 2) {
                Text(row.name).font(.body)
                Text(row.assetKey + " · " + AssetClassStyle.displayName(row.assetClass))
                    .font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            VStack(alignment: .trailing, spacing: 2) {
                Text(store.hideNumbers ? PrivacyStyle.masked : CurrencyStyle.symbol(row.currency) + money(row.value))
                    .font(.subheadline).monospacedDigit()
                Text(store.hideNumbers ? PrivacyStyle.masked : pct(row.weight))
                    .font(.caption).foregroundStyle(.secondary)
            }
        }
        .padding(.vertical, 2)
    }

    private func money(_ v: Double) -> String {
        DisplayFormat.money(v)
    }
    private func pct(_ v: Double) -> String { DisplayFormat.pct(v) }
}

/// Per-asset detail (模块2).
public struct AssetDetailView: View {
    let row: AssetPerspectiveRow
    @Bindable var store: AppStore
    @State private var confirmDelete = false

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                HStack {
                    Circle().fill(AssetClassStyle.color(row.assetClass)).frame(width: 16, height: 16)
                    Text(row.name).font(.title2).fontWeight(.semibold)
                    Spacer()
                    Button(role: .destructive) { confirmDelete = true } label: {
                        Label("删除标的", systemImage: "trash")
                    }
                }
                detailRow("标的代码", row.assetKey)
                detailRow("资产类别", AssetClassStyle.displayName(row.assetClass))
                HStack {
                    Text("策略分组").foregroundStyle(.secondary)
                    Spacer()
                    Picker("", selection: Binding(
                        get: { row.strategyGroupId },
                        set: { store.assignAssetsToStrategyGroup(assetKeys: [row.assetKey], groupId: $0) }
                    )) {
                        ForEach(store.strategyGroups) { grp in
                            Text(grp.name).tag(grp.id)
                        }
                    }
                    .labelsHidden()
                    .frame(width: 180)
                }
                detailRow("市场", marketText(row.market))
                    .help(Text("市场是闭集（US/HK/CN/JP/SG），从标的代码推断或由你指定；「池」由它派生：中国内地 → 境内，其余 → 境外。"))
                detailRow("池", AssetClassStyle.poolName(row.pool))
                detailRow("币种", row.currency)
                detailRow("权重", store.hideNumbers ? PrivacyStyle.masked : pct(row.weight))
                if let p = row.latestPrice {
                    detailRow("最后价", store.hideNumbers ? PrivacyStyle.masked : String(format: "%.4f", p))
                }
                if let d = row.latestDate { detailRow("最后日期", d) }
                detailRow("市值 (" + row.currency + ")",
                          store.hideNumbers ? PrivacyStyle.masked : CurrencyStyle.symbol(row.currency) + money(row.value))
                detailRow("市值 (折人民币)", store.hideNumbers ? PrivacyStyle.masked : money(row.valueCny) + " ¥")
                detailRow("成本 (折人民币)", store.hideNumbers ? PrivacyStyle.masked : money(row.costCny) + " ¥")
                pnlRow("未实现资本利得", row.unrealizedPnl)
                detailRow("收益率", store.hideNumbers ? PrivacyStyle.masked : pct(row.returnRate))

                // 股息 (自动抓取, 不可手改): 四个指定字段 + 对照/依据行.
                if let d = row.dividend {
                    Divider()
                    dividendCurrencyRow(
                        "前年股息", amount: d.prevPrevTotal, d: d,
                        help: "\(d.yearPrevPrev) 年按除息日归入的每股股息合计 × 份额（\(d.currency)，税前）。")
                    dividendCurrencyRow(
                        "去年股息", amount: d.prevTotal, d: d,
                        help: "\(d.yearPrev) 年按除息日归入的每股股息合计 × 份额（\(d.currency)，税前）。")
                    dividendCurrencyRow(
                        "今年预计股息 (" + d.currency + ")", amount: d.estimatedTotal, d: d,
                        help: "= max(0, 2×去年每股股息 − 前年每股股息) × 份额（\(d.currency)，税前）；负值按 0 计。")
                    dividendCnyRow(
                        "今年预计股息 (折人民币)", value: d.estimatedTotalCny, d: d,
                        help: "= 今年预计股息（\(d.currency)，税前）× 汇率 × (1 − 股息税率)。")
                    dividendCnyRow(
                        "今年已发生股息 (折人民币)", value: d.actualYtdCny, d: d,
                        help: "\(d.yearCurrent) 年已除息的股息合计 × 份额 × 汇率 × (1 − 股息税率)，用于对照「今年预计」的偏差。")
                    detailRow("去年每股股息 (\(d.yearPrev), \(d.currency))", perShareText(d.perSharePrev, d: d))
                    detailRow("前年每股股息 (\(d.yearPrevPrev), \(d.currency))", perShareText(d.perSharePrevPrev, d: d))
                    detailRow("股息数据来源", dividendSourceText(d))
                }

                GroupBox("编辑持仓（改完点右下角「保存」）") {
                    VStack(alignment: .leading, spacing: 12) {
                        HStack {
                            Text("币种").foregroundStyle(.secondary)
                            Spacer()
                            Picker("", selection: store.holdingCurrencyBinding(row.assetKey)) {
                                ForEach(AppStore.currencyOptions, id: \.self) { c in
                                    Text(c).tag(c)
                                }
                            }
                            .labelsHidden().frame(width: 120)
                        }
                        let ccy = store.holdingDrafts[row.assetKey]?.currency ?? row.currency
                        editableField("份额 / 数量", store.holdingBinding(row.assetKey, \.quantity))
                        editableField("成本 (" + ccy + ")", store.holdingBinding(row.assetKey, \.costBasis))
                        Text("市值 = 份额 × 最后价，自动抓取计算，无需手填").font(.caption).foregroundStyle(.secondary)
                    }
                    .padding(6)
                }
            }
            .padding()
        }
        .navigationTitle(row.name)
        .confirmationDialog("删除 \(row.name)？", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("删除标的", role: .destructive) { store.deleteAsset(key: row.assetKey) }
            Button("取消", role: .cancel) {}
        } message: {
            Text("将同时删除该标的的持仓、价格历史与财务报表，不可恢复。")
        }
    }

    private func editableField(_ label: String, _ value: Binding<Double>) -> some View {
        HStack {
            Text(label).foregroundStyle(.secondary)
            Spacer()
            if store.hideNumbers {
                Text(PrivacyStyle.masked)
                    .monospacedDigit()
                    .foregroundStyle(.secondary)
                    .frame(width: 200, alignment: .trailing)
            } else {
                TextField("", value: value, format: .number)
                    .textFieldStyle(.roundedBorder)
                    .multilineTextAlignment(.trailing)
                    .monospacedDigit()
                    .frame(width: 200)
            }
        }
    }

    private func detailRow(_ label: String, _ value: String) -> some View {
        HStack { Text(label).foregroundStyle(.secondary); Spacer(); Text(value).monospacedDigit() }
        .padding(.vertical, 4)
    }

    // MARK: 股息 (只读, 自动抓取)

    /// 市场行 — nil = 未设置且从代码推断不出，池随即回退到币种口径。
    private func marketText(_ m: AssetMarket?) -> String {
        m?.displayLabel ?? "未设置（按币种回退）"
    }

    /// 原币金额行 — nil (数据源无覆盖 / 抓取失败) 显示「—」.
    private func dividendCurrencyRow(_ label: String, amount: Double?,
                                     d: AssetDividend, help: String) -> some View {
        let text: String
        if let amount {
            text = store.hideNumbers ? PrivacyStyle.masked
                                     : CurrencyStyle.symbol(d.currency) + amount2(amount)
        } else {
            text = "—"
        }
        return detailRow(label, text).help(Text(help))
    }

    /// 折人民币金额行 — 缺汇率时明确显示「缺汇率」而不是静默按 1.0 折算.
    private func dividendCnyRow(_ label: String, value: Double?,
                                d: AssetDividend, help: String) -> some View {
        let text: String
        if let value {
            text = store.hideNumbers ? PrivacyStyle.masked : amount2(value) + " ¥"
        } else if d.fxMissing {
            text = "缺汇率"
        } else {
            text = "—"
        }
        return detailRow(label, text).help(Text(help))
    }

    private func perShareText(_ v: Double, d: AssetDividend) -> String {
        guard d.status == .ok else { return "—" }
        if store.hideNumbers { return PrivacyStyle.masked }
        return CurrencyStyle.symbol(d.currency) + String(format: "%.4f", v)
    }

    private func dividendSourceText(_ d: AssetDividend) -> String {
        switch d.status {
        case .ok:
            var s = (d.source ?? "未知来源") + " · " + (d.fetchedAt ?? "—")
            s += " · 税率 " + DividendTax.label(d.taxRate)
            if d.fxMissing { s += " · 缺汇率" }
            return s
        case .unavailable:
            return "数据源无该标的历史（按 — 计, 汇总按 0）"
        case .failed:
            return "抓取失败（按 — 计, 汇总按 0）"
        }
    }

    private func amount2(_ v: Double) -> String {
        DisplayFormat.money(v, decimals: 2)
    }
    private func money(_ v: Double) -> String {
        DisplayFormat.money(v)
    }
    private func signedMoney(_ v: Double) -> String {
        (v >= 0 ? "+" : "-") + money(abs(v))
    }
    private func pct(_ v: Double) -> String { DisplayFormat.pct(v) }

    private func pnlRow(_ label: String, _ v: Double) -> some View {
        HStack {
            Text(label).foregroundStyle(.secondary)
            Spacer()
            if store.hideNumbers {
                Text(PrivacyStyle.masked).monospacedDigit().foregroundStyle(.secondary)
            } else {
                Text(signedMoney(v) + " ¥").monospacedDigit()
                    .foregroundStyle(v >= 0 ? .green : .red)
            }
        }
        .padding(.vertical, 4)
    }
}