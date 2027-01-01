import Foundation
import SQLite3

// SQLITE_TRANSIENT is a C macro, not exposed to Swift; define it here.
private let SQLITE_TRANSIENT = unsafeBitCast(-1, to: sqlite3_destructor_type.self)

public enum DatabaseError: Error, CustomStringConvertible {
    case open(String)
    case exec(String)

    public var description: String {
        switch self {
        case .open(let m): return "open failed: " + m
        case .exec(let m): return "sql error: " + m
        }
    }
}

/// Thin SQLite3 wrapper (system libsqlite3, no external dependency).
public final class Database {
    private var db: OpaquePointer?
    public let path: String

    public init(path: String) throws {
        self.path = path
        if sqlite3_open(path, &db) != SQLITE_OK {
            let msg = db.map { String(cString: sqlite3_errmsg($0)) } ?? "unknown"
            throw DatabaseError.open(msg)
        }
        try migrate()
    }

    deinit { sqlite3_close(db) }

    public func migrate() throws {
        // Ensure schema_meta exists first so we can read the persisted version.
        try exec("CREATE TABLE IF NOT EXISTS schema_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        let current = currentSchemaVersion()
        for (v, statements) in Schema.migrations where v > current {
            for sql in statements {
                do {
                    try exec(sql)
                } catch let error as DatabaseError {
                    // SQLite 的 ALTER TABLE ADD COLUMN 没有 IF NOT EXISTS。
                    // 旧测试/降级快照可能先有列再回退版本号；已存在的列直接跳过，保持迁移幂等。
                    if case .exec(let message) = error, message.contains("duplicate column name") {
                        continue
                    }
                    throw error
                }
            }
            try exec("INSERT OR REPLACE INTO schema_meta(key, value) VALUES('version', '" + String(v) + "')")
        }
        // 数据归一放在结构迁移之后：幂等，且不占 Schema 版本号（见方法注释）。
        try normalizeAssetClassification()
        try normalizeStrategyGroupAssignments()
    }

    /// Read the persisted schema version (0 for a brand-new / empty DB).
    public func currentSchemaVersion() -> Int {
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, "SELECT value FROM schema_meta WHERE key = 'version'", -1, &stmt, nil) == SQLITE_OK else { return 0 }
        defer { sqlite3_finalize(stmt) }
        guard sqlite3_step(stmt) == SQLITE_ROW, sqlite3_column_type(stmt, 0) == SQLITE_TEXT else { return 0 }
        let s = String(cString: sqlite3_column_text(stmt, 0))
        return Int(s) ?? 0
    }

    public func exec(_ sql: String) throws {
        var err: UnsafeMutablePointer<CChar>?
        if sqlite3_exec(db, sql, nil, nil, &err) != SQLITE_OK {
            let msg = err.map { String(cString: $0) } ?? "unknown"
            sqlite3_free(err)
            throw DatabaseError.exec(msg)
        }
    }

    /// Run `body` inside a transaction. On any error the transaction is rolled
    /// back before rethrowing — a failed batch must never leave the connection
    /// stuck inside an open transaction, because every later `BEGIN` on the
    /// same connection would then fail with "cannot start a transaction within
    /// a transaction" (observed after a failed backup import).
    public func inTransaction(_ body: () throws -> Void) throws {
        try exec("BEGIN TRANSACTION")
        do {
            try body()
            try exec("COMMIT")
        } catch {
            try? exec("ROLLBACK")
            throw error
        }
    }

