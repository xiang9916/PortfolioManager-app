import Foundation
import SQLite3

/// 能力3 data safety: daily snapshot backup, rollback, and JSON export/import.
/// Backups are timestamped copies of the SQLite file + a JSON export of the
/// small tables (assets/holdings/snapshots) for portability & inspection.
public final class BackupManager {
    public let backupDir: URL
    private let db: Database

    public init(db: Database, backupDir: URL) {
        self.db = db
        self.backupDir = backupDir
    }

    public func createBackup(reason: String = "manual") throws -> URL {
        try FileManager.default.createDirectory(at: backupDir, withIntermediateDirectories: true)
        let ts = Self.timestamp()
        var dest = backupDir.appendingPathComponent("portfolio-" + ts + ".db")
        var suffix = 2
        while FileManager.default.fileExists(atPath: dest.path) {
            dest = backupDir.appendingPathComponent("portfolio-" + ts + "-" + String(suffix) + ".db")
            suffix += 1
        }
        // Checkpoint so the main file is consistent, then copy.
        try db.exec("PRAGMA wal_checkpoint(TRUNCATE)")
        try FileManager.default.copyItem(at: URL(fileURLWithPath: db.path), to: dest)
        try db.exec("INSERT INTO backups(created_at, path, schema_version) VALUES('" + ts + "', '" + dest.path + "', " + String(Schema.version) + ")")
        return dest
    }

    public func listBackups() -> [URL] {
        guard let items = try? FileManager.default.contentsOfDirectory(
            at: backupDir, includingPropertiesForKeys: nil) else { return [] }
        return items.filter { $0.pathExtension == "db" }.sorted { $0.lastPathComponent > $1.lastPathComponent }
    }

    public func restore(from backup: URL) throws {
        // Close any WAL state, then replace the live DB with the backup file.
        try db.exec("PRAGMA wal_checkpoint(TRUNCATE)")
        try FileManager.default.removeItem(at: URL(fileURLWithPath: db.path))
        try FileManager.default.copyItem(at: backup, to: URL(fileURLWithPath: db.path))
    }

    /// 覆盖同步前自动留存本地快照（ADR 0015）。
    @discardableResult
    public func createSnapshot(reason: String = "asset-sync") throws -> URL {
        try createBackup(reason: reason)
    }

    /// Export small tables to JSON for portability / audit.
    public func exportJSON(to url: URL) throws {
        var out: [String: Any] = [:]
        out["schema_version"] = Schema.version
        // Full asset row (incl. market/source/fee_rate/sort_order/strategy_group_id) so an
        // export → import roundtrip loses nothing; older backups that lack the
        // extra fields still import (missing keys decode as nil → defaults).
        out["strategy_groups"] = try queryRows("SELECT id, name, icon, sort_order, is_default FROM strategy_groups ORDER BY is_default ASC, sort_order ASC, name ASC")
        out["assets"] = try queryRows("SELECT key, name, ticker, market, asset_class, pool, currency, source, fee_rate, sort_order, strategy_group_id FROM assets ORDER BY key")
        out["holdings"] = try queryRows("SELECT asset_key, quantity, cost_basis, currency, as_of_date FROM holdings ORDER BY asset_key")
        out["snapshots"] = try queryRows("SELECT date, total_value, domestic_value, overseas_value FROM snapshots ORDER BY date")
        out["daily_nav_snapshots"] = try queryRows("SELECT date, invest_market_value, invest_cost, invest_unrealized_gain, domestic_value, overseas_value, strategy_breakdown_json, holdings_baseline_json FROM daily_nav_snapshots ORDER BY date ASC")
        out["income_periods"] = try queryRows("SELECT id, period, period_end, dividends, realized_pnl, source FROM income_periods ORDER BY period_end")
        out["quarterly_reports"] = try queryRows("SELECT id, period_end, market_value, total_cost, interest_domestic, interest_overseas, dividend_domestic, dividend_overseas, capital_gain_domestic, capital_gain_overseas, taxes, source FROM quarterly_reports ORDER BY period_end")
        out["fx_rates"] = try queryRows("SELECT currency, rate_to_cny, as_of_date, source FROM fx_rates ORDER BY currency")
        out["quotes"] = try queryRows("SELECT asset_key, price, date, currency, source FROM quotes ORDER BY asset_key")
        out["dividends"] = try queryRows("SELECT asset_key, ex_date, amount, currency, source FROM dividends ORDER BY asset_key, ex_date")
        out["dividend_fetch_meta"] = try queryRows("SELECT asset_key, status, source, fetched_at FROM dividend_fetch_meta ORDER BY asset_key")
        let data = try JSONSerialization.data(withJSONObject: out, options: [.prettyPrinted, .sortedKeys])
        try data.write(to: url)
    }

