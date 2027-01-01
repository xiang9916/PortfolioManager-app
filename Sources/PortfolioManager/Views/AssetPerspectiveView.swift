import SwiftUI
import AppKit
import UniformTypeIdentifiers
import PortfolioCore

/// 模块2：资产明细 — 单个资产状态 + 数据更新 + 标的增删 + 策略分组 + 实时搜索 + 草稿编辑与改名。
public struct AssetPerspectiveView: View {
    private enum ViewMode: String, CaseIterable, Identifiable {
        case byStrategy = "按策略分组"
        case byMarket = "按地区市场"
        case flat = "平铺展示"
        var id: String { rawValue }
    }

    @Bindable var store: AppStore
    @State private var selectedKey: String?
    @State private var searchText = ""
    @State private var showAddAsset = false
    @State private var showFxRates = false
    @State private var showGroupManager = false
    @State private var showStrategyAssign = false
    @State private var collapsedGroups: Set<String> = []
    @State private var draggingAssetKey: String?
    @State private var dropHoverTarget: String?
    @State private var dragMonitorToken: Any?
    @AppStorage("perspective.viewMode") private var viewMode: ViewMode = .byStrategy

    private var trimmedSearch: String {
        searchText.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private func matchesSearch(_ row: AssetPerspectiveRow) -> Bool {
        let q = trimmedSearch
        guard !q.isEmpty else { return true }
        return row.assetKey.localizedCaseInsensitiveContains(q)
            || row.name.localizedCaseInsensitiveContains(q)
    }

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

                // 实时搜索框（按标的代码 / 名称过滤）
                HStack(spacing: 6) {
                    Image(systemName: "magnifyingglass")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    TextField("搜索代码或名称…", text: $searchText)
                        .textFieldStyle(.plain)
                        .font(.callout)
                    if !searchText.isEmpty {
                        Button {
                            searchText = ""
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .font(.caption)
                                .foregroundStyle(.tertiary)
                        }
                        .buttonStyle(.plain)
                        .help("清空搜索")
                    }
                }
                .padding(.horizontal, 8)
                .padding(.vertical, 5)
                .background(.quaternary.opacity(0.45), in: RoundedRectangle(cornerRadius: 8))
                .padding(.horizontal, 10)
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
                        let rows = store.perspectives.filter(matchesSearch)
                        if rows.isEmpty && !trimmedSearch.isEmpty {
                            Text("没有匹配「\(trimmedSearch)」的标的")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        } else {
                            ForEach(rows) { row in
                                rowCell(row).tag(row.assetKey)
                                    .contextMenu { moveGroupMenu(for: row) }
                            }
                            .onMove { source, destination in
                                guard trimmedSearch.isEmpty else { return }
                                store.moveAsset(from: source, to: destination)
                            }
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
            .overlay(alignment: .top) {
                StatusOverlayView(store: store)
            }
        }
        .sheet(isPresented: $showAddAsset) { AddAssetSheet(store: store) }
        .sheet(isPresented: $showFxRates) { FxRatesSheet(store: store) }
        .sheet(isPresented: $showGroupManager) { StrategyGroupManagementSheet(store: store) }
        .sheet(isPresented: $showStrategyAssign) { StrategyAssignSheet(store: store) }
        .onAppear {
            consumePendingSelection()
            installDragMonitor()
        }
        .onDisappear { removeDragMonitor() }
        .onChange(of: store.pendingAssetSelection) { _, _ in consumePendingSelection() }
    }

    @ViewBuilder
    private var strategyGroupedList: some View {
        let searching = !trimmedSearch.isEmpty
        let visibleSummaries = store.strategyGroupSummaries.filter { summary in
            if searching {
                return summary.assets.contains(where: matchesSearch)
            }
            return !(summary.isDefault && summary.assetCount == 0)
        }
        if visibleSummaries.isEmpty && searching {
            Text("没有匹配「\(trimmedSearch)」的标的")
                .font(.caption)
                .foregroundStyle(.secondary)
        } else {
            ForEach(visibleSummaries) { summary in
                let filteredAssets = searching ? summary.assets.filter(matchesSearch) : summary.assets
                let isExpanded = Binding<Bool>(
                    get: { searching || !collapsedGroups.contains(summary.id) },
                    set: { expanded in
                        if expanded { collapsedGroups.remove(summary.id) }
                        else { collapsedGroups.insert(summary.id) }
                    }
                )
                Section {
                    if isExpanded.wrappedValue {
                        if filteredAssets.isEmpty {
                            emptyGroupPlaceholder(summary: summary, dropEnabled: !searching)
                        } else {
                            ForEach(filteredAssets) { row in
                                strategyRow(row, dropEnabled: !searching)
                            }
                        }
                    }
                } header: {
                    strategyGroupHeader(summary: summary,
                                        filteredCount: filteredAssets.count,
                                        isExpanded: isExpanded,
                                        dropEnabled: !searching)
                }
            }
            if !searching,
               let defaultSummary = store.strategyGroupSummaries.first(where: { $0.isDefault }),
               defaultSummary.assetCount == 0,
               draggingAssetKey != nil {
                emptyDefaultDropZone
            }
        }
    }

