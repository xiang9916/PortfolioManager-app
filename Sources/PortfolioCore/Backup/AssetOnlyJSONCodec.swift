import Foundation

/// 局域网同步 / 资产专用备份 JSON 的编解码（ADR 0015）。
/// 只包含双端共有的 7 张投资资产表，不携带财务分析 / 快照。
enum AssetOnlyJSONCodec {
    static func currentDeviceName() -> String {
        let localized = Host.current().localizedName ?? ""
        if !localized.isEmpty { return localized }
        let host = ProcessInfo.processInfo.hostName
        return host.isEmpty ? "Mac" : host
    }

    static func exportedAtString(_ date: Date = Date()) -> String {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime]
        return formatter.string(from: date)
    }

    static func asDouble(_ v: Any?) -> Double? {
        guard let v = v else { return nil }
        if let d = v as? Double { return d }
        if let n = v as? NSNumber { return n.doubleValue }
        if let s = v as? String { return Double(s) }
        return nil
    }

    static func asInt(_ v: Any?) -> Int? {
        guard let v = v else { return nil }
        if let i = v as? Int { return i }
        if let n = v as? NSNumber { return n.intValue }
        if let s = v as? String { return Int(s) }
        return nil
    }

    static func asString(_ v: Any?) -> String? {
        guard let v = v, !(v is NSNull) else { return nil }
        return v as? String
    }

    static func asBool(_ v: Any?) -> Bool {
        if let b = v as? Bool { return b }
        if let n = v as? NSNumber { return n.boolValue }
        if let s = v as? String {
            let lower = s.lowercased()
            return lower == "1" || lower == "true" || lower == "yes"
        }
        return false
    }

    private static let knownTables = [
        "strategy_groups", "assets", "holdings", "quotes", "fx_rates",
        "dividends", "dividend_fetch_meta"
    ]

    private static func validateRoot(_ data: Data) throws -> [String: Any] {
        guard let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
            throw DatabaseError.exec("invalid asset-only JSON root (expected object)")
        }
        guard let version = asInt(obj["schema_version"]) else {
            throw DatabaseError.exec("invalid asset-only JSON: missing schema_version")
        }
        guard version >= 1, version <= Schema.version else {
            throw DatabaseError.exec("unsupported asset-only schema_version: \(version)")
        }
        for table in knownTables {
            if let value = obj[table], !(value is [Any]) {
                throw DatabaseError.exec("invalid asset-only JSON: \(table) must be an array")
            }
        }
        return obj
    }

    static func preview(_ data: Data) throws -> AssetSyncPreview {
        let obj = try validateRoot(data)
        let assets = obj["assets"] as? [[String: Any]] ?? []
        let holdings = obj["holdings"] as? [[String: Any]] ?? []
        let groups = obj["strategy_groups"] as? [[String: Any]] ?? []
        return AssetSyncPreview(
            deviceName: asString(obj["device_name"]) ?? "",
            exportedAt: asString(obj["exported_at"]) ?? "",
            assetCount: assets.count,
            holdingCount: holdings.count,
            strategyGroupCount: groups.isEmpty ? 1 : groups.count)
    }

    struct Parsed {
        let strategyGroups: [StrategyGroup]
        let assets: [Asset]
        let holdings: [Holding]
        let fxRates: [FxRate]
        let quotes: [Quote]
        let dividends: [DividendRecord]
        let dividendMetas: [DividendFetchMeta]
    }

    static func parseStrategyGroups(_ rows: [[String: Any]]) -> [StrategyGroup] {
        var out: [StrategyGroup] = []
        for r in rows {
            guard let id = asString(r["id"]), let name = asString(r["name"]) else { continue }
            out.append(StrategyGroup(
                id: id,
                name: name,
                icon: asString(r["icon"]) ?? StrategyGroup.defaultIcon,
                sortOrder: asDouble(r["sort_order"]) ?? 0,
                isDefault: asBool(r["is_default"]) || id == StrategyGroup.defaultId))
        }
        return out
    }

    static func parseAssets(_ rows: [[String: Any]]) -> [Asset] {
        var out: [Asset] = []
        for r in rows {
            guard let key = asString(r["key"]), let name = asString(r["name"]) else { continue }
            let ticker = asString(r["ticker"])
            let currency = asString(r["currency"]) ?? "CNY"
            let marketRaw = asString(r["market"])
            let identity = AssetIdentity(key: key, ticker: ticker,
                                         marketRaw: marketRaw, currency: currency)
            let groupRaw = asString(r["strategy_group_id"]) ?? ""
            let groupId = groupRaw.isEmpty ? StrategyGroup.defaultId : groupRaw
            out.append(Asset(
                key: key, name: name, ticker: ticker,
                market: identity.market,
                assetClass: asString(r["asset_class"]),
                pool: identity.pool,
                currency: currency,
                source: asString(r["source"]),
                feeRate: asDouble(r["fee_rate"]),
                sortOrder: asDouble(r["sort_order"]),
                strategyGroupId: groupId))
        }
        return out
    }

    static func parseHoldings(_ rows: [[String: Any]]) -> [Holding] {
        var out: [Holding] = []
        for r in rows {
            guard let key = asString(r["asset_key"]) else { continue }
            out.append(Holding(assetKey: key,
                               quantity: asDouble(r["quantity"]) ?? 0,
                               costBasis: asDouble(r["cost_basis"]) ?? 0,
                               currency: asString(r["currency"]) ?? "CNY",
                               asOfDate: asString(r["as_of_date"]) ?? ""))
        }
        return out
    }

    static func parseFxRates(_ rows: [[String: Any]]) -> [FxRate] {
        var out: [FxRate] = []
        for r in rows {
            guard let ccy = asString(r["currency"]) else { continue }
            out.append(FxRate(currency: ccy,
                              rateToCny: asDouble(r["rate_to_cny"]) ?? 0,
                              asOfDate: asString(r["as_of_date"]) ?? "",
                              source: asString(r["source"])))
        }
        return out
    }

    static func parseQuotes(_ rows: [[String: Any]]) -> [Quote] {
        var out: [Quote] = []
        for r in rows {
            guard let key = asString(r["asset_key"]) else { continue }
            out.append(Quote(symbol: key,
                             price: asDouble(r["price"]) ?? 0,
                             currency: asString(r["currency"]),
                             date: asString(r["date"]) ?? "",
                             source: asString(r["source"]) ?? ""))
        }
        return out
    }

    static func parseDividends(_ rows: [[String: Any]]) -> [DividendRecord] {
        var out: [DividendRecord] = []
        for r in rows {
            guard let key = asString(r["asset_key"]),
                  let ex = asString(r["ex_date"]) else { continue }
            out.append(DividendRecord(
                assetKey: key, exDate: ex,
                amount: asDouble(r["amount"]) ?? 0,
                currency: asString(r["currency"]) ?? "CNY",
                source: asString(r["source"]) ?? "backup"))
        }
        return out
    }

    static func parseDividendMetas(_ rows: [[String: Any]]) -> [DividendFetchMeta] {
        var out: [DividendFetchMeta] = []
        for r in rows {
            guard let key = asString(r["asset_key"]) else { continue }
            let status = DividendFetchStatus(rawValue: asString(r["status"]) ?? "") ?? .ok
            out.append(DividendFetchMeta(
                assetKey: key, status: status,
                source: asString(r["source"]),
                fetchedAt: asString(r["fetched_at"]) ?? ""))
        }
        return out
    }

    static func parse(_ data: Data) throws -> Parsed {
        let obj = try validateRoot(data)
        let groupRows = obj["strategy_groups"] as? [[String: Any]] ?? []
        let assetRows = obj["assets"] as? [[String: Any]] ?? []
        return Parsed(
            strategyGroups: parseStrategyGroups(groupRows),
            assets: parseAssets(assetRows),
            holdings: parseHoldings(obj["holdings"] as? [[String: Any]] ?? []),
            fxRates: parseFxRates(obj["fx_rates"] as? [[String: Any]] ?? []),
            quotes: parseQuotes(obj["quotes"] as? [[String: Any]] ?? []),
            dividends: parseDividends(obj["dividends"] as? [[String: Any]] ?? []),
            dividendMetas: parseDividendMetas(obj["dividend_fetch_meta"] as? [[String: Any]] ?? []))
    }
}