    // MARK: - 资产专用导出 / 导入（局域网扫码覆盖，ADR 0015）

    private func assetOnlyPayload() throws -> [String: Any] {
        var out: [String: Any] = [:]
        out["schema_version"] = Schema.version
        out["exported_at"] = AssetOnlyJSONCodec.exportedAtString()
        out["device_name"] = AssetOnlyJSONCodec.currentDeviceName()
        out["strategy_groups"] = try queryRows("SELECT id, name, icon, sort_order, is_default FROM strategy_groups ORDER BY is_default ASC, sort_order ASC, name ASC")
        out["assets"] = try queryRows("SELECT key, name, ticker, market, asset_class, pool, currency, source, fee_rate, sort_order, strategy_group_id FROM assets ORDER BY key")
        out["holdings"] = try queryRows("SELECT asset_key, quantity, cost_basis, currency, as_of_date FROM holdings ORDER BY asset_key")
        out["quotes"] = try queryRows("SELECT asset_key, price, date, currency, source FROM quotes ORDER BY asset_key")
        out["fx_rates"] = try queryRows("SELECT currency, rate_to_cny, as_of_date, source FROM fx_rates ORDER BY currency")
        out["dividends"] = try queryRows("SELECT asset_key, ex_date, amount, currency, source FROM dividends ORDER BY asset_key, ex_date")
        out["dividend_fetch_meta"] = try queryRows("SELECT asset_key, status, source, fetched_at FROM dividend_fetch_meta ORDER BY asset_key")
        out["daily_nav_snapshots"] = try queryRows("SELECT date, invest_market_value, invest_cost, invest_unrealized_gain, domestic_value, overseas_value, strategy_breakdown_json, holdings_baseline_json FROM daily_nav_snapshots ORDER BY date ASC")
        return out
    }

    /// 仅导出双端共有的 7 张投资资产表（不包含财务分析 / 快照）。
    public func exportAssetOnlyJSON() throws -> Data {
        let out = try assetOnlyPayload()
        return try JSONSerialization.data(withJSONObject: out, options: [.prettyPrinted, .sortedKeys])
    }

    /// 覆盖前预览：来源设备名 / 导出时间 / 标的数量 / 持仓数量 / 策略分组数量。
    public func inspectAssetOnlyJSON(_ data: Data) throws -> AssetSyncPreview {
        try AssetOnlyJSONCodec.preview(data)
    }

    /// 仅全量覆盖双端共有的投资资产表（含每日净值快照）；财务分析 / 旧快照保持不动。autoBackup 时先留存本地快照。
    public func importAssetOnlyJSON(_ data: Data, autoBackup: Bool = true) throws -> AssetSyncSummary {
        let parsed = try AssetOnlyJSONCodec.parse(data)
        var backupPath: String?
        if autoBackup {
            let snap = try createSnapshot(reason: "asset-sync")
            backupPath = snap.path
        }
        try db.replaceAssetOnlyData(
            strategyGroups: parsed.strategyGroups,
            assets: parsed.assets,
            holdings: parsed.holdings,
            fxRates: parsed.fxRates,
            quotes: parsed.quotes,
            dividends: parsed.dividends,
            dividendMetas: parsed.dividendMetas,
            dailyNavSnapshots: parsed.dailyNavSnapshots)
        let groupCount = (try? db.fetchStrategyGroups().count) ?? parsed.strategyGroups.count
        return AssetSyncSummary(
            assetCount: parsed.assets.count,
            holdingCount: parsed.holdings.count,
            strategyGroupCount: groupCount,
            quoteCount: parsed.quotes.count,
            fxRateCount: parsed.fxRates.count,
            dividendCount: parsed.dividends.count,
            dividendFetchMetaCount: parsed.dividendMetas.count,
            backupPath: backupPath)
    }