    private func rowDropToken(_ key: String) -> String { "row:\(key)" }
    private func headerDropToken(_ groupId: String) -> String { "group:\(groupId)" }
    private func placeholderDropToken(_ groupId: String) -> String { "placeholder:\(groupId)" }
    private let defaultZoneDropToken = "default-zone"

    private func hoverBinding(_ token: String) -> Binding<Bool> {
        Binding(
            get: { dropHoverTarget == token },
            set: { targeted in
                if targeted {
                    dropHoverTarget = token
                } else if dropHoverTarget == token {
                    dropHoverTarget = nil
                }
            }
        )
    }

    private func finishDrag() {
        draggingAssetKey = nil
        dropHoverTarget = nil
    }

    private func installDragMonitor() {
        guard dragMonitorToken == nil else { return }
        dragMonitorToken = NSEvent.addLocalMonitorForEvents(matching: [.leftMouseUp, .keyDown]) { event in
            if event.type == .leftMouseUp || (event.type == .keyDown && event.keyCode == 53) {
                Task { @MainActor in
                    finishDrag()
                }
            }
            return event
        }
    }

    private func removeDragMonitor() {
        if let token = dragMonitorToken {
            NSEvent.removeMonitor(token)
            dragMonitorToken = nil
        }
        finishDrag()
    }

    private func handleDrop(providers: [NSItemProvider],
                            targetGroupId: String,
                            targetAssetKey: String?) -> Bool {
        let fallbackKey = draggingAssetKey
        // 搜索过滤态下禁止拖放改序/改组，避免过滤视图中的位置与全量排序错位
        guard trimmedSearch.isEmpty else {
            finishDrag()
            return false
        }
        guard let provider = providers.first(where: { $0.canLoadObject(ofClass: NSString.self) }) else {
            finishDrag()
            return false
        }
        provider.loadObject(ofClass: NSString.self) { object, _ in
            let dropped = (object as? NSString).map { String($0) } ?? fallbackKey
            Task { @MainActor in
                if let dropped {
                    store.moveAssetToStrategyGroup(
                        assetKey: dropped,
                        targetGroupId: targetGroupId,
                        targetAssetKey: targetAssetKey)
                }
                finishDrag()
            }
        }
        return true
    }

    @ViewBuilder
    private func strategyRow(_ row: AssetPerspectiveRow, dropEnabled: Bool) -> some View {
        let token = rowDropToken(row.assetKey)
        let hovered = dropEnabled && dropHoverTarget == token
        let base = rowCell(row)
            .tag(row.assetKey)
            .contextMenu { moveGroupMenu(for: row) }
            .contentShape(Rectangle())
            .background(hovered ? Color.accentColor.opacity(0.12) : Color.clear)
            .overlay(alignment: .top) {
                if hovered {
                    Rectangle()
                        .fill(Color.accentColor)
                        .frame(height: 2)
                }
            }
        if dropEnabled {
            base
                .onDrag {
                    draggingAssetKey = row.assetKey
                    return NSItemProvider(object: row.assetKey as NSString)
                }
                .onDrop(of: [UTType.plainText], isTargeted: hoverBinding(token)) { providers in
                    handleDrop(providers: providers,
                               targetGroupId: row.strategyGroupId,
                               targetAssetKey: row.assetKey)
                }
        } else {
            base
        }
    }