    /// Prepare a statement, throwing on failure. Caller is responsible for
    /// stepping + binding; the statement is auto-finalized via the returned
    /// wrapper's deinit.
    private func prepared(_ sql: String) throws -> OpaquePointer? {
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.exec(String(cString: sqlite3_errmsg(db)))
        }
        return stmt
    }

    /// Execute a prepared statement, throw on failure, then reset + clear bindings
    /// so it can be reused in a batch loop.
    private func stepAndReset(_ stmt: OpaquePointer?) throws {
        if sqlite3_step(stmt) != SQLITE_DONE {
            throw DatabaseError.exec(String(cString: sqlite3_errmsg(db)))
        }
        sqlite3_reset(stmt)
        sqlite3_clear_bindings(stmt)
    }

    /// Execute a single prepared statement (no reset needed; used for one-shot upserts).
    private func stepOnce(_ stmt: OpaquePointer?) throws {
        if sqlite3_step(stmt) != SQLITE_DONE {
            throw DatabaseError.exec(String(cString: sqlite3_errmsg(db)))
        }
    }

    public func upsertPrices(_ points: [PricePoint]) throws {
        try inTransaction {
            let stmt = try prepared("""
                INSERT OR REPLACE INTO prices(asset_key, date, close, currency, open, high, low, raw_close)
                VALUES(?,?,?,?,?,?,?,?)
                """)
            defer { sqlite3_finalize(stmt) }
            for p in points {
                bindText(stmt, 1, p.assetKey)
                bindText(stmt, 2, p.date)
                sqlite3_bind_double(stmt, 3, p.close)
                bindText(stmt, 4, p.currency)
                bindDouble(stmt, 5, p.open)
                bindDouble(stmt, 6, p.high)
                bindDouble(stmt, 7, p.low)
                bindDouble(stmt, 8, p.rawClose)
                try stepAndReset(stmt)
            }
        }
    }

    public func insertSnapshot(_ s: Snapshot) throws {
        let sql = "INSERT OR REPLACE INTO snapshots(date, total_value, domestic_value, overseas_value) VALUES('" +
            s.date + "', " + String(s.totalValue) + ", " + String(s.domesticValue) + ", " + String(s.overseasValue) + ")"
        try exec(sql)
    }

    // MARK: - 每日净值快照 (Schema v12 / ADR 0016)

    public func upsertDailyNavSnapshot(_ snapshot: DailyNavSnapshot) throws {
        try upsertDailyNavSnapshots([snapshot])
    }

    public func upsertDailyNavSnapshots(_ snapshots: [DailyNavSnapshot]) throws {
        guard !snapshots.isEmpty else { return }
        let encoded: [(snapshot: DailyNavSnapshot, strategies: String, baseline: String)] = try snapshots.map {
            ($0, try encodeDailyNavJSON($0.strategies), try encodeDailyNavJSON($0.holdingsBaseline))
        }
        try inTransaction {
            let stmt = try prepared("""
                INSERT INTO daily_nav_snapshots(date, invest_market_value, invest_cost,
                    invest_unrealized_gain, domestic_value, overseas_value,
                    strategy_breakdown_json, holdings_baseline_json)
                VALUES(?,?,?,?,?,?,?,?)
                ON CONFLICT(date) DO UPDATE SET
                    invest_market_value=excluded.invest_market_value,
                    invest_cost=excluded.invest_cost,
                    invest_unrealized_gain=excluded.invest_unrealized_gain,
                    domestic_value=excluded.domestic_value,
                    overseas_value=excluded.overseas_value,
                    strategy_breakdown_json=excluded.strategy_breakdown_json,
                    holdings_baseline_json=excluded.holdings_baseline_json
                """)
            defer { sqlite3_finalize(stmt) }
            for item in encoded {
                bindText(stmt, 1, item.snapshot.date)
                sqlite3_bind_double(stmt, 2, item.snapshot.investMarketValue)
                sqlite3_bind_double(stmt, 3, item.snapshot.investCost)
                sqlite3_bind_double(stmt, 4, item.snapshot.investUnrealizedGain)
                sqlite3_bind_double(stmt, 5, item.snapshot.domesticValue)
                sqlite3_bind_double(stmt, 6, item.snapshot.overseasValue)
                bindText(stmt, 7, item.strategies)
                bindText(stmt, 8, item.baseline)
                try stepAndReset(stmt)
            }
        }
    }

    public func fetchDailyNavSnapshots() throws -> [DailyNavSnapshot] {
        let sql = """
            SELECT date, invest_market_value, invest_cost, invest_unrealized_gain,
                   domestic_value, overseas_value, strategy_breakdown_json, holdings_baseline_json
            FROM daily_nav_snapshots
            ORDER BY date ASC
            """
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        var out: [DailyNavSnapshot] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            out.append(DailyNavSnapshot(
                date: colText(stmt, 0) ?? "",
                investMarketValue: sqlite3_column_double(stmt, 1),
                investCost: sqlite3_column_double(stmt, 2),
                investUnrealizedGain: sqlite3_column_double(stmt, 3),
                domesticValue: sqlite3_column_double(stmt, 4),
                overseasValue: sqlite3_column_double(stmt, 5),
                strategies: decodeDailyNavArray(DailyStrategySnapshot.self, from: colText(stmt, 6)),
                holdingsBaseline: decodeDailyNavArray(DailyHoldingBaseline.self, from: colText(stmt, 7))))
        }
        return out
    }

    public func clearDailyNavSnapshots() throws {
        try exec("DELETE FROM daily_nav_snapshots")
    }

    private func encodeDailyNavJSON<T: Encodable>(_ value: T) throws -> String {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        let data = try encoder.encode(value)
        return String(data: data, encoding: .utf8) ?? "[]"
    }

    private func decodeDailyNavArray<T: Decodable>(_ type: T.Type, from raw: String?) -> [T] {
        guard let raw, !raw.isEmpty, let data = raw.data(using: .utf8) else { return [] }
        return (try? JSONDecoder().decode([T].self, from: data)) ?? []
    }

    private func bindText(_ stmt: OpaquePointer?, _ idx: Int32, _ s: String?) {
        if let s = s {
            s.withCString { _ = sqlite3_bind_text(stmt, idx, $0, -1, SQLITE_TRANSIENT) }
        } else {
            sqlite3_bind_null(stmt, idx)
        }
    }

    private func bindDouble(_ stmt: OpaquePointer?, _ idx: Int32, _ v: Double?) {
        if let v = v { sqlite3_bind_double(stmt, idx, v) } else { sqlite3_bind_null(stmt, idx) }
    }

    /// 读可空 REAL 列: NULL 保持 nil (不能读成 0 — 那会把「没有日内价」伪装成 0 元).
    private func nullableDouble(_ stmt: OpaquePointer?, _ idx: Int32) -> Double? {
        guard sqlite3_column_type(stmt, idx) != SQLITE_NULL else { return nil }
        return sqlite3_column_double(stmt, idx)
    }

    public func upsertAssets(_ assets: [Asset]) throws {
        // UPSERT (not REPLACE): re-importing an existing asset must NOT reset its
        // manual sort_order — only the insert path uses the provided value.
        let sql = """
        INSERT INTO assets(key, name, ticker, market, asset_class, pool, currency, source, fee_rate, sort_order, strategy_group_id)
        VALUES(?,?,?,?,?,?,?,?,?,?,?)
        ON CONFLICT(key) DO UPDATE SET
            name=excluded.name, ticker=excluded.ticker, market=excluded.market,
            asset_class=excluded.asset_class, pool=excluded.pool, currency=excluded.currency,
            source=excluded.source, fee_rate=excluded.fee_rate,
            strategy_group_id=excluded.strategy_group_id
        """
        let validGroups = Set((try fetchStrategyGroups()).map(\.id)).union([StrategyGroup.defaultId])
        try inTransaction {
            let stmt = try prepared(sql)
            defer { sqlite3_finalize(stmt) }
            for a in assets {
                bindText(stmt, 1, a.key)
                bindText(stmt, 2, a.name)
                bindText(stmt, 3, a.ticker)
                bindText(stmt, 4, a.market?.rawValue)
                bindText(stmt, 5, a.assetClass)
                bindText(stmt, 6, a.pool.rawValue)
                bindText(stmt, 7, a.currency)
                bindText(stmt, 8, a.source)
                bindDouble(stmt, 9, a.feeRate)
                // sort_order is NOT NULL DEFAULT 0, but SQLite's column default
                // only applies when the column is OMITTED from the INSERT — an
                // explicitly bound NULL violates the constraint. Backups exported
                // before sort_order existed carry no value: bind 0 ("unsorted",
                // falls back to key order) instead of NULL.
                bindDouble(stmt, 10, a.sortOrder ?? 0)
                let groupId = validGroups.contains(a.strategyGroupId) ? a.strategyGroupId : StrategyGroup.defaultId
                bindText(stmt, 11, groupId)
                try stepAndReset(stmt)
            }
        }
    }

    /// Persist the manual list order for 资产明细 drag-to-reorder (module 2).
    public func updateAssetSortOrders(_ orders: [(key: String, order: Double)]) throws {
        try inTransaction {
            let stmt = try prepared("UPDATE assets SET sort_order = ? WHERE key = ?")
            defer { sqlite3_finalize(stmt) }
            for (key, order) in orders {
                sqlite3_bind_double(stmt, 1, order)
                bindText(stmt, 2, key)
                try stepAndReset(stmt)
            }
        }
    }

    /// Update the display name of one asset (资产明细改名).
    public func updateAssetName(key: String, name: String) throws {
        let stmt = try prepared("UPDATE assets SET name = ? WHERE key = ?")
        defer { sqlite3_finalize(stmt) }
        bindText(stmt, 1, name)
        bindText(stmt, 2, key)
        try stepOnce(stmt)
    }

    public func upsertHoldings(_ holdings: [Holding]) throws {
        try inTransaction {
            let stmt = try prepared("INSERT OR REPLACE INTO holdings(asset_key, quantity, cost_basis, currency, as_of_date) VALUES(?,?,?,?,?)")
            defer { sqlite3_finalize(stmt) }
            for h in holdings {
                bindText(stmt, 1, h.assetKey)
                sqlite3_bind_double(stmt, 2, h.quantity)
                sqlite3_bind_double(stmt, 3, h.costBasis)
                bindText(stmt, 4, h.currency)
                bindText(stmt, 5, h.asOfDate)
                try stepAndReset(stmt)
            }
        }
    }

    /// Update the editable fields of a holding (资产明细 editing). 市值不在此列(派生 = 份额×最后价).
    public func updateHolding(assetKey: String, quantity: Double, costBasis: Double, currency: String) throws {
        let stmt = try prepared("UPDATE holdings SET quantity = ?, cost_basis = ?, currency = ? WHERE asset_key = ?")
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_double(stmt, 1, quantity)
        sqlite3_bind_double(stmt, 2, costBasis)
        bindText(stmt, 3, currency)
        bindText(stmt, 4, assetKey)
        try stepOnce(stmt)
    }

    // MARK: 能力2 — asset add/delete + FX rates

    /// Insert (or replace) a single asset target.
    public func insertAsset(_ a: Asset) throws {
        try upsertAssets([a])
    }

    /// Delete an asset target and its holdings / prices / dividends (资产明细 删除标的).
    public func deleteAsset(key: String) throws {
        try inTransaction {
            // quotes 也是资产域数据：漏删会在「删除后重建同一 key」时复活旧报价（ADR 0010）。
            for table in ["holdings", "prices", "quotes", "dividends", "assets"] {
                let col = (table == "assets") ? "key" : "asset_key"
                let sql = "DELETE FROM " + table + " WHERE " + col + " = ?"
                let stmt = try prepared(sql)
                defer { sqlite3_finalize(stmt) }
                bindText(stmt, 1, key)
                try stepOnce(stmt)
            }
            let metaStmt = try prepared("DELETE FROM dividend_fetch_meta WHERE asset_key = ?")
            defer { sqlite3_finalize(metaStmt) }
            bindText(metaStmt, 1, key)
            try stepOnce(metaStmt)
        }
    }

    /// 清空全部资产域数据 (持仓 / 历史价格 / 最新报价 / 股息 / 市值快照 / 标的 / 汇率),
    /// 用于「导入备份」前可选择的重置, 使库内资产数据与备份文件完全一致.
    /// 汇率 (fx_rates) 随资产一并清空: 备份 JSON 含汇率, 不清则残留旧汇率产生 merge 不一致.
    /// 股息 (dividends / dividend_fetch_meta) 属资产域, 同样清空 (否则换标的后会残留旧股息).
    public func clearAssetsData() throws {
        try inTransaction {
            for t in ["holdings", "prices", "quotes", "dividends", "dividend_fetch_meta",
                      "snapshots", "daily_nav_snapshots", "assets", "fx_rates"] {
                try exec("DELETE FROM " + t)
            }
            // 策略分组属于资产域：清掉自定义分组，但系统内置默认分组必须保留。
            try exec("DELETE FROM strategy_groups WHERE id != '" + StrategyGroup.defaultId + "'")
            try ensureDefaultStrategyGroupInTransaction()
        }
    }

    /// 清空全部财务分析域数据 (逐季度底稿 + 旧版收益期间表),
    /// 用于「导入备份」前可选择的重置.
    public func clearFinancialData() throws {
        try inTransaction {
            for t in ["quarterly_reports", "income_periods"] {
                try exec("DELETE FROM " + t)
            }
        }
    }

    public func upsertFxRates(_ rates: [FxRate]) throws {
        try inTransaction {
            let stmt = try prepared("INSERT OR REPLACE INTO fx_rates(currency, rate_to_cny, as_of_date, source) VALUES(?,?,?,?)")
            defer { sqlite3_finalize(stmt) }
            for r in rates {
                bindText(stmt, 1, r.currency)
                sqlite3_bind_double(stmt, 2, r.rateToCny)
                bindText(stmt, 3, r.asOfDate)
                bindText(stmt, 4, r.source)
                try stepAndReset(stmt)
            }
        }
    }

    public func fetchFxRates() throws -> [FxRate] {
        let sql = "SELECT currency, rate_to_cny, as_of_date, source FROM fx_rates ORDER BY currency"
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        var out: [FxRate] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            out.append(FxRate(
                currency: String(cString: sqlite3_column_text(stmt, 0)),
                rateToCny: sqlite3_column_double(stmt, 1),
                asOfDate: String(cString: sqlite3_column_text(stmt, 2)),
                source: sqlite3_column_type(stmt, 3) != SQLITE_NULL ? String(cString: sqlite3_column_text(stmt, 3)) : nil))
        }
        return out
    }

    // MARK: - Quotes (latest unit price per asset, separate from price history)

    public func upsertQuotes(_ quotes: [Quote]) throws {
        try inTransaction {
            let stmt = try prepared("INSERT OR REPLACE INTO quotes(asset_key, price, date, currency, source) VALUES(?,?,?,?,?)")
            defer { sqlite3_finalize(stmt) }
            for q in quotes {
                bindText(stmt, 1, q.symbol)
                sqlite3_bind_double(stmt, 2, q.price)
                bindText(stmt, 3, q.date)
                bindText(stmt, 4, q.currency ?? "CNY")
                bindText(stmt, 5, q.source)
                try stepAndReset(stmt)
            }
        }
    }

    /// Latest quote (unit NAV / latest price) per asset key.
    public func fetchLatestQuotes() throws -> [String: Quote] {
        let sql = "SELECT asset_key, price, date, currency, source FROM quotes"
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        var out: [String: Quote] = [:]
        while sqlite3_step(stmt) == SQLITE_ROW {
            let key = String(cString: sqlite3_column_text(stmt, 0))
            let price = sqlite3_column_double(stmt, 1)
            let date = String(cString: sqlite3_column_text(stmt, 2))
            let cur = String(cString: sqlite3_column_text(stmt, 3))
            let src = String(cString: sqlite3_column_text(stmt, 4))
            out[key] = Quote(symbol: key, price: price, currency: cur, date: date, source: src)
        }
        return out
    }

    /// 用一次抓取结果覆盖某标的的股息记录 + 写入抓取元数据 (同一事务).
    /// 抓取失败时保留已有记录, 只更新状态为 failed (决策 Q28: NULL 态展示, 数据不丢).
    public func replaceDividends(assetKey: String, records: [DividendRecord],
                                 meta: DividendFetchMeta) throws {
        try replaceDividendsBatch([(assetKey: assetKey, records: records, meta: meta)])
    }

    /// 批量版: 并发抓取完成后一次性落库 (决策 Q34: 网络并发, 落库串行批量).
    public func replaceDividendsBatch(_ updates: [(assetKey: String, records: [DividendRecord],
                                                   meta: DividendFetchMeta)]) throws {
        guard !updates.isEmpty else { return }
        try inTransaction {
            let del = try prepared("DELETE FROM dividends WHERE asset_key = ?")
            defer { sqlite3_finalize(del) }
            let ins = try prepared("INSERT OR REPLACE INTO dividends(asset_key, ex_date, amount, currency, source) VALUES(?,?,?,?,?)")
            defer { sqlite3_finalize(ins) }
            let metaSQL = """
                INSERT INTO dividend_fetch_meta(asset_key, status, source, fetched_at) VALUES(?,?,?,?)
                ON CONFLICT(asset_key) DO UPDATE SET
                    status=excluded.status, source=excluded.source, fetched_at=excluded.fetched_at
                """
            let metaStmt = try prepared(metaSQL)
            defer { sqlite3_finalize(metaStmt) }
            for u in updates {
                // 只有成功抓取才覆盖记录; unavailable/failed 保留上一次的有效数据.
                if u.meta.status == .ok {
                    bindText(del, 1, u.assetKey)
                    try stepAndReset(del)
                    for r in u.records {
                        bindText(ins, 1, r.assetKey)
                        bindText(ins, 2, r.exDate)
                        sqlite3_bind_double(ins, 3, r.amount)
                        bindText(ins, 4, r.currency)
                        bindText(ins, 5, r.source)
                        try stepAndReset(ins)
                    }
                }
                bindText(metaStmt, 1, u.meta.assetKey)
                bindText(metaStmt, 2, u.meta.status.rawValue)
                bindText(metaStmt, 3, u.meta.source)
                bindText(metaStmt, 4, u.meta.fetchedAt)
                try stepAndReset(metaStmt)
            }
        }
    }

    /// All dividend records (逐笔), ordered by asset + 除息日.
    public func fetchDividends() throws -> [DividendRecord] {
        let sql = "SELECT asset_key, ex_date, amount, currency, source FROM dividends ORDER BY asset_key, ex_date"
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        var out: [DividendRecord] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            out.append(DividendRecord(
                assetKey: String(cString: sqlite3_column_text(stmt, 0)),
                exDate: String(cString: sqlite3_column_text(stmt, 1)),
                amount: sqlite3_column_double(stmt, 2),
                currency: String(cString: sqlite3_column_text(stmt, 3)),
                source: colText(stmt, 4) ?? ""))
        }
        return out
    }

    /// Per-asset dividend fetch metadata (状态 + 来源 + 抓取时间).
    public func fetchDividendFetchMetas() throws -> [String: DividendFetchMeta] {
        let sql = "SELECT asset_key, status, source, fetched_at FROM dividend_fetch_meta"
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        var out: [String: DividendFetchMeta] = [:]
        while sqlite3_step(stmt) == SQLITE_ROW {
            let key = String(cString: sqlite3_column_text(stmt, 0))
            let raw = String(cString: sqlite3_column_text(stmt, 1))
            out[key] = DividendFetchMeta(
                assetKey: key,
                status: DividendFetchStatus(rawValue: raw) ?? .failed,
                source: colText(stmt, 2),
                fetchedAt: String(cString: sqlite3_column_text(stmt, 3)))
        }
        return out
    }

    /// Upsert a macro rate (e.g. "cn_10y", "us_10y") into macro_rates cache.
    /// Used for dynamic RF = ov_w * us_10y + dom_w * cn_10y (能力2).
    public func upsertMacroRate(_ key: String, value: Double, asOfDate: String, source: String?) throws {
        let stmt = try prepared("INSERT OR REPLACE INTO macro_rates(key, value, as_of_date, source) VALUES(?,?,?,?)")
        defer { sqlite3_finalize(stmt) }
        bindText(stmt, 1, key)
        sqlite3_bind_double(stmt, 2, value)
        bindText(stmt, 3, asOfDate)
        bindText(stmt, 4, source)
        try stepOnce(stmt)
    }

    /// Fetch a macro rate by key, or nil if not stored.
    public func fetchMacroRate(_ key: String) throws -> (value: Double, asOfDate: String, source: String?)? {
        let sql = "SELECT value, as_of_date, source FROM macro_rates WHERE key = ?"
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        bindText(stmt, 1, key)
        guard sqlite3_step(stmt) == SQLITE_ROW else { return nil }
        let value = sqlite3_column_double(stmt, 0)
        let date = String(cString: sqlite3_column_text(stmt, 1))
        let src = sqlite3_column_type(stmt, 2) == SQLITE_NULL ? nil : String(cString: sqlite3_column_text(stmt, 2))
        return (value, date, src)
    }

    public func fetchPrices(assetKey: String) throws -> [PricePoint] {
        let sql = "SELECT asset_key, date, close, currency, open, high, low, raw_close FROM prices WHERE asset_key = ? ORDER BY date"
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        bindText(stmt, 1, assetKey)
        var out: [PricePoint] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            let key = String(cString: sqlite3_column_text(stmt, 0))
            let date = String(cString: sqlite3_column_text(stmt, 1))
            let close = sqlite3_column_double(stmt, 2)
            let cur = String(cString: sqlite3_column_text(stmt, 3))
            out.append(PricePoint(assetKey: key, date: date, close: close,
                                  rawClose: nullableDouble(stmt, 7), currency: cur,
                                  open: nullableDouble(stmt, 4),
                                  high: nullableDouble(stmt, 5),
                                  low: nullableDouble(stmt, 6)))
        }
        return out
    }

    /// 只取最后一个价格点 —— 估值只需要它，不要为此把整段历史读进内存。
    /// 列序 / 可空处理与 `fetchPrices` 完全一致（`raw_close` → nullableDouble）。
    public func fetchLastPrice(assetKey: String) throws -> PricePoint? {
        let sql = "SELECT asset_key, date, close, currency, open, high, low, raw_close FROM prices WHERE asset_key = ? ORDER BY date DESC LIMIT 1"
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        bindText(stmt, 1, assetKey)
        guard sqlite3_step(stmt) == SQLITE_ROW else { return nil }
        let key = String(cString: sqlite3_column_text(stmt, 0))
        let date = String(cString: sqlite3_column_text(stmt, 1))
        let close = sqlite3_column_double(stmt, 2)
        let cur = String(cString: sqlite3_column_text(stmt, 3))
        return PricePoint(assetKey: key, date: date, close: close,
                          rawClose: nullableDouble(stmt, 7), currency: cur,
                          open: nullableDouble(stmt, 4),
                          high: nullableDouble(stmt, 5),
                          low: nullableDouble(stmt, 6))
    }

    public func count(table: String) -> Int {
        let sql = "SELECT COUNT(*) FROM " + table
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else { return 0 }
        defer { sqlite3_finalize(stmt) }
        if sqlite3_step(stmt) == SQLITE_ROW { return Int(sqlite3_column_int64(stmt, 0)) }
        return 0
    }

    // MARK: - Queries (Phase 3-6 UI + financials + optimizer runs)

    private func colText(_ stmt: OpaquePointer?, _ idx: Int32) -> String? {
        guard sqlite3_column_type(stmt, idx) != SQLITE_NULL else { return nil }
        return String(cString: sqlite3_column_text(stmt, idx))
    }

    private func colDouble(_ stmt: OpaquePointer?, _ idx: Int32) -> Double? {
        guard sqlite3_column_type(stmt, idx) != SQLITE_NULL else { return nil }
        return sqlite3_column_double(stmt, idx)
    }

    public func fetchAssets() throws -> [Asset] {
        let sql = "SELECT id, key, name, ticker, market, asset_class, pool, currency, source, fee_rate, sort_order, strategy_group_id FROM assets ORDER BY sort_order, key"
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        var out: [Asset] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            let key = String(cString: sqlite3_column_text(stmt, 1))
            let ticker = colText(stmt, 3)
            let marketRaw = colText(stmt, 4)
            let currency = String(cString: sqlite3_column_text(stmt, 7))
            // 市场是闭集、池是派生量：一律经 AssetIdentity（ADR 0010），不信任 assets.pool 列。
            let identity = AssetIdentity(key: key, ticker: ticker, marketRaw: marketRaw, currency: currency)
            let group = colText(stmt, 11) ?? StrategyGroup.defaultId
            out.append(Asset(
                id: sqlite3_column_int64(stmt, 0),
                key: key,
                name: String(cString: sqlite3_column_text(stmt, 2)),
                ticker: ticker,
                market: identity.market,
                assetClass: colText(stmt, 5),
                pool: identity.pool,
                currency: currency,
                source: colText(stmt, 8),
                feeRate: colDouble(stmt, 9),
                sortOrder: colDouble(stmt, 10),
                strategyGroupId: group.isEmpty ? StrategyGroup.defaultId : group))
        }
        return out
    }

    /// 幂等的数据归一（纯数据补齐，没有结构性变更，因此不占 Schema 版本号）：
    /// ① `market` 收敛到 `AssetMarket` 闭集（别名归一 / ticker 推断），两者都识别不出则置 NULL
    ///    —— 不接受自由文本（Q32）；
    /// ② `pool` 重写为市场的派生值，清掉已废除的 `'cross'` 与任何脏值（Q20=C）。
    ///
    /// 在 `migrate()` 末尾调用 → App / pm-cli / 测试三条入口都自动获得同一份补全；
    /// 无可补数据时零写入。
    public func normalizeAssetClassification() throws {
        var pending: [(key: String, market: String?, pool: String)] = []
        let stmt = try prepared("SELECT key, ticker, market, currency, pool FROM assets")
        defer { sqlite3_finalize(stmt) }
        while sqlite3_step(stmt) == SQLITE_ROW {
            let key = String(cString: sqlite3_column_text(stmt, 0))
            let ticker = colText(stmt, 1)
            let marketRaw = colText(stmt, 2)
            let currency = colText(stmt, 3) ?? "CNY"
            let poolRaw = colText(stmt, 4) ?? ""
            let identity = AssetIdentity(key: key, ticker: ticker, marketRaw: marketRaw, currency: currency)
            // 对落库原文做精确比较：us / 两端空白 / 自由文本 / 空串都会收敛（幂等）。
            let marketChanged = AssetIdentity.marketNeedsRewrite(stored: marketRaw, resolved: identity.market)
            if marketChanged || poolRaw != identity.pool.rawValue {
                pending.append((key: key, market: identity.market?.rawValue, pool: identity.pool.rawValue))
            }
        }
        guard !pending.isEmpty else { return }
        try inTransaction {
            let up = try prepared("UPDATE assets SET market = ?, pool = ? WHERE key = ?")
            defer { sqlite3_finalize(up) }
            for p in pending {
                bindText(up, 1, p.market)
                bindText(up, 2, p.pool)
                bindText(up, 3, p.key)
                try stepAndReset(up)
            }
        }
    }

    // MARK: - 策略分组 (ADR 0014)

    public func fetchStrategyGroups() throws -> [StrategyGroup] {
        let sql = "SELECT id, name, icon, sort_order, is_default FROM strategy_groups ORDER BY is_default ASC, sort_order ASC, name ASC"
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        var out: [StrategyGroup] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            let id = colText(stmt, 0) ?? StrategyGroup.defaultId
            out.append(StrategyGroup(
                id: id,
                name: colText(stmt, 1) ?? "",
                icon: colText(stmt, 2) ?? StrategyGroup.defaultIcon,
                sortOrder: colDouble(stmt, 3) ?? 0,
                isDefault: sqlite3_column_int64(stmt, 4) != 0 || id == StrategyGroup.defaultId))
        }
        return out
    }

    private func strategyGroupExists(id: String) throws -> Bool {
        let stmt = try prepared("SELECT 1 FROM strategy_groups WHERE id = ? LIMIT 1")
        defer { sqlite3_finalize(stmt) }
        bindText(stmt, 1, id)
        return sqlite3_step(stmt) == SQLITE_ROW
    }

    private func nextCustomStrategyGroupSortOrder() throws -> Double {
        let stmt = try prepared("SELECT MAX(sort_order) FROM strategy_groups WHERE id != ?")
        defer { sqlite3_finalize(stmt) }
        bindText(stmt, 1, StrategyGroup.defaultId)
        guard sqlite3_step(stmt) == SQLITE_ROW, sqlite3_column_type(stmt, 0) != SQLITE_NULL else { return 0 }
        return sqlite3_column_double(stmt, 0) + 1
    }

    private func ensureDefaultStrategyGroupInTransaction() throws {
        try exec("INSERT OR IGNORE INTO strategy_groups(id, name, icon, sort_order, is_default) VALUES('default', '默认分组', 'folder', 999999, 1)")
    }

    public func ensureDefaultStrategyGroup() throws {
        try ensureDefaultStrategyGroupInTransaction()
    }

    /// 新建/更新策略分组。新建自定义分组未指定 sortOrder（默认 0）时排到已有自定义分组之后、默认分组之前。
    public func upsertStrategyGroup(_ group: StrategyGroup) throws {
        var g = group
        if g.id == StrategyGroup.defaultId {
            g = StrategyGroup.defaultGroup
        } else {
            g.isDefault = false
            if g.icon.isEmpty { g.icon = StrategyGroup.defaultIcon }
            let exists = try strategyGroupExists(id: g.id)
            if !exists && g.sortOrder == 0 {
                g.sortOrder = try nextCustomStrategyGroupSortOrder()
            }
        }
        let stmt = try prepared("""
            INSERT INTO strategy_groups(id, name, icon, sort_order, is_default)
            VALUES(?,?,?,?,?)
            ON CONFLICT(id) DO UPDATE SET
                name=excluded.name, icon=excluded.icon,
                sort_order=excluded.sort_order, is_default=excluded.is_default
            """)
        defer { sqlite3_finalize(stmt) }
        bindText(stmt, 1, g.id)
        bindText(stmt, 2, g.name)
        bindText(stmt, 3, g.icon)
        sqlite3_bind_double(stmt, 4, g.sortOrder)
        sqlite3_bind_int(stmt, 5, g.isDefault ? 1 : 0)
        try stepOnce(stmt)
    }

    /// 删除自定义策略分组；禁止删除默认分组，组内标的先回退到默认分组。
    public func deleteStrategyGroup(id: String) throws {
        guard id != StrategyGroup.defaultId else {
            throw DatabaseError.exec("cannot delete default strategy group")
        }
        try inTransaction {
            let update = try prepared("UPDATE assets SET strategy_group_id = ? WHERE strategy_group_id = ?")
            defer { sqlite3_finalize(update) }
            bindText(update, 1, StrategyGroup.defaultId)
            bindText(update, 2, id)
            try stepAndReset(update)
            let del = try prepared("DELETE FROM strategy_groups WHERE id = ?")
            defer { sqlite3_finalize(del) }
            bindText(del, 1, id)
            try stepAndReset(del)
        }
    }

    /// 按传入 id 顺序批量更新自定义分组的 sort_order（默认分组固定排在最后）。
    public func reorderStrategyGroups(ids: [String]) throws {
        try inTransaction {
            let stmt = try prepared("UPDATE strategy_groups SET sort_order = ? WHERE id = ?")
            defer { sqlite3_finalize(stmt) }
            for (index, id) in ids.enumerated() where id != StrategyGroup.defaultId {
                sqlite3_bind_double(stmt, 1, Double(index))
                bindText(stmt, 2, id)
                try stepAndReset(stmt)
            }
        }
    }

    /// 批量设置标的所属策略分组。
    public func assignAssetsToStrategyGroup(assetKeys: [String], groupId: String) throws {
        let exists: Bool
        if groupId == StrategyGroup.defaultId {
            exists = true
        } else {
            exists = try strategyGroupExists(id: groupId)
        }
        guard exists else {
            throw DatabaseError.exec("unknown strategy group: \(groupId)")
        }
        guard !assetKeys.isEmpty else { return }
        try inTransaction {
            let stmt = try prepared("UPDATE assets SET strategy_group_id = ? WHERE key = ?")
            defer { sqlite3_finalize(stmt) }
            for key in assetKeys {
                bindText(stmt, 1, groupId)
                bindText(stmt, 2, key)
                try stepAndReset(stmt)
            }
        }
    }

    /// 拖动排序 + 跨策略分组归组：单个事务内校验目标分组、更新资产归属，并按全局顺序重写 sort_order。
    /// 只动 assets 表，绝不修改 daily_nav_snapshots 历史快照。
    public func moveAssetToStrategyGroup(assetKey: String, targetGroupId: String, orderedKeys: [String]) throws {
        try inTransaction {
            let exists: Bool
            if targetGroupId == StrategyGroup.defaultId {
                exists = true
            } else {
                exists = try strategyGroupExists(id: targetGroupId)
            }
            guard exists else {
                throw DatabaseError.exec("unknown strategy group: \(targetGroupId)")
            }
            let groupStmt = try prepared("UPDATE assets SET strategy_group_id = ? WHERE key = ?")
            defer { sqlite3_finalize(groupStmt) }
            bindText(groupStmt, 1, targetGroupId)
            bindText(groupStmt, 2, assetKey)
            try stepAndReset(groupStmt)

            let orderStmt = try prepared("UPDATE assets SET sort_order = ? WHERE key = ?")
            defer { sqlite3_finalize(orderStmt) }
            for (index, key) in orderedKeys.enumerated() {
                sqlite3_bind_double(orderStmt, 1, Double(index))
                bindText(orderStmt, 2, key)
                try stepAndReset(orderStmt)
            }
        }
    }

    /// 幂等：把空值 / 指向不存在分组的 assets.strategy_group_id 归回默认分组。
    public func normalizeStrategyGroupAssignments() throws {
        try ensureDefaultStrategyGroupInTransaction()
        try exec("UPDATE assets SET strategy_group_id = 'default' WHERE strategy_group_id IS NULL OR strategy_group_id = '' OR strategy_group_id NOT IN (SELECT id FROM strategy_groups)")
    }

    /// 资产域专用全量覆盖（局域网同步导入）：只动 7 张投资资产表，财务分析 / 快照保持不动。
    public func replaceAssetOnlyData(strategyGroups: [StrategyGroup],
                                     assets: [Asset],
                                     holdings: [Holding],
                                     fxRates: [FxRate],
                                     quotes: [Quote],
                                     dividends: [DividendRecord],
                                     dividendMetas: [DividendFetchMeta],
                                     dailyNavSnapshots: [DailyNavSnapshot] = []) throws {
        try inTransaction {
            for t in ["holdings", "quotes", "fx_rates", "dividends", "dividend_fetch_meta",
                      "assets", "strategy_groups", "daily_nav_snapshots"] {
                try exec("DELETE FROM " + t)
            }

            let gStmt = try prepared("INSERT OR REPLACE INTO strategy_groups(id, name, icon, sort_order, is_default) VALUES(?,?,?,?,?)")
            defer { sqlite3_finalize(gStmt) }
            for g in strategyGroups where !g.id.isEmpty && g.id != StrategyGroup.defaultId {
                bindText(gStmt, 1, g.id)
                bindText(gStmt, 2, g.name)
                bindText(gStmt, 3, g.icon.isEmpty ? StrategyGroup.defaultIcon : g.icon)
                sqlite3_bind_double(gStmt, 4, g.sortOrder)
                sqlite3_bind_int(gStmt, 5, 0)
                try stepAndReset(gStmt)
            }
            try ensureDefaultStrategyGroupInTransaction()

            let validGroups = Set(strategyGroups.map(\.id)).union([StrategyGroup.defaultId])
            let aStmt = try prepared("""
                INSERT OR REPLACE INTO assets(key, name, ticker, market, asset_class, pool, currency, source, fee_rate, sort_order, strategy_group_id)
                VALUES(?,?,?,?,?,?,?,?,?,?,?)
                """)
            defer { sqlite3_finalize(aStmt) }
            for a in assets {
                bindText(aStmt, 1, a.key)
                bindText(aStmt, 2, a.name)
                bindText(aStmt, 3, a.ticker)
                bindText(aStmt, 4, a.market?.rawValue)
                bindText(aStmt, 5, a.assetClass)
                bindText(aStmt, 6, a.pool.rawValue)
                bindText(aStmt, 7, a.currency)
                bindText(aStmt, 8, a.source)
                bindDouble(aStmt, 9, a.feeRate)
                bindDouble(aStmt, 10, a.sortOrder ?? 0)
                bindText(aStmt, 11, validGroups.contains(a.strategyGroupId) ? a.strategyGroupId : StrategyGroup.defaultId)
                try stepAndReset(aStmt)
            }

            let hStmt = try prepared("INSERT OR REPLACE INTO holdings(asset_key, quantity, cost_basis, currency, as_of_date) VALUES(?,?,?,?,?)")
            defer { sqlite3_finalize(hStmt) }
            for h in holdings {
                bindText(hStmt, 1, h.assetKey)
                sqlite3_bind_double(hStmt, 2, h.quantity)
                sqlite3_bind_double(hStmt, 3, h.costBasis)
                bindText(hStmt, 4, h.currency)
                bindText(hStmt, 5, h.asOfDate)
                try stepAndReset(hStmt)
            }

            let fStmt = try prepared("INSERT OR REPLACE INTO fx_rates(currency, rate_to_cny, as_of_date, source) VALUES(?,?,?,?)")
            defer { sqlite3_finalize(fStmt) }
            for r in fxRates {
                bindText(fStmt, 1, r.currency)
                sqlite3_bind_double(fStmt, 2, r.rateToCny)
                bindText(fStmt, 3, r.asOfDate)
                bindText(fStmt, 4, r.source)
                try stepAndReset(fStmt)
            }

            let qStmt = try prepared("INSERT OR REPLACE INTO quotes(asset_key, price, date, currency, source) VALUES(?,?,?,?,?)")
            defer { sqlite3_finalize(qStmt) }
            for q in quotes {
                bindText(qStmt, 1, q.symbol)
                sqlite3_bind_double(qStmt, 2, q.price)
                bindText(qStmt, 3, q.date)
                bindText(qStmt, 4, q.currency ?? "CNY")
                bindText(qStmt, 5, q.source)
                try stepAndReset(qStmt)
            }

            let dStmt = try prepared("INSERT OR REPLACE INTO dividends(asset_key, ex_date, amount, currency, source) VALUES(?,?,?,?,?)")
            defer { sqlite3_finalize(dStmt) }
            for d in dividends {
                bindText(dStmt, 1, d.assetKey)
                bindText(dStmt, 2, d.exDate)
                sqlite3_bind_double(dStmt, 3, d.amount)
                bindText(dStmt, 4, d.currency)
                bindText(dStmt, 5, d.source)
                try stepAndReset(dStmt)
            }

            let mStmt = try prepared("INSERT OR REPLACE INTO dividend_fetch_meta(asset_key, status, source, fetched_at) VALUES(?,?,?,?)")
            defer { sqlite3_finalize(mStmt) }
            for m in dividendMetas {
                bindText(mStmt, 1, m.assetKey)
                bindText(mStmt, 2, m.status.rawValue)
                bindText(mStmt, 3, m.source)
                bindText(mStmt, 4, m.fetchedAt)
                try stepAndReset(mStmt)
            }

            let navStmt = try prepared("""
                INSERT OR REPLACE INTO daily_nav_snapshots(date, invest_market_value, invest_cost,
                    invest_unrealized_gain, domestic_value, overseas_value,
                    strategy_breakdown_json, holdings_baseline_json)
                VALUES(?,?,?,?,?,?,?,?)
                """)
            defer { sqlite3_finalize(navStmt) }
            for s in dailyNavSnapshots {
                bindText(navStmt, 1, s.date)
                sqlite3_bind_double(navStmt, 2, s.investMarketValue)
                sqlite3_bind_double(navStmt, 3, s.investCost)
                sqlite3_bind_double(navStmt, 4, s.investUnrealizedGain)
                sqlite3_bind_double(navStmt, 5, s.domesticValue)
                sqlite3_bind_double(navStmt, 6, s.overseasValue)
                bindText(navStmt, 7, try encodeDailyNavJSON(s.strategies))
                bindText(navStmt, 8, try encodeDailyNavJSON(s.holdingsBaseline))
                try stepAndReset(navStmt)
            }

            try exec("UPDATE assets SET strategy_group_id = 'default' WHERE strategy_group_id IS NULL OR strategy_group_id = '' OR strategy_group_id NOT IN (SELECT id FROM strategy_groups)")
        }
    }

    public func fetchHoldings(asOfDate: String? = nil) throws -> [Holding] {
        var sql = "SELECT id, asset_key, quantity, cost_basis, currency, as_of_date FROM holdings"
        if let d = asOfDate { sql += " WHERE as_of_date = '" + d + "'" }
        sql += " ORDER BY asset_key"
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        var out: [Holding] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            out.append(Holding(
                id: sqlite3_column_int64(stmt, 0),
                assetKey: String(cString: sqlite3_column_text(stmt, 1)),
                quantity: sqlite3_column_double(stmt, 2),
                costBasis: sqlite3_column_double(stmt, 3),
                currency: String(cString: sqlite3_column_text(stmt, 4)),
                asOfDate: String(cString: sqlite3_column_text(stmt, 5))))
        }
        return out
    }

    public func fetchSnapshots() throws -> [Snapshot] {
        let sql = "SELECT id, date, total_value, domestic_value, overseas_value FROM snapshots ORDER BY date"
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        var out: [Snapshot] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            out.append(Snapshot(
                id: sqlite3_column_int64(stmt, 0),
                date: String(cString: sqlite3_column_text(stmt, 1)),
                totalValue: sqlite3_column_double(stmt, 2),
                domesticValue: sqlite3_column_double(stmt, 3),
                overseasValue: sqlite3_column_double(stmt, 4)))
        }
        return out
    }

    public func fetchIncomeSummaries() throws -> [IncomeSummary] {
        let sql = "SELECT id, period, period_end, dividends, realized_pnl, source FROM income_periods ORDER BY period_end"
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        var out: [IncomeSummary] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            let periodRaw = String(cString: sqlite3_column_text(stmt, 1))
            out.append(IncomeSummary(
                id: sqlite3_column_int64(stmt, 0),
                period: FinancialPeriod(rawValue: periodRaw) ?? .quarter,
                periodEnd: String(cString: sqlite3_column_text(stmt, 2)),
                dividends: sqlite3_column_double(stmt, 3),
                realizedPnl: sqlite3_column_double(stmt, 4),
                source: colText(stmt, 5)))
        }
        return out
    }

    public func upsertIncomeSummaries(_ items: [IncomeSummary]) throws {
        try inTransaction {
            let stmt = try prepared("INSERT OR REPLACE INTO income_periods(period, period_end, dividends, realized_pnl, source) VALUES(?,?,?,?,?)")
            defer { sqlite3_finalize(stmt) }
            for f in items {
                bindText(stmt, 1, f.period.rawValue)
                bindText(stmt, 2, f.periodEnd)
                sqlite3_bind_double(stmt, 3, f.dividends)
                sqlite3_bind_double(stmt, 4, f.realizedPnl)
                bindText(stmt, 5, f.source)
                try stepAndReset(stmt)
            }
        }
    }

    /// Delete one income summary record by id (财务分析 editing).
    public func deleteIncomeSummary(id: Int64) throws {
        try exec("DELETE FROM income_periods WHERE id = " + String(id))
    }

    // MARK: 能力4 — quarterly_reports (逐季度财务分析底稿)

    public func fetchQuarterlyReports() throws -> [QuarterlyReport] {
        let sql = "SELECT id, period_end, market_value, total_cost, interest_domestic, interest_overseas, dividend_domestic, dividend_overseas, capital_gain_domestic, capital_gain_overseas, taxes, source FROM quarterly_reports ORDER BY period_end"
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        var out: [QuarterlyReport] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            func col(_ i: Int32) -> Double? {
                sqlite3_column_type(stmt, i) == SQLITE_NULL ? nil : sqlite3_column_double(stmt, i)
            }
            out.append(QuarterlyReport(
                id: sqlite3_column_int64(stmt, 0),
                periodEnd: String(cString: sqlite3_column_text(stmt, 1)),
                marketValue: col(2),
                totalCost: col(3),
                interestDomestic: col(4),
                interestOverseas: col(5),
                dividendDomestic: col(6),
                dividendOverseas: col(7),
                capitalGainDomestic: col(8),
                capitalGainOverseas: col(9),
                taxes: col(10),
                source: colText(stmt, 11)))
        }
        return out
    }

    /// Upsert by period_end (一列一季, 手动字段录入后可反复修改).
    public func upsertQuarterlyReports(_ items: [QuarterlyReport]) throws {
        try inTransaction {
            let stmt = try prepared("""
                INSERT INTO quarterly_reports(period_end, market_value, total_cost, interest_domestic,
                    interest_overseas, dividend_domestic, dividend_overseas, capital_gain_domestic,
                    capital_gain_overseas, taxes, source)
                VALUES(?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(period_end) DO UPDATE SET
                    market_value=excluded.market_value, total_cost=excluded.total_cost,
                    interest_domestic=excluded.interest_domestic, interest_overseas=excluded.interest_overseas,
                    dividend_domestic=excluded.dividend_domestic, dividend_overseas=excluded.dividend_overseas,
                    capital_gain_domestic=excluded.capital_gain_domestic, capital_gain_overseas=excluded.capital_gain_overseas,
                    taxes=excluded.taxes, source=excluded.source
                """)
            defer { sqlite3_finalize(stmt) }
            for q in items {
                bindText(stmt, 1, q.periodEnd)
                bindOptDouble(stmt, 2, q.marketValue)
                bindOptDouble(stmt, 3, q.totalCost)
                bindOptDouble(stmt, 4, q.interestDomestic)
                bindOptDouble(stmt, 5, q.interestOverseas)
                bindOptDouble(stmt, 6, q.dividendDomestic)
                bindOptDouble(stmt, 7, q.dividendOverseas)
                bindOptDouble(stmt, 8, q.capitalGainDomestic)
                bindOptDouble(stmt, 9, q.capitalGainOverseas)
                bindOptDouble(stmt, 10, q.taxes)
                bindText(stmt, 11, q.source)
                try stepAndReset(stmt)
            }
        }
    }

    public func deleteQuarterlyReport(periodEnd: String) throws {
        let stmt = try prepared("DELETE FROM quarterly_reports WHERE period_end = ?")
        defer { sqlite3_finalize(stmt) }
        bindText(stmt, 1, periodEnd)
        try stepAndReset(stmt)
    }

    /// Rename a quarter column (change its period_end); no-op conflict if target exists.
    public func renameQuarterlyReport(from oldEnd: String, to newEnd: String) throws {
        let stmt = try prepared("UPDATE quarterly_reports SET period_end = ? WHERE period_end = ? AND NOT EXISTS(SELECT 1 FROM quarterly_reports WHERE period_end = ?)")
        defer { sqlite3_finalize(stmt) }
        bindText(stmt, 1, newEnd)
        bindText(stmt, 2, oldEnd)
        bindText(stmt, 3, newEnd)
        try stepAndReset(stmt)
    }

    /// Bind an optional Double as NULL when nil (manual field not yet filled).
    private func bindOptDouble(_ stmt: OpaquePointer?, _ idx: Int32, _ v: Double?) {
        if let v { sqlite3_bind_double(stmt, idx, v) } else { sqlite3_bind_null(stmt, idx) }
    }

    @discardableResult
    public func insertRun(_ run: OptimizationRun) throws -> Int64 {
        let stmt = try prepared("INSERT INTO optimization_runs(started_at, finished_at, status, params_hash, result_json, log_path) VALUES(?,?,?,?,?,?)")
        defer { sqlite3_finalize(stmt) }
        bindText(stmt, 1, run.startedAt)
        bindText(stmt, 2, run.finishedAt)
        bindText(stmt, 3, run.status)
        bindText(stmt, 4, run.paramsHash)
        bindText(stmt, 5, run.resultJSON)
        bindText(stmt, 6, run.logPath)
        try stepOnce(stmt)
        return sqlite3_last_insert_rowid(db)
    }

    public func updateRun(id: Int64, finishedAt: String?, status: String, resultJSON: String?) throws {
        let stmt = try prepared("UPDATE optimization_runs SET finished_at = ?, status = ?, result_json = ? WHERE id = ?")
        defer { sqlite3_finalize(stmt) }
        bindText(stmt, 1, finishedAt)
        bindText(stmt, 2, status)
        bindText(stmt, 3, resultJSON)
        sqlite3_bind_int64(stmt, 4, id)
        try stepOnce(stmt)
    }

    public func insertLog(runID: Int64, seq: Int, step: String, message: String, level: String, ts: String) throws {
        let stmt = try prepared("INSERT INTO optimization_logs(run_id, seq, step, message, level, ts) VALUES(?,?,?,?,?,?)")
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_int64(stmt, 1, runID)
        sqlite3_bind_int(stmt, 2, Int32(seq))
        bindText(stmt, 3, step)
        bindText(stmt, 4, message)
        bindText(stmt, 5, level)
        bindText(stmt, 6, ts)
        try stepOnce(stmt)
    }

    public func fetchRuns(limit: Int = 20) throws -> [OptimizationRun] {
        let sql = "SELECT id, started_at, finished_at, status, params_hash, result_json, log_path FROM optimization_runs ORDER BY id DESC LIMIT " + String(limit)
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        var out: [OptimizationRun] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            let r = OptimizationRun(
                id: sqlite3_column_int64(stmt, 0),
                startedAt: String(cString: sqlite3_column_text(stmt, 1)),
                finishedAt: colText(stmt, 2),
                status: String(cString: sqlite3_column_text(stmt, 3)),
                paramsHash: colText(stmt, 4),
                resultJSON: colText(stmt, 5),
                logPath: colText(stmt, 6))
            out.append(r)
        }
        return out
    }

    public func fetchLogs(runID: Int64) throws -> [OptimizationLogEntry] {
        let sql = "SELECT id, run_id, seq, step, message, level, ts FROM optimization_logs WHERE run_id = ? ORDER BY seq"
        let stmt = try prepared(sql)
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_int64(stmt, 1, runID)
        var out: [OptimizationLogEntry] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            out.append(OptimizationLogEntry(
                id: sqlite3_column_int64(stmt, 0),
                runID: sqlite3_column_int64(stmt, 1),
                seq: Int(sqlite3_column_int(stmt, 2)),
                step: String(cString: sqlite3_column_text(stmt, 3)),
                message: String(cString: sqlite3_column_text(stmt, 4)),
                level: String(cString: sqlite3_column_text(stmt, 5)),
                ts: String(cString: sqlite3_column_text(stmt, 6))))
        }
        return out
    }
}

extension Database {
    /// 聚合查询与 Repository 同源（供只持有 Database 的调用方使用）。
    public func fetchStrategyGroupSummaries() throws -> [StrategyGroupSummary] {
        try Repository(db: self).fetchStrategyGroupSummaries()
    }
}