    private func queryRows(_ sql: String) throws -> [[String: Any]] {
        var rows: [[String: Any]] = []
        var conn: OpaquePointer?
        guard sqlite3_open(db.path, &conn) == SQLITE_OK else { return [] }
        defer { sqlite3_close(conn) }
        var s: OpaquePointer?
        guard sqlite3_prepare_v2(conn, sql, -1, &s, nil) == SQLITE_OK else { return [] }
        defer { sqlite3_finalize(s) }
        while sqlite3_step(s) == SQLITE_ROW {
            var row: [String: Any] = [:]
            for i in 0..<sqlite3_column_count(s) {
                let name = String(cString: sqlite3_column_name(s, i))
                let type = sqlite3_column_type(s, i)
                switch type {
                case SQLITE_INTEGER: row[name] = sqlite3_column_int64(s, i)
                case SQLITE_FLOAT: row[name] = sqlite3_column_double(s, i)
                case SQLITE_TEXT: row[name] = String(cString: sqlite3_column_text(s, i))
                default: row[name] = NSNull()
                }
            }
            rows.append(row)
        }
        return rows
    }

    /// Import JSON previously written by `exportJSON`.
    /// Upserts assets / holdings / snapshots.
    /// - Parameters:
    ///   - clearAssets: 先清空现有资产域数据 (持仓/价格/报价/快照/标的/汇率), 使导入后与备份完全一致.
    ///   - clearFinancials: 先清空现有财务分析数据 (逐季度底稿/收益期间), 使导入后与备份完全一致.
    /// 默认均 false = 纯合并 (只 upsert, 保留库中备份未覆盖的数据).
    public func importJSON(from url: URL, clearAssets: Bool = false, clearFinancials: Bool = false) throws {
        if clearAssets { try db.clearAssetsData() }
        if clearFinancials { try db.clearFinancialData() }
        let data = try Data(contentsOf: url)
        guard let obj = (try JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
            throw DatabaseError.exec("invalid JSON root (expected object)")
        }

        if let rows = obj["strategy_groups"] as? [[String: Any]] {
            for group in AssetOnlyJSONCodec.parseStrategyGroups(rows) {
                try db.upsertStrategyGroup(group)
            }
        }
        // 旧版 v10 备份没有 strategy_groups 表：兜底保留 / 补回默认分组。
        try db.ensureDefaultStrategyGroup()

        if let rows = obj["assets"] as? [[String: Any]] {
            // 兼容旧备份：pool 里的 'cross'（已废除）与自由文本 market 一律按
            // 「market 归一 → ticker 推断 → 币种回退」重新解析（Q20=C / Q32）。
            // 缺少 strategy_group_id 时兜底归入默认分组（v10 → v11）。
            let assets = AssetOnlyJSONCodec.parseAssets(rows)
            if !assets.isEmpty { try db.upsertAssets(assets) }
        }
        try db.normalizeStrategyGroupAssignments()

        if let rows = obj["holdings"] as? [[String: Any]] {
            var holdings: [Holding] = []
            for r in rows {
                guard let key = asString(r["asset_key"]) else { continue }
                holdings.append(Holding(assetKey: key,
                                        quantity: asDouble(r["quantity"]) ?? 0,
                                        costBasis: asDouble(r["cost_basis"]) ?? 0,
                                        currency: asString(r["currency"]) ?? "CNY",
                                        asOfDate: asString(r["as_of_date"]) ?? ""))
            }
            if !holdings.isEmpty { try db.upsertHoldings(holdings) }
        }

        if let rows = obj["snapshots"] as? [[String: Any]] {
            for r in rows {
                guard let date = asString(r["date"]) else { continue }
                try db.insertSnapshot(Snapshot(date: date,
                                               totalValue: asDouble(r["total_value"]) ?? 0,
                                               domesticValue: asDouble(r["domestic_value"]) ?? 0,
                                               overseasValue: asDouble(r["overseas_value"]) ?? 0))
            }
        }

        if let rows = obj["daily_nav_snapshots"] as? [[String: Any]] {
            let snapshots = AssetOnlyJSONCodec.parseDailyNavSnapshots(rows)
            if !snapshots.isEmpty { try db.upsertDailyNavSnapshots(snapshots) }
        }

        if let rows = obj["income_periods"] as? [[String: Any]] {
            var summaries: [IncomeSummary] = []
            for r in rows {
                guard let periodRaw = asString(r["period"]),
                      let period = FinancialPeriod(rawValue: periodRaw) else { continue }
                summaries.append(IncomeSummary(period: period,
                                               periodEnd: asString(r["period_end"]) ?? "",
                                               dividends: asDouble(r["dividends"]) ?? 0,
                                               realizedPnl: asDouble(r["realized_pnl"]) ?? 0,
                                               source: asString(r["source"])))
            }
            if !summaries.isEmpty { try db.upsertIncomeSummaries(summaries) }
        }

        if let rows = obj["quarterly_reports"] as? [[String: Any]] {
            var reports: [QuarterlyReport] = []
            for r in rows {
                guard let periodEnd = asString(r["period_end"]) else { continue }
                reports.append(QuarterlyReport(
                    id: nil,
                    periodEnd: periodEnd,
                    marketValue: asDouble(r["market_value"]),
                    totalCost: asDouble(r["total_cost"]),
                    interestDomestic: asDouble(r["interest_domestic"]),
                    interestOverseas: asDouble(r["interest_overseas"]),
                    dividendDomestic: asDouble(r["dividend_domestic"]),
                    dividendOverseas: asDouble(r["dividend_overseas"]),
                    capitalGainDomestic: asDouble(r["capital_gain_domestic"]),
                    capitalGainOverseas: asDouble(r["capital_gain_overseas"]),
                    taxes: asDouble(r["taxes"]),
                    source: asString(r["source"])))
            }
            if !reports.isEmpty { try db.upsertQuarterlyReports(reports) }
        }

        if let rows = obj["fx_rates"] as? [[String: Any]] {
            var rates: [FxRate] = []
            for r in rows {
                guard let ccy = asString(r["currency"]) else { continue }
                rates.append(FxRate(currency: ccy,
                                    rateToCny: asDouble(r["rate_to_cny"]) ?? 0,
                                    asOfDate: asString(r["as_of_date"]) ?? "",
                                    source: asString(r["source"])))
            }
            if !rates.isEmpty { try db.upsertFxRates(rates) }
        }

        if let rows = obj["quotes"] as? [[String: Any]] {
            var quotes: [Quote] = []
            for r in rows {
                guard let key = asString(r["asset_key"]) else { continue }
                quotes.append(Quote(symbol: key,
                                     price: asDouble(r["price"]) ?? 0,
                                     currency: asString(r["currency"]),
                                     date: asString(r["date"]) ?? "",
                                     source: asString(r["source"]) ?? ""))
            }
            if !quotes.isEmpty { try db.upsertQuotes(quotes) }
        }

        // 股息 (逐笔每股/每份 + 抓取元数据). 合并导入, 按标的一次性替换:
        // 与其它表一样是「upert by key」语义, 备份里没有的标的不受影响.
        try importDividends(obj)
    }

