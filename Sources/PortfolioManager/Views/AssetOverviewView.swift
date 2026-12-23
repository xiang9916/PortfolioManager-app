import SwiftUI
import Charts
import PortfolioCore

/// 模块1：资产总览 — 总市值/总成本 + 当前资产大类/策略配置 + 历史财务表现 + 可视化交互图表。
public struct AssetOverviewView: View {
    private enum AllocationDimension: String, CaseIterable, Identifiable {
        case assetClass = "按资产大类"
        case strategyGroup = "按策略分组"
        var id: String { rawValue }
    }

    private struct AllocationDisplayItem: Identifiable {
        let id: String
        let title: String
        let value: Double
        let weight: Double
        let color: Color
    }

    private struct HoveredPerformanceReading {
        let dateString: String
        let date: Date
        let portfolioValue: Double
        let benchmarkValue: Double?

        var portfolioReturn: Double { portfolioValue - 1.0 }
        var benchmarkReturn: Double? { benchmarkValue.map { $0 - 1.0 } }
        var excessReturn: Double? {
            guard let br = benchmarkReturn else { return nil }
            return portfolioReturn - br
        }
    }

    @Bindable var store: AppStore
    @AppStorage("overview.allocationDimension") private var allocationDimension: AllocationDimension = .assetClass
    @State private var hoveredAllocationId: String?
    @State private var hoveredPerformanceDate: String?

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                if let alloc = store.allocation {
                    summaryCards(alloc)
                }
                if let alloc = store.allocation, !alloc.slices.isEmpty {
                    allocationSection(alloc)
                }
                if !store.performancePoints.isEmpty {
                    performanceSection()
                }
                DailyNavHistorySection(store: store)
            }
            .padding()
        }
        .navigationTitle("资产总览")
        .toolbar {
            GlobalToolbarContent(store: store)
        }
        .overlay(alignment: .top) {
            StatusOverlayView(store: store)
        }
    }

    // MARK: summary cards

    private func summaryCards(_ alloc: AllocationSnapshot) -> some View {
        let s = store.performanceSummary
        let div = store.dividendSummary
        let dividendTotal = div?.totalNetCny ?? 0
        let dividendYield = alloc.totalValue > 0 ? dividendTotal / alloc.totalValue : 0
        let coverage = (div?.coveredCount ?? 0).description + "/" + (div?.assetCount ?? store.perspectives.count).description
        let totalHelp = """
        总市值 = Σ 各持仓「市值（份额 × 最后价）折人民币」。
        总成本 = Σ 各持仓在资产明细中手工录入的「成本」折人民币；两者同口径，可直接相减看未实现资本利得。
        口径：成本 × 持仓币种汇率；缺汇率的币种按 1:1 估算（与总市值同一处理方式）。
        总市值最后价：行情快照 → 真实现价（基金为单位净值）→ 总回报收盘（会标注）。
        """
        let domesticHelp = """
        境内池 = 市场为中国内地（A股 / 境内基金）的持仓，「市值 / 成本」均折人民币。
        池归属由标的的「市场」派生（见资产明细的「市场」行），不再手工选择。
        """
        let overseasHelp = """
        境外池 = 市场为美国 / 香港 / 日本 / 新加坡的持仓，「市值 / 成本」均折人民币。
        池归属由标的的「市场」派生（见资产明细的「市场」行），不再手工选择。
        """
        let dividendHelp = """
        全资产股息 = Σ 各资产「今年预计股息（折人民币，税后）」。
        口径：按除息日归入自然年；今年预计每股股息 = max(0, 2×去年每股股息 − 前年每股股息)；
        再 × 份额 × 汇率 × (1 − 股息税率)。美股 10% / 港股 28% / A股 0%。
        数据源 Yahoo + 天天基金，逐年窗口抓取。
        覆盖 \(coverage) 个资产（「—」= 数据源无覆盖或抓取失败，按 0 计入）。
        更新：\(div?.fetchedAt ?? "尚未抓取")
        """
        let yieldHelp = """
        全资产股息率 = 全资产股息 ÷ 总市值。
        分母与顶部「总市值」一致，分子分母同口径。
        覆盖 \(coverage) 个资产；未覆盖的资产按 0 计入，会低估该比率。
        """
        return VStack(alignment: .leading, spacing: 14) {
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 14), count: 4),
                      spacing: 14) {
                metricCard("总市值", money(alloc.totalValue), "chart.pie.fill", .blue,
                           secondary: money(alloc.totalCost), help: totalHelp)
                metricCard("境内", money(alloc.domesticValue), "house.fill", .teal,
                           secondary: money(alloc.domesticCost), help: domesticHelp)
                metricCard("境外", money(alloc.overseasValue), "globe", .indigo,
                           secondary: money(alloc.overseasCost), help: overseasHelp)
                metricCard("全资产股息", money2(dividendTotal), "banknote", .mint, help: dividendHelp)
                metricCard("近3年收益", perf(s?.totalReturn), "chart.line.uptrend.xyaxis",
                           (s?.totalReturn ?? 0) >= 0 ? .green : .red)
                metricCard("年化波动", perf(s?.annualizedVolatility), "waveform.path.ecg", .orange)
                metricCard("最大回撤", perf(s?.maxDrawdown), "arrow.down.right", .purple)
                metricCard("全资产股息率", pct(dividendYield), "percent", .pink, help: yieldHelp)
            }
            if !store.valuationWarnings.isEmpty {
                valuationWarningLine
            }
        }
    }

    private var valuationWarningLine: some View {
        let warnings = store.valuationWarnings
        let head = warnings.prefix(2).map(\.message).joined(separator: "；")
        let suffix = warnings.count > 2 ? "，等 \(warnings.count) 项" : ""
        return Label(head + suffix, systemImage: "exclamationmark.triangle")
            .font(.caption)
            .foregroundStyle(.secondary)
            .help(warnings.map(\.message).joined(separator: "\n"))
    }

    private func perf(_ v: Double?) -> String {
        guard let v else { return "—" }
        return pct(v)
    }

    @ViewBuilder
    private func metricCard(_ title: String, _ value: String, _ icon: String, _ color: Color,
                            secondary: String? = nil, help: String? = nil) -> some View {
        let card = VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .center, spacing: 6) {
                Label(title, systemImage: icon)
                    .font(.caption.weight(.medium))
                    .foregroundStyle(.secondary)
                Spacer(minLength: 4)
                if help != nil {
                    Image(systemName: "info.circle")
                        .font(.caption2)
                        .foregroundStyle(.tertiary)
                }
            }
            Group {
                if let secondary {
                    Text(value) + Text(" / ").font(.body).foregroundStyle(.tertiary)
                        + Text(secondary).font(.body).foregroundStyle(.secondary)
                } else {
                    Text(value)
                }
            }
            .font(.title2).fontWeight(.semibold).monospacedDigit()
            .lineLimit(1)
            .minimumScaleFactor(0.65)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(
            LinearGradient(
                colors: [color.opacity(0.14), color.opacity(0.07)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            ),
            in: RoundedRectangle(cornerRadius: 14)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 14)
                .strokeBorder(color.opacity(0.18), lineWidth: 0.75)
        )
        if let help {
            card.help(Text(help))
        } else {
            card
        }
    }

    // MARK: allocation

    private func allocationItems(_ alloc: AllocationSnapshot) -> [AllocationDisplayItem] {
        if allocationDimension == .assetClass {
            return alloc.slices.map { slice in
                AllocationDisplayItem(
                    id: "class:\(slice.assetClass)",
                    title: AssetClassStyle.displayName(slice.assetClass),
                    value: slice.value,
                    weight: slice.weight,
                    color: AssetClassStyle.color(slice.assetClass)
                )
            }
        } else {
            let visibleGroups = store.strategyGroupSummaries.filter { !($0.isDefault && $0.assetCount == 0) && $0.marketValue > 0 }
            let strategyPalette: [Color] = [.indigo, .blue, .purple, .teal, .orange, .pink, .green, .cyan]
            return visibleGroups.enumerated().map { idx, grp in
                AllocationDisplayItem(
                    id: "group:\(grp.id)",
                    title: "\(grp.name)（\(grp.assetCount)）",
                    value: grp.marketValue,
                    weight: grp.weight,
                    color: strategyPalette[idx % strategyPalette.count]
                )
            }
        }
    }

    private func allocationSection(_ alloc: AllocationSnapshot) -> some View {
        let items = allocationItems(alloc)
        let activeItem = items.first { $0.id == hoveredAllocationId }
        return HStack(alignment: .center, spacing: 28) {
            if store.hideNumbers {
                PrivacyPlaceholder().frame(width: 260, height: 260)
            } else {
                ZStack {
                    Chart(items) { item in
                        let isSelected = hoveredAllocationId == item.id
                        let isDimmed = hoveredAllocationId != nil && !isSelected
                        SectorMark(
                            angle: .value("占比", item.weight),
                            innerRadius: .ratio(0.62),
                            outerRadius: isSelected ? .inset(0) : .inset(5),
                            angularInset: 1.8
                        )
                        .cornerRadius(4)
                        .foregroundStyle(item.color.opacity(isDimmed ? 0.32 : 1.0))
                    }
                    .frame(width: 260, height: 260)
                    .animation(.easeOut(duration: 0.16), value: hoveredAllocationId)
                    .overlay {
                        GeometryReader { geo in
                            Color.clear
                                .contentShape(Rectangle())
                                .onContinuousHover { phase in
                                    switch phase {
                                    case .active(let pt):
                                        hoveredAllocationId = hitAllocationId(at: pt, size: geo.size, items: items)
                                    case .ended:
                                        hoveredAllocationId = nil
                                    }
                                }
                        }
                    }

                    // 环形图中心读数：悬停时显示当前扇区详情，未悬停时显示总市值。
                    VStack(spacing: 3) {
                        if let active = activeItem {
                            Text(active.title)
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                                .frame(maxWidth: 120)
                            Text(pct(active.weight))
                                .font(.title3.weight(.bold))
                                .monospacedDigit()
                                .foregroundStyle(active.color)
                            Text(money(active.value))
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(.secondary)
                        } else {
                            Text("总市值")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            Text(money(alloc.totalValue))
                                .font(.headline.weight(.bold))
                                .monospacedDigit()
                                .lineLimit(1)
                                .minimumScaleFactor(0.75)
                                .frame(maxWidth: 130)
                        }
                    }
                    .allowsHitTesting(false)
                }
                .frame(width: 260, height: 260)
            }

            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Text(allocationDimension == .assetClass ? "资产大类配置" : "策略分组配置").font(.headline)
                    Spacer()
                    Picker("", selection: $allocationDimension) {
                        ForEach(AllocationDimension.allCases) { dim in
                            Text(dim.rawValue).tag(dim)
                        }
                    }
                    .pickerStyle(.segmented)
                    .labelsHidden()
                    .frame(width: 190)
                    .onChange(of: allocationDimension) { _, _ in
                        hoveredAllocationId = nil
                    }
                }
                .padding(.bottom, 4)

                ForEach(items) { item in
                    let isSelected = hoveredAllocationId == item.id
                    let isDimmed = hoveredAllocationId != nil && !isSelected
                    HStack(spacing: 8) {
                        Circle()
                            .fill(item.color)
                            .frame(width: isSelected ? 11 : 9, height: isSelected ? 11 : 9)
                        Text(item.title)
                            .font(.subheadline)
                            .fontWeight(isSelected ? .semibold : .regular)
                            .lineLimit(1)
                        Spacer()
                        Text(money(item.value))
                            .font(.subheadline)
                            .monospacedDigit()
                        Text(pct(item.weight))
                            .font(.subheadline)
                            .foregroundStyle(isSelected ? .primary : .secondary)
                            .monospacedDigit()
                            .frame(width: 64, alignment: .trailing)
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(
                        RoundedRectangle(cornerRadius: 8)
                            .fill(isSelected ? item.color.opacity(0.14) : Color.clear)
                    )
                    .opacity(isDimmed ? 0.55 : 1.0)
                    .contentShape(Rectangle())
                    .onHover { hovering in
                        hoveredAllocationId = hovering ? item.id : (hoveredAllocationId == item.id ? nil : hoveredAllocationId)
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(18)
        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(.primary.opacity(0.06), lineWidth: 0.75))
    }

    private func hitAllocationId(at point: CGPoint, size: CGSize, items: [AllocationDisplayItem]) -> String? {
        let total = items.reduce(0.0) { $0 + $1.weight }
        guard total > 0 else { return nil }
        let cx = size.width / 2
        let cy = size.height / 2
        let dx = point.x - cx
        let dy = point.y - cy
        let r = hypot(dx, dy)
        let outerR = min(size.width, size.height) / 2
        let innerR = outerR * 0.58
        guard r >= innerR && r <= outerR else { return nil }
        // SwiftUI SectorMark 从 12 点钟方向顺时针绘制。
        var angle = atan2(dx, -dy)
        if angle < 0 { angle += 2 * .pi }
        let target = angle / (2 * .pi) * total
        var acc = 0.0
        for item in items {
            acc += item.weight
            if target <= acc { return item.id }
        }
        return items.last?.id
    }

    // MARK: performance

    private func performanceSection() -> some View {
        let reading = currentHoveredPerformanceReading()
        return VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .center, spacing: 12) {
                HStack(spacing: 5) {
                    Text("模拟历史财务表现（加权净值，近3年）").font(.headline).lineLimit(1)
                    Image(systemName: "info.circle")
                        .font(.caption)
                        .foregroundStyle(.tertiary)
                }
                .help("口径：以当前持仓市值权重，将各标的累计净值在近3年窗口内归一为1.0后加权合成；不含汇率、不含历史调仓。基金用累计净值（含分红再投），股票用收盘价。基准=沪深300+标普500按当前境内/境外池占比加权（与优化器一致）。")
                Spacer(minLength: 0)
                if !store.hideNumbers {
                    performanceLegend
                }
            }

            if !store.hideNumbers {
                if let reading {
                    performanceReadingBar(reading)
                } else {
                    Text("将鼠标悬停在曲线上查看每日组合、基准与超额读数")
                        .font(.caption)
                        .foregroundStyle(.tertiary)
                        .frame(height: 24, alignment: .leading)
                }
            }

            if store.hideNumbers {
                PrivacyPlaceholder().frame(height: 260)
            } else {
                performanceChart(hovered: reading)
            }
        }
        .padding(18)
        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(.primary.opacity(0.06), lineWidth: 0.75))
    }

    private func performanceReadingBar(_ r: HoveredPerformanceReading) -> some View {
        HStack(spacing: 14) {
            Text(r.dateString)
                .font(.caption.weight(.semibold))
                .monospacedDigit()
                .foregroundStyle(.primary)
            HStack(spacing: 4) {
                Circle().fill(Self.portfolioColor).frame(width: 7, height: 7)
                Text("组合 \(String(format: "%.3f", r.portfolioValue)) (\(DisplayFormat.pct(r.portfolioReturn, signed: true)))")
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(.primary)
            }
            if let bv = r.benchmarkValue, let br = r.benchmarkReturn {
                HStack(spacing: 4) {
                    Circle().fill(Self.benchmarkColor).frame(width: 7, height: 7)
                    Text("基准 \(String(format: "%.3f", bv)) (\(DisplayFormat.pct(br, signed: true)))")
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.secondary)
                }
            }
            if let excess = r.excessReturn {
                Text("超额 \(DisplayFormat.pct(excess, signed: true))")
                    .font(.caption.weight(.semibold).monospacedDigit())
                    .foregroundStyle(excess >= 0 ? .green : .red)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 4)
        .frame(height: 24)
        .background(.quaternary.opacity(0.45), in: RoundedRectangle(cornerRadius: 7))
    }

    private func currentHoveredPerformanceReading() -> HoveredPerformanceReading? {
        guard let key = hoveredPerformanceDate,
              let p = store.performancePoints.first(where: { $0.date == key }) else {
            return nil
        }
        let benchByDate = Dictionary(uniqueKeysWithValues: store.benchmarkPoints.map { ($0.date, $0.value) })
        let benchVal = benchByDate[key] ?? nearestBenchmarkValue(for: p.date)
        return HoveredPerformanceReading(
            dateString: p.date,
            date: AssetClassStyle.parseDate(p.date),
            portfolioValue: p.value,
            benchmarkValue: benchVal
        )
    }

    private func nearestBenchmarkValue(for dateStr: String) -> Double? {
        // 基准和组合交易日偶尔错开一天时，取不晚于该日最近的一条基准净值。
        store.benchmarkPoints.last(where: { $0.date <= dateStr })?.value
    }

    // MARK: 图例
    private static let portfolioColor: Color = .blue
    private static let benchmarkColor: Color = .green

    private var performanceLegend: some View {
        HStack(spacing: 12) {
            HStack(spacing: 4) {
                Rectangle().fill(Self.portfolioColor).frame(width: 12, height: 3)
                Text("组合").font(.caption).foregroundStyle(.secondary)
            }
            HStack(spacing: 4) {
                HStack(spacing: 2) {
                    Rectangle().fill(Self.benchmarkColor).frame(width: 5, height: 3)
                    Rectangle().fill(Self.benchmarkColor).frame(width: 5, height: 3)
                }
                Text("基准").font(.caption).foregroundStyle(.secondary)
            }
        }
        .fixedSize()
    }

    private func performanceChart(hovered: HoveredPerformanceReading?) -> some View {
        let pts = store.performancePoints.chartPoints(series: "组合")
        let benchPts = store.benchmarkPoints.chartPoints(series: "基准")
        let allValues = (store.performancePoints + store.benchmarkPoints).map { $0.value }
        let lo = (allValues.min() ?? 1.0) - 0.03
        let hi = (allValues.max() ?? 1.0) + 0.03
        return Chart {
            ForEach(pts) { p in
                LineMark(x: .value("日期", p.date), y: .value("净值", p.value))
                    .foregroundStyle(by: .value("系列", "组合"))
                    .lineStyle(StrokeStyle(lineWidth: 1.9))
            }
            ForEach(benchPts) { p in
                LineMark(x: .value("日期", p.date), y: .value("净值", p.value))
                    .foregroundStyle(by: .value("系列", "基准"))
                    .lineStyle(StrokeStyle(lineWidth: 1.5, dash: [4, 3]))
            }
            if let h = hovered {
                RuleMark(x: .value("日期", h.date))
                    .foregroundStyle(.secondary.opacity(0.45))
                    .lineStyle(StrokeStyle(lineWidth: 1, dash: [3, 3]))
                PointMark(x: .value("日期", h.date), y: .value("净值", h.portfolioValue))
                    .foregroundStyle(Self.portfolioColor)
                    .symbolSize(52)
                if let bv = h.benchmarkValue {
                    PointMark(x: .value("日期", h.date), y: .value("净值", bv))
                        .foregroundStyle(Self.benchmarkColor)
                        .symbolSize(44)
                }
            }
        }
        .chartForegroundStyleScale(["组合": Self.portfolioColor, "基准": Self.benchmarkColor])
        .chartYScale(domain: lo...hi)
        .chartYAxis {
            AxisMarks { _ in
                AxisValueLabel()
            }
        }
        .chartLegend(.hidden)
        .chartOverlay { proxy in
            GeometryReader { geo in
                Rectangle()
                    .fill(.clear)
                    .contentShape(Rectangle())
                    .onContinuousHover { phase in
                        switch phase {
                        case .active(let location):
                            guard let plotFrame = proxy.plotFrame else { return }
                            let origin = geo[plotFrame].origin
                            let relX = location.x - origin.x
                            guard relX >= 0, relX <= geo[plotFrame].width,
                                  let date: Date = proxy.value(atX: relX) else {
                                hoveredPerformanceDate = nil
                                return
                            }
                            if let nearest = pts.min(by: { abs($0.date.timeIntervalSince(date)) < abs($1.date.timeIntervalSince(date)) }) {
                                hoveredPerformanceDate = String(nearest.id.dropFirst("组合:".count))
                            }
                        case .ended:
                            hoveredPerformanceDate = nil
                        }
                    }
            }
        }
        .frame(height: 260)
    }

    // MARK: formatting

    private func money(_ v: Double) -> String {
        store.hideNumbers ? PrivacyStyle.masked : "¥" + DisplayFormat.money(v)
    }
    private func money2(_ v: Double) -> String {
        store.hideNumbers ? PrivacyStyle.masked : "¥" + DisplayFormat.money(v, decimals: 2)
    }
    private func pct(_ v: Double) -> String {
        store.hideNumbers ? PrivacyStyle.masked : DisplayFormat.pct(v)
    }
}
