import SwiftUI
import Charts
import PortfolioCore

/// 模块1：资产总览 — 总市值/总成本 + 当前资产大类配置 + 历史财务表现 + 可视化图表。
public struct AssetOverviewView: View {
    private enum AllocationDimension: String, CaseIterable, Identifiable {
        case assetClass = "按资产大类"
        case strategyGroup = "按策略分组"
        var id: String { rawValue }
    }

    @Bindable var store: AppStore
    @AppStorage("overview.allocationDimension") private var allocationDimension: AllocationDimension = .assetClass

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                // Summary cards
                if let alloc = store.allocation {
                    summaryCards(alloc)
                }
                // Allocation donut + legend
                if let alloc = store.allocation, !alloc.slices.isEmpty {
                    allocationSection(alloc)
                }
                // Historical performance line chart
                if !store.performancePoints.isEmpty {
                    performanceSection()
                }
            }
            .padding()
        }
        .navigationTitle("资产总览")
        // 右上角只有全局按钮（更新行情 / 隐藏数字 / 导出备份 / 导入备份）。
        .toolbar {
            GlobalToolbarContent(store: store)
        }
        .overlay(alignment: .top) {
            if let msg = store.statusMessage {
                Text(msg)
                    .font(.caption)
                    .padding(.horizontal, 12).padding(.vertical, 6)
                    .background(.ultraThinMaterial, in: Capsule())
                    .padding(.top, 8)
                    // 状态提示 3 秒后自动消失 (Q9)：消息换了就重开计时，避免旧提示常驻挡住卡片上沿。
                    .task(id: msg) {
                        try? await Task.sleep(for: .seconds(3))
                        if store.statusMessage == msg { store.statusMessage = nil }
                    }
            }
        }
    }

    // MARK: summary cards

    private func summaryCards(_ alloc: AllocationSnapshot) -> some View {
        let s = store.performanceSummary
        let div = store.dividendSummary
        let dividendTotal = div?.totalNetCny ?? 0
        // 全资产股息率 = 全资产股息 ÷ 总市值 (分母与顶部「总市值」同值 → 分子分母同口径).
        let dividendYield = alloc.totalValue > 0 ? dividendTotal / alloc.totalValue : 0
        let coverage = (div?.coveredCount ?? 0).description + "/" + (div?.assetCount ?? store.perspectives.count).description
        // 「市值 / 成本」三张卡的口径说明。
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
        return VStack(alignment: .leading, spacing: 16) {
            // 4 列 2 行: 总市值/境内/境外/全资产股息 · 近三年收益/年化波动/最大回撤/全资产股息率
            // 前三张卡的第二个数字是「成本」，用次要色区分 (Q22=A)；字号靠 minimumScaleFactor
            // 自适应，窄窗口不截断、宽窗口不缩水 (Q23)。
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 16), count: 4),
                      spacing: 16) {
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

    /// 估值兜底（缺价 / 缺汇率 / 币种不一致）的可见出口：前两条 + 计数，完整列表在 tooltip。
    private var valuationWarningLine: some View {
        let warnings = store.valuationWarnings
        let head = warnings.prefix(2).map(\.message).joined(separator: "；")
        let suffix = warnings.count > 2 ? "，等 \(warnings.count) 项" : ""
        return Label(head + suffix, systemImage: "exclamationmark.triangle")
            .font(.caption)
            .foregroundStyle(.secondary)
            .help(warnings.map(\.message).joined(separator: "\n"))
    }

    /// 绩效卡缺数据时显示「—」, 保持 4×2 网格形状稳定.
    private func perf(_ v: Double?) -> String {
        guard let v else { return "—" }
        return pct(v)
    }

    @ViewBuilder
    private func metricCard(_ title: String, _ value: String, _ icon: String, _ color: Color,
                            secondary: String? = nil, help: String? = nil) -> some View {
        let card = VStack(alignment: .leading, spacing: 6) {
            Label(title, systemImage: icon).font(.caption).foregroundStyle(.secondary)
            Group {
                if let secondary {
                    // 次要段刻意用小一号字体（.body）：这样主数字在最小窗口下也**不会**被
                    // minimumScaleFactor 缩小，三张「市值 / 成本」卡的主数字与另外五张单数字卡
                    // 逐像素同大（离线渲染核对过 205pt 卡宽）。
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
        .padding()
        .background(color.opacity(0.12), in: RoundedRectangle(cornerRadius: 12))
        if let help {
            card.help(Text(help))
        } else {
            card
        }
    }

    // MARK: allocation

    private func allocationSection(_ alloc: AllocationSnapshot) -> some View {
        let visibleGroups = store.strategyGroupSummaries.filter { !($0.isDefault && $0.assetCount == 0) && $0.marketValue > 0 }
        let strategyPalette: [Color] = [.indigo, .blue, .purple, .teal, .orange, .pink, .green, .cyan]
        return HStack(alignment: .top, spacing: 24) {
            // Donut
            if store.hideNumbers {
                PrivacyPlaceholder().frame(width: 260, height: 260)
            } else if allocationDimension == .assetClass {
                Chart(alloc.slices) { slice in
                    SectorMark(
                        angle: .value("占比", slice.weight),
                        innerRadius: .ratio(0.62),
                        angularInset: 1.5
                    )
                    .cornerRadius(3)
                    .foregroundStyle(AssetClassStyle.color(slice.assetClass))
                }
                .frame(width: 260, height: 260)
            } else {
                Chart(Array(visibleGroups.enumerated()), id: \.element.id) { idx, grp in
                    SectorMark(
                        angle: .value("占比", grp.weight),
                        innerRadius: .ratio(0.62),
                        angularInset: 1.5
                    )
                    .cornerRadius(3)
                    .foregroundStyle(strategyPalette[idx % strategyPalette.count])
                }
                .frame(width: 260, height: 260)
            }

            // Legend + values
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
                }
                if allocationDimension == .assetClass {
                    ForEach(alloc.slices) { slice in
                        HStack(spacing: 8) {
                            Circle().fill(AssetClassStyle.color(slice.assetClass)).frame(width: 10, height: 10)
                            Text(AssetClassStyle.displayName(slice.assetClass)).font(.subheadline)
                            Spacer()
                            Text(money(slice.value)).font(.subheadline).monospacedDigit()
                            Text(pct(slice.weight)).font(.subheadline).foregroundStyle(.secondary).monospacedDigit()
                                .frame(width: 64, alignment: .trailing)
                        }
                    }
                } else {
                    ForEach(Array(visibleGroups.enumerated()), id: \.element.id) { idx, grp in
                        HStack(spacing: 8) {
                            Circle().fill(strategyPalette[idx % strategyPalette.count]).frame(width: 10, height: 10)
                            Text("\(grp.name)（\(grp.assetCount)）").font(.subheadline)
                            Spacer()
                            Text(money(grp.marketValue)).font(.subheadline).monospacedDigit()
                            Text(pct(grp.weight)).font(.subheadline).foregroundStyle(.secondary).monospacedDigit()
                                .frame(width: 64, alignment: .trailing)
                        }
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding()
        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 12))
    }

    // MARK: performance

    private func performanceSection() -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .center, spacing: 12) {
                Text("模拟历史财务表现（加权净值，近3年）").font(.headline).lineLimit(1)
                    .help("口径：以当前持仓市值权重，将各标的累计净值在近3年窗口内归一为1.0后加权合成；不含汇率、不含历史调仓。基金用累计净值（含分红再投），股票用收盘价。基准=沪深300+标普500按当前境内/境外池占比加权（与优化器一致）。")
                Spacer(minLength: 0)
                // 图例移出绘图区、落在标题行右侧: 结构上不可能再压住折线.
                // (此前是 .overlay(alignment: .topTrailing) 钉在绘图区右上角, 上行曲线末端必被盖住.)
                if !store.hideNumbers {
                    performanceLegend
                }
            }
            if store.hideNumbers {
                PrivacyPlaceholder().frame(height: 260)
            } else {
                performanceChart
            }
        }
        .padding()
        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 12))
    }

    // MARK: 图例
    // 系列配色单一来源: 图例色块与 chartForegroundStyleScale 共用, 避免两处各写 .blue/.green 后漂移.
    private static let portfolioColor: Color = .blue
    private static let benchmarkColor: Color = .green

    /// 系列图例: 形式跟随 Mark —— 线图用线形色块, 「基准」以两段色块表示虚线.
    /// 已移出绘图区, 故不再需要半透明底框.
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
        // 图例保住原生宽度: 宽度不足时先截断标题, 不压缩、不折行 (真值以截图核对).
        .fixedSize()
    }

    private var performanceChart: some View {
        let pts = store.performancePoints.chartPoints(series: "组合")
        let benchPts = store.benchmarkPoints.chartPoints(series: "基准")
        // 显式 y 域: 避免自动域撑到 0..3 导致顶部浮出无意义网格线.
        let allValues = (store.performancePoints + store.benchmarkPoints).map { $0.value }
        let lo = (allValues.min() ?? 1.0) - 0.03
        let hi = (allValues.max() ?? 1.0) + 0.03
        // 多系列必须用 foregroundStyle(by:) + chartForegroundStyleScale 区分系列:
        // 直接给第二个 ForEach 的 LineMark 设静态颜色会被 Charts 忽略,
        // 基准线会回落到默认调色板第一色(蓝) —— 勿改回静态前景色写法.
        return Chart {
            ForEach(pts) { p in
                LineMark(x: .value("日期", p.date), y: .value("净值", p.value))
                    .foregroundStyle(by: .value("系列", "组合"))
                    .lineStyle(StrokeStyle(lineWidth: 1.8))
            }
            ForEach(benchPts) { p in
                LineMark(x: .value("日期", p.date), y: .value("净值", p.value))
                    .foregroundStyle(by: .value("系列", "基准"))
                    .lineStyle(StrokeStyle(lineWidth: 1.5, dash: [4, 3]))
            }
        }
        .chartForegroundStyleScale(["组合": Self.portfolioColor, "基准": Self.benchmarkColor])
        .chartYScale(domain: lo...hi)
        .chartYAxis {
            // 只留刻度文字, 不画水平网格线 —— 悬在数据上方的横线曾被误认为"多余的直线".
            AxisMarks { _ in
                AxisValueLabel()
            }
        }
        // 自绘图例已移到标题行; 这里仍须隐藏 Charts 自带图例, 否则会多画一个.
        .chartLegend(.hidden)
        .frame(height: 260)
    }

    // MARK: helpers

    private func money(_ v: Double) -> String {
        guard !store.hideNumbers else { return PrivacyStyle.masked }
        return "¥" + DisplayFormat.money(v)
    }
    /// 股息金额用两位小数 (金额小, 取整会看不出差别).
    private func money2(_ v: Double) -> String {
        guard !store.hideNumbers else { return PrivacyStyle.masked }
        return "¥" + DisplayFormat.money(v, decimals: 2)
    }
    private func pct(_ v: Double) -> String {
        DisplayFormat.pct(v, hidden: store.hideNumbers)
    }
}