    /// 导入 dividends / dividend_fetch_meta (旧备份没有这两块 → 跳过, 保持向后兼容).
    private func importDividends(_ obj: [String: Any]) throws {
        var byAsset: [String: [DividendRecord]] = [:]
        if let rows = obj["dividends"] as? [[String: Any]] {
            for r in rows {
                guard let key = asString(r["asset_key"]),
                      let ex = asString(r["ex_date"]) else { continue }
                byAsset[key, default: []].append(DividendRecord(
                    assetKey: key, exDate: ex,
                    amount: asDouble(r["amount"]) ?? 0,
                    currency: asString(r["currency"]) ?? "CNY",
                    source: asString(r["source"]) ?? "backup"))
            }
        }
        var metas: [String: DividendFetchMeta] = [:]
        if let rows = obj["dividend_fetch_meta"] as? [[String: Any]] {
            for r in rows {
                guard let key = asString(r["asset_key"]) else { continue }
                let status = DividendFetchStatus(rawValue: asString(r["status"]) ?? "") ?? .ok
                metas[key] = DividendFetchMeta(assetKey: key, status: status,
                                               source: asString(r["source"]),
                                               fetchedAt: asString(r["fetched_at"]) ?? "")
            }
        }
        // 只有记录、没有元数据的备份: 补一条 ok 元数据, 否则记录会被当作 NULL 态忽略.
        for key in Set(byAsset.keys).subtracting(metas.keys) {
            metas[key] = DividendFetchMeta(assetKey: key, status: .ok,
                                           source: nil, fetchedAt: "")
        }
        guard !metas.isEmpty else { return }
        let updates = metas.keys.sorted().map { key in
            (assetKey: key, records: byAsset[key] ?? [], meta: metas[key]!)
        }
        try db.replaceDividendsBatch(updates)
    }