    @ViewBuilder
    private func strategyGroupHeader(summary: StrategyGroupSummary,
                                     filteredCount: Int,
                                     isExpanded: Binding<Bool>,
                                     dropEnabled: Bool) -> some View {
        let token = headerDropToken(summary.id)
        let hovered = dropEnabled && dropHoverTarget == token
        let base = VStack(spacing: 0) {
            Button {
                isExpanded.wrappedValue.toggle()
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: StrategyGroupStyle.symbol(for: summary.icon))
                        .foregroundStyle(StrategyGroupStyle.color(for: summary.icon))
                        .font(.caption)
                    VStack(alignment: .leading, spacing: 1) {
                        Text("【\(summary.name)】（\(filteredCount)个资产）")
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
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(Rectangle())
        .padding(.vertical, 2)
        .background(hovered ? Color.accentColor.opacity(0.12) : Color.clear)
        .overlay(
            RoundedRectangle(cornerRadius: 6)
                .strokeBorder(hovered ? Color.accentColor : Color.clear, lineWidth: 1.5)
        )
        if dropEnabled {
            base
                .onDrop(of: [UTType.plainText], isTargeted: hoverBinding(token)) { providers in
                    handleDrop(providers: providers, targetGroupId: summary.id, targetAssetKey: nil)
                }
        } else {
            base
        }
    }

    @ViewBuilder
    private func emptyGroupPlaceholder(summary: StrategyGroupSummary,
                                       dropEnabled: Bool = true) -> some View {
        let token = placeholderDropToken(summary.id)
        let hovered = dropEnabled && dropHoverTarget == token
        let base = HStack(spacing: 6) {
            Image(systemName: "arrow.down.doc")
            Text("暂无标的，可拖动资产到此归组")
                .font(.caption)
        }
        .foregroundStyle(hovered ? Color.accentColor : .secondary)
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.vertical, 8)
        .padding(.horizontal, 6)
        .contentShape(Rectangle())
        .background(
            RoundedRectangle(cornerRadius: 6)
                .fill(Color.accentColor.opacity(hovered ? 0.14 : 0.0))
        )
        .overlay(
            RoundedRectangle(cornerRadius: 6)
                .strokeBorder(
                    hovered ? Color.accentColor : Color.secondary.opacity(0.35),
                    style: StrokeStyle(lineWidth: 1, dash: [4, 3])
                )
        )
        if dropEnabled {
            base
                .onDrop(of: [UTType.plainText], isTargeted: hoverBinding(token)) { providers in
                    handleDrop(providers: providers, targetGroupId: summary.id, targetAssetKey: nil)
                }
        } else {
            base
        }
    }

    private var emptyDefaultDropZone: some View {
        let hovered = dropHoverTarget == defaultZoneDropToken
        return HStack(spacing: 6) {
            Image(systemName: "tray.and.arrow.down")
            Text("拖到此处移入「默认分组」")
        }
        .font(.caption)
        .foregroundStyle(hovered ? Color.accentColor : .secondary)
        .frame(maxWidth: .infinity, minHeight: 36)
        .contentShape(Rectangle())
        .background(
            RoundedRectangle(cornerRadius: 8)
                .fill(Color.accentColor.opacity(hovered ? 0.18 : 0.05))
        )
        .overlay(
            RoundedRectangle(cornerRadius: 8)
                .strokeBorder(
                    hovered ? Color.accentColor : Color.secondary.opacity(0.5),
                    style: StrokeStyle(lineWidth: 1.5, dash: [5, 4])
                )
        )
        .padding(.vertical, 4)
        .onDrop(of: [UTType.plainText], isTargeted: hoverBinding(defaultZoneDropToken)) { providers in
            handleDrop(providers: providers,
                       targetGroupId: StrategyGroup.defaultId,
                       targetAssetKey: nil)
        }
    }

    @ViewBuilder
    private var marketGroupedList: some View {
        let filtered = store.perspectives.filter(matchesSearch)
        let grouped = Dictionary(grouping: filtered) { $0.market?.rawValue ?? "UNSET" }
        let orderedMarkets: [(key: String, label: String)] = [
            ("US", "美国 (US)"), ("HK", "香港 (HK)"), ("CN", "中国内地 (CN)"),
            ("JP", "日本 (JP)"), ("SG", "新加坡 (SG)"), ("UNSET", "未设置市场"),
        ]
        let totalVal = store.perspectives.reduce(0.0) { $0 + $1.valueCny }
        if filtered.isEmpty && !trimmedSearch.isEmpty {
            Text("没有匹配「\(trimmedSearch)」的标的")
                .font(.caption)
                .foregroundStyle(.secondary)
        } else {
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
        if store.perspectives.contains(where: { $0.assetKey == key }) {
            selectedKey = key
        }
        store.pendingAssetSelection = nil
    }

    private func rowCell(_ row: AssetPerspectiveRow) -> some View {
        let dirty = store.isAssetDirty(row.assetKey)
        let displayName = store.holdingDrafts[row.assetKey]?.name.trimmingCharacters(in: .whitespacesAndNewlines)
        let titleText = (displayName?.isEmpty == false ? displayName! : row.name)
        return HStack(spacing: 8) {
            Circle().fill(AssetClassStyle.color(row.assetClass)).frame(width: 9, height: 9)
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 5) {
                    Text(titleText)
                        .font(.body)
                        .lineLimit(1)
                    if dirty {
                        Circle()
                            .fill(.orange)
                            .frame(width: 7, height: 7)
                            .help("该标的有未保存的草稿修改")
                    }
                }
                Text(row.assetKey + " · " + AssetClassStyle.displayName(row.assetClass))
                    .font(.caption).foregroundStyle(.secondary)
                    .lineLimit(1)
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
        let isDirty = store.isAssetDirty(row.assetKey)
        let draftName = store.holdingDrafts[row.assetKey]?.name ?? row.name
        let isNameBlank = draftName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty

        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                HStack(spacing: 10) {
                    Circle().fill(AssetClassStyle.color(row.assetClass)).frame(width: 14, height: 14)
                    Text(isNameBlank ? row.name : draftName.trimmingCharacters(in: .whitespacesAndNewlines))
                        .font(.title2).fontWeight(.semibold)
                    if isDirty {
                        Text("未保存")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(.orange)
                            .padding(.horizontal, 7)
                            .padding(.vertical, 2)
                            .background(.orange.opacity(0.14), in: Capsule())
                    }
                    Spacer()
                    Button(role: .destructive) { confirmDelete = true } label: {
                        Label("删除标的", systemImage: "trash")
                    }
                }

                // 基本信息与估值卡片
                VStack(alignment: .leading, spacing: 2) {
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
                    .padding(.vertical, 4)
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
                }
                .padding(16)
                .background(.background.secondary, in: RoundedRectangle(cornerRadius: 14))
                .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(.primary.opacity(0.06), lineWidth: 0.75))

                // 股息卡片 (自动抓取, 只读)
                if let d = row.dividend {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("股息数据").font(.headline).padding(.bottom, 4)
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
                    .padding(16)
                    .background(.background.secondary, in: RoundedRectangle(cornerRadius: 14))
                    .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(.primary.opacity(0.06), lineWidth: 0.75))
                }

                // 编辑名称与持仓卡片（就地保存 / 还原仅作用于当前选中标的）
                VStack(alignment: .leading, spacing: 12) {
                    HStack {
                        Text("编辑名称与持仓").font(.headline)
                        if isDirty {
                            Circle().fill(.orange).frame(width: 7, height: 7)
                        }
                        Spacer()
                        Button("还原") {
                            store.resetAssetDraft(key: row.assetKey)
                        }
                        .disabled(!isDirty)
                        .help("仅还原当前标的的未保存草稿")

                        Button("保存") {
                            store.saveAssetDraft(key: row.assetKey)
                        }
                        .buttonStyle(.borderedProminent)
                        .disabled(!isDirty || isNameBlank)
                        .help("仅保存当前标的的名称与持仓修改")
                    }

                    Divider()

                    HStack {
                        Text("资产名称").foregroundStyle(.secondary)
                        Spacer()
                        TextField("输入资产名称", text: store.holdingNameBinding(row.assetKey))
                            .textFieldStyle(.roundedBorder)
                            .multilineTextAlignment(.trailing)
                            .frame(width: 220)
                    }
                    if isNameBlank {
                        Text("资产名称不能为空")
                            .font(.caption)
                            .foregroundStyle(.red)
                    }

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
                    Text("市值 = 份额 × 最后价，自动抓取计算，无需手填；此处「保存 / 还原」仅针对当前标的。")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                .padding(16)
                .background(.background.secondary, in: RoundedRectangle(cornerRadius: 14))
                .overlay(
                    RoundedRectangle(cornerRadius: 14)
                        .strokeBorder(isDirty ? Color.orange.opacity(0.45) : .primary.opacity(0.06), lineWidth: isDirty ? 1.0 : 0.75)
                )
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
                    .frame(width: 220, alignment: .trailing)
            } else {
                TextField("", value: value, format: .number)
                    .textFieldStyle(.roundedBorder)
                    .multilineTextAlignment(.trailing)
                    .monospacedDigit()
                    .frame(width: 220)
            }
        }
    }

    private func detailRow(_ label: String, _ value: String) -> some View {
        HStack { Text(label).foregroundStyle(.secondary); Spacer(); Text(value).monospacedDigit() }
        .padding(.vertical, 4)
    }

    // MARK: 股息 (只读, 自动抓取)

    private func marketText(_ m: AssetMarket?) -> String {
        m?.displayLabel ?? "未设置（按币种回退）"
    }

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
