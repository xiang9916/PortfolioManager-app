import SwiftUI
import Charts
import PortfolioCore

/// 资产总览中的「每日净值回溯」模块（ADR 0016）：
/// 支持总投资与各策略分组切换、金额走势与相对变化切换、悬停读数与按日明细展开。
struct DailyNavHistorySection: View {
    private enum DisplayMode: String, CaseIterable, Identifiable {
        case amount = "金额走势"
        case relative = "相对变化"
        var id: String { rawValue }
    }

    private struct SeriesOption: Identifiable, Hashable {
        let id: String
        let title: String
    }

    private struct SeriesPoint: Identifiable {
        let dateString: String
        let date: Date
        let marketValue: Double
        let cost: Double
        let gain: Double
        let relativeChange: Double

        var id: String { dateString }
    }

    @Bindable var store: AppStore
    @State private var selectedSeriesId: String = "__invest__"
    @State private var displayMode: DisplayMode = .amount
    @State private var hoveredDate: String?
    @State private var showTable = false

    private static let lineColor = Color(red: 0.16, green: 0.45, blue: 0.85)

    private var seriesOptions: [SeriesOption] {
        var opts = [SeriesOption(id: "__invest__", title: "总投资")]
        var seen = Set<String>()
        var names: [String: String] = [:]
        var order: [String] = []
        for snap in store.dailyNavSnapshots {
            for s in snap.strategies {
                if !seen.contains(s.groupId) {
                    seen.insert(s.groupId)
                    order.append(s.groupId)
                }
                names[s.groupId] = s.groupName
            }
        }
        for gid in order {
            opts.append(SeriesOption(id: gid, title: names[gid] ?? gid))
        }
        return opts
    }

    private var activeSeriesId: String {
        seriesOptions.contains(where: { $0.id == selectedSeriesId }) ? selectedSeriesId : "__invest__"
    }

    private var points: [SeriesPoint] {
        let raw: [(String, Date, Double, Double)] = store.dailyNavSnapshots.compactMap { snap in
            guard let date = Self.parseDate(snap.date) else { return nil }
            if activeSeriesId == "__invest__" {
                return (snap.date, date, snap.investMarketValue, snap.investCost)
            }
            if let s = snap.strategies.first(where: { $0.groupId == activeSeriesId }) {
                return (snap.date, date, s.marketValue, s.cost)
            }
            return (snap.date, date, 0, 0)
        }
        let baseValue = raw.first?.2 ?? 0
        return raw.map { (dateStr, date, mv, cost) in
            let rel = baseValue > 0 ? (mv - baseValue) / baseValue : 0
            return SeriesPoint(
                dateString: dateStr,
                date: date,
                marketValue: mv,
                cost: cost,
                gain: mv - cost,
                relativeChange: rel
            )
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            headerBar
            if points.isEmpty {
                emptyPlaceholder
            } else {
                summaryStrip
                chartView
                if showTable {
                    dailyRecordsTable
                }
            }
        }
        .padding(16)
        .background(.background, in: RoundedRectangle(cornerRadius: 12))
        .overlay(
            RoundedRectangle(cornerRadius: 12)
                .stroke(Color.secondary.opacity(0.16), lineWidth: 1)
        )
    }