    /// Export holdings (joined with asset metadata) to a CSV for spreadsheet interop.
    public func exportCSV(to url: URL) throws {
        let rows = try queryRows("""
            SELECT h.asset_key, a.name, a.asset_class, a.pool, h.quantity, h.cost_basis, h.currency, h.as_of_date
            FROM holdings h LEFT JOIN assets a ON a.key = h.asset_key
            ORDER BY h.asset_key
            """)
        var lines: [String] = ["asset_key,name,asset_class,pool,quantity,cost_basis,currency,as_of_date"]
        for r in rows {
            let cols = ["asset_key", "name", "asset_class", "pool", "quantity",
                        "cost_basis", "currency", "as_of_date"]
            lines.append(cols.map { csvField(r[$0]) }.joined(separator: ","))
        }
        try lines.joined(separator: "\n").write(to: url, atomically: true, encoding: .utf8)
    }

    /// Create a backup only if the newest one is older than `interval` seconds.
    /// Returns the new backup URL, or nil when a fresh backup already exists.
    public func ensureDailyBackup(interval: TimeInterval = 86_400) throws -> URL? {
        if let latest = listBackups().first,
           let attrs = try? FileManager.default.attributesOfItem(atPath: latest.path),
           let created = attrs[.creationDate] as? Date,
           Date().timeIntervalSince(created) < interval {
            return nil
        }
        return try createBackup(reason: "auto-daily")
    }

    private func asDouble(_ v: Any?) -> Double? {
        guard let v = v else { return nil }
        if let d = v as? Double { return d }
        if let n = v as? NSNumber { return n.doubleValue }
        return nil
    }

    private func asString(_ v: Any?) -> String? {
        guard let v = v, !(v is NSNull) else { return nil }
        return v as? String
    }

    private func csvField(_ v: Any?) -> String {
        guard let v = v, !(v is NSNull) else { return "" }
        var s = String(describing: v)
        if s.contains(",") || s.contains("\"") || s.contains("\n") {
            s = "\"" + s.replacingOccurrences(of: "\"", with: "\"\"") + "\""
        }
        return s
    }

    private static let timestampFormatter: DateFormatter = {
        let f = DateFormatter()
        f.dateFormat = "yyyyMMdd-HHmmss"
        f.timeZone = TimeZone.current
        return f
    }()

    private static func timestamp() -> String {
        timestampFormatter.string(from: Date())
    }
}