    private var headerBar: some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text("每日净值回溯")
                    .font(.headline)
                Text(points.isEmpty
                     ? "自 \(DailyNavSnapshot.firstSnapshotDate) 起按自然日自动记录，漏记日按历史行情反算"
                     : "已记录 \(points.count) 期（\(points.first?.dateString ?? "") — \(points.last?.dateString ?? "")）")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            Spacer()
            if !points.isEmpty {
                Picker("维度", selection: $selectedSeriesId) {
                    ForEach(seriesOptions) { opt in
                        Text(opt.title).tag(opt.id)
                    }
                }
                .labelsHidden()
                .frame(maxWidth: 160)

                Picker("模式", selection: $displayMode) {
                    ForEach(DisplayMode.allCases) { mode in
                        Text(mode.rawValue).tag(mode)
                    }
                }
                .pickerStyle(.segmented)
                .frame(width: 150)

                Button(showTable ? "收起明细" : "按日明细") {
                    withAnimation(.easeInOut(duration: 0.18)) { showTable.toggle() }
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
            }
        }
    }

    private var emptyPlaceholder: some View {
        HStack(spacing: 10) {
            Image(systemName: "calendar.badge.clock")
                .font(.title3)
                .foregroundStyle(.secondary)
            VStack(alignment: .leading, spacing: 3) {
                Text("将于 \(DailyNavSnapshot.firstSnapshotDate) 自动记录第一期")
                    .font(.subheadline.weight(.medium))
                Text("每日打开应用或刷新行情时自动更新当日投资与各策略分组市值；若某天未打开应用，后续刷新行情时将按历史收盘价自动反算补齐。")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            Spacer()
        }
        .padding(.vertical, 10)
    }

    private var summaryStrip: some View {
        let active = points.first(where: { $0.dateString == hoveredDate }) ?? points.last
        return HStack(spacing: 20) {
            if let p = active {
                statItem("日期", p.dateString)
                statItem("市值", money(p.marketValue))
                statItem("成本", money(p.cost))
                statItem("未实现利得", signedMoney(p.gain), color: p.gain >= 0 ? .green : .red)
                statItem("相对首期", signedPct(p.relativeChange), color: p.relativeChange >= 0 ? .green : .red)
            }
            Spacer()
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(Color.secondary.opacity(0.06), in: RoundedRectangle(cornerRadius: 8))
    }

    private func statItem(_ label: String, _ value: String, color: Color = .primary) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label).font(.caption2).foregroundStyle(.secondary)
            Text(value).font(.callout.weight(.semibold).monospacedDigit()).foregroundStyle(color)
        }
    }

    private var chartView: some View {
        let values = points.map { displayMode == .amount ? $0.marketValue : $0.relativeChange * 100 }
        let minV = values.min() ?? 0
        let maxV = values.max() ?? 1
        let pad = max((maxV - minV) * 0.12, displayMode == .amount ? 100 : 1)
        let lo = displayMode == .amount ? max(0, minV - pad) : minV - pad
        let hi = maxV + pad
        let hovered = points.first(where: { $0.dateString == hoveredDate })

        return Chart {
            ForEach(points) { p in
                let yVal = displayMode == .amount ? p.marketValue : p.relativeChange * 100
                AreaMark(x: .value("日期", p.date), yStart: .value("基线", lo), yEnd: .value("数值", yVal))
                    .foregroundStyle(
                        LinearGradient(
                            colors: [Self.lineColor.opacity(0.18), Self.lineColor.opacity(0.01)],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                    )
                LineMark(x: .value("日期", p.date), y: .value("数值", yVal))
                    .foregroundStyle(Self.lineColor)
                    .lineStyle(StrokeStyle(lineWidth: 2))
            }
            if let h = hovered {
                let yVal = displayMode == .amount ? h.marketValue : h.relativeChange * 100
                RuleMark(x: .value("日期", h.date))
                    .foregroundStyle(.secondary.opacity(0.45))
                    .lineStyle(StrokeStyle(lineWidth: 1, dash: [3, 3]))
                PointMark(x: .value("日期", h.date), y: .value("数值", yVal))
                    .foregroundStyle(Self.lineColor)
                    .symbolSize(52)
            }
        }
        .chartYScale(domain: lo...hi)
        .chartYAxis {
            AxisMarks { val in
                AxisGridLine()
                AxisValueLabel {
                    if let d = val.as(Double.self) {
                        if store.hideNumbers {
                            Text("—")
                        } else if displayMode == .amount {
                            Text("¥" + DisplayFormat.money(d))
                        } else {
                            Text(String(format: "%.1f%%", d))
                        }
                    }
                }
            }
        }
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
                                hoveredDate = nil
                                return
                            }
                            hoveredDate = points.min(by: {
                                abs($0.date.timeIntervalSince(date)) < abs($1.date.timeIntervalSince(date))
                            })?.dateString
                        case .ended:
                            hoveredDate = nil
                        }
                    }
            }
        }
        .frame(height: 220)
    }

    private var dailyRecordsTable: some View {
        let reversed = Array(points.enumerated().reversed())
        return VStack(spacing: 0) {
            HStack {
                Text("日期").frame(width: 96, alignment: .leading)
                Text("市值").frame(maxWidth: .infinity, alignment: .trailing)
                Text("成本").frame(maxWidth: .infinity, alignment: .trailing)
                Text("未实现利得").frame(maxWidth: .infinity, alignment: .trailing)
                Text("较前日").frame(width: 100, alignment: .trailing)
            }
            .font(.caption.weight(.semibold))
            .foregroundStyle(.secondary)
            .padding(.horizontal, 10)
            .padding(.vertical, 6)
            Divider()
            ScrollView {
                LazyVStack(spacing: 0) {
                    ForEach(reversed, id: \.element.id) { idx, p in
                        let prev = idx > 0 ? points[idx - 1].marketValue : nil
                        let dayDelta = prev.map { p.marketValue - $0 }
                        HStack {
                            Text(p.dateString).frame(width: 96, alignment: .leading)
                            Text(money(p.marketValue)).frame(maxWidth: .infinity, alignment: .trailing)
                            Text(money(p.cost)).frame(maxWidth: .infinity, alignment: .trailing)
                            Text(signedMoney(p.gain))
                                .foregroundStyle(p.gain >= 0 ? .green : .red)
                                .frame(maxWidth: .infinity, alignment: .trailing)
                            Text(dayDelta.map { signedMoney($0) } ?? "—")
                                .foregroundStyle((dayDelta ?? 0) >= 0 ? .green : .red)
                                .frame(width: 100, alignment: .trailing)
                        }
                        .font(.caption.monospacedDigit())
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        Divider()
                    }
                }
            }
            .frame(maxHeight: 220)
        }
        .background(Color.secondary.opacity(0.04), in: RoundedRectangle(cornerRadius: 8))
    }

    private func money(_ v: Double) -> String {
        store.hideNumbers ? PrivacyStyle.masked : "¥" + DisplayFormat.money(v)
    }

    private func signedMoney(_ v: Double) -> String {
        if store.hideNumbers { return PrivacyStyle.masked }
        let prefix = v > 0 ? "+" : (v < 0 ? "-" : "")
        return "\(prefix)¥" + DisplayFormat.money(abs(v))
    }

    private func signedPct(_ v: Double) -> String {
        if store.hideNumbers { return PrivacyStyle.masked }
        let prefix = v > 0 ? "+" : ""
        return "\(prefix)\(DisplayFormat.pct(v))"
    }

    private static func parseDate(_ text: String) -> Date? {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return f.date(from: text)
    }
}
