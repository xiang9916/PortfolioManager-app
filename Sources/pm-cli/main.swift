import Foundation
import PortfolioCore

func selfTest() -> Int32 {
    let json = """
    {"generated_at":"2026-08-19T11:39:28Z",
     "portfolio":{"expected_return":0.1,"volatility":0.123935,"sharpe":0.605155,"worst_year_95":-0.142913},
     "assets":[{"key":"AAPL","name":"Apple Inc.","weight":0.341465,"expected_return":0.1204,"volatility":0.2042,"sharpe":0.467189}],
     "benchmark":{"expected_return":0.084597,"volatility":0.140774,"sharpe":0.423355,"worst_year_95":-0.19132,"portfolio_alpha":0.025423,"portfolio_beta":0.831857,"volatility_reduction":0.016839,"worst_year_improvement":0.048407,"weights":{"domestic_CSI300":0.2197,"overseas_SP500":0.7803}}}
    """
    do {
        let decoder = JSONDecoder()
        decoder.keyDecodingStrategy = .convertFromSnakeCase
        let r = try decoder.decode(OptimizationResult.self, from: json.data(using: .utf8)!)
        let ok = r.assets.count == 1
            && r.assets[0].key == "AAPL"
            && abs(r.portfolio.expectedReturn - 0.1) < 1e-9
            && abs((r.benchmark?.portfolioAlpha ?? 0) - 0.025423) < 1e-9
        print(ok ? "SELF-TEST PASS" : "SELF-TEST FAIL")
        return ok ? 0 : 1
    } catch {
        print("SELF-TEST FAIL: \(error)")
        return 1
    }
}

func sidecar() -> PythonSidecar {
    let fm = FileManager.default
    let cwd = fm.currentDirectoryPath
    let scripts = URL(fileURLWithPath: cwd).appendingPathComponent("Optimizer/scripts")
    let interpreter = URL(fileURLWithPath: cwd).appendingPathComponent("Optimizer/.venv/bin/python3").path
    return PythonSidecar(interpreterPath: interpreter, scriptsDir: scripts,
                         currentDirectoryURL: URL(fileURLWithPath: cwd))
}

/// 安装版 App (AppPaths.isBundled) 只认
/// `~/Library/Application Support/PortfolioManager/extract_app.json`, 而本命令生成在仓库
/// `tmp/` —— 以前必须手动拷贝, 忘拷就表现为"点运行没反应"。这里顺手安装一份。
/// 路径与 AppStore.AppPaths.supportDir() 一致 (pm-cli 只依赖 PortfolioCore, 无法直接引用)。
func installExtractForApp(_ data: Data) -> URL? {
    guard let support = FileManager.default.urls(for: .applicationSupportDirectory,
                                                 in: .userDomainMask).first else { return nil }
    let dir = support.appendingPathComponent("PortfolioManager", isDirectory: true)
    do {
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let dst = dir.appendingPathComponent("extract_app.json")
        try data.write(to: dst, options: .atomic)
        return dst
    } catch {
        return nil
    }
}

func runExtract(sourcePath: String) -> Int32 {
    do {
        let outPath = "tmp/extract_app.json"
        try FileManager.default.createDirectory(atPath: "tmp", withIntermediateDirectories: true)
        let sc = sidecar()
        try sc.run(script: "extract_portfolio.py", args: [sourcePath, "--json", outPath])
        let data = try Data(contentsOf: URL(fileURLWithPath: outPath))
        if let obj = try JSONSerialization.jsonObject(with: data) as? [String: Any] {
            print("提取成功")
            print("  总市值: \(obj["total_value"] ?? "?")")
            print("  境内: \(obj["domestic_value"] ?? "?")  境外: \(obj["overseas_value"] ?? "?")")
            print("  pool_mode: \(obj["pool_mode"] ?? "?")")
            if let warnings = obj["warnings"] as? [String] {
                for w in warnings { print("  警告: \(w)") }
            }
        }
        if let dst = installExtractForApp(data) {
            print("  已同步给 App: \(dst.path)")
        } else {
            FileHandle.standardError.write(
                "提示: 未能写入 Application Support, 安装版 App 需手动拷贝 extract_app.json\n"
                    .data(using: .utf8)!)
        }
        return 0
    } catch {
        FileHandle.standardError.write("提取失败: \(error)\n".data(using: .utf8)!)
        return 1
    }
}

// Swift 6 strict-concurrency-safe async bridge for a CLI.
final class AsyncResult: @unchecked Sendable {
    var error: String?
}

func runAsync(_ body: @escaping @Sendable () async throws -> Void) -> Int32 {
    let sem = DispatchSemaphore(value: 0)
    let result = AsyncResult()
    Task {
        do { try await body() }
        catch { result.error = String(describing: error) }
        sem.signal()
    }
    sem.wait()
    if let e = result.error {
        FileHandle.standardError.write("错误: \(e)\n".data(using: .utf8)!)
        return 1
    }
    return 0
}

MITNCLicenseGuard.enforce()
let args = CommandLine.arguments
if args.count >= 2 && args[1] == "--self-test" { exit(selfTest()) }
if args.count >= 3 && args[1] == "fetch" {
    let sourceName = args[2]
    let symbol = args.count >= 4 ? args[3] : "AAPL"
    exit(runAsync {
        let source: any DataSource = sourceName == "fund" ? EastmoneySource() : YahooFinanceSource()
        let hist = try await source.fetchHistory(symbol: symbol)
        print("来源 \(source.name)  标的 \(symbol)  共 \(hist.count) 个数据点 (history)")
        for p in hist.suffix(3) { print("  \(p.date)  \(p.close)") }
        if let q = try? await source.fetchQuote(symbol: symbol) {
            print("报价 (quote): \(q.price) @ \(q.date) [\(q.currency ?? "?")]")
        }
    })
}
/// 行情 + 股息同步（与 App 共用 Core 的 `MarketDataSync`）。
///
/// 改造前这里是一套独立实现：只写 `prices`、不写 `quotes`（于是市值不会变）、不抓股息
/// （于是股息率不会变），还会写一条写死的 snapshot。现在 App 与 CLI 走同一份实现（ADR 0011）。
@MainActor
func runRefresh(dbPath: String, keys: [String]) async -> Int32 {
    do {
        let db = try Database(path: dbPath)
        let metas = (try? db.fetchDividendFetchMetas()) ?? [:]
        let now = Date()
        var targets: [SyncPlan.Target] = []
        for key in keys {
            guard let feed = AssetFeedResolver.feed(key: key, ticker: nil) else {
                print("  未知标的: \(key)"); continue
            }
            let source: any DataSource = feed.kind == .fund ? EastmoneySource() : YahooFinanceSource()
            let skip = metas[key].map { MarketDataSync.cacheIsFresh($0, now: now) } ?? false
            targets.append(SyncPlan.Target(assetKey: key, source: source,
                                           symbol: feed.symbol, skipDividends: skip))
        }
        let plan = SyncPlan(targets: targets,
                            dividendYears: MarketDataSync.dividendYears(now: now), now: now)
        let report = await MarketDataSync.run(plan, into: db)
        for t in targets {
            print("  \(t.assetKey) (\(t.symbol)): \(report.pointCounts[t.assetKey] ?? 0) 点")
        }
        print("共写入 \(report.pricePointCount) 个价格点 → \(dbPath)")
        if !report.failedAssetKeys.isEmpty {
            print("  抓取/落库失败: \(report.failedAssetKeys.joined(separator: ", "))")
        }
        print("prices 表行数: \(db.count(table: "prices"))  snapshots 表行数: \(db.count(table: "snapshots"))")
        return 0
    } catch {
        FileHandle.standardError.write("刷新失败: \(error)\n".data(using: .utf8)!)
        return 1
    }
}

if args.count >= 2 && args[1] == "refresh" {
    let dbPath = args.count >= 3 ? args[2] : "tmp/portfolio.db"
    let keys = args.count >= 4 ? Array(args[3...]) : ["VTV", "GOOG", "O_GOLD", "O_BTC", "D_CN_QDII_STOCK"]
    exit(runAsync {
        // Database 在 MainActor 上创建并只在同步器内部串行使用（不跨 actor 传非 Sendable 对象）。
        let code = await runRefresh(dbPath: dbPath, keys: keys)
        if code != 0 { exit(code) }
    })
}
if args.count >= 2 && args[1] == "import" {
    let dbPath = args.count >= 3 ? args[2] : "tmp/portfolio.db"
    let extractPath = args.count >= 4 ? args[3] : "tmp/extract_app.json"
    do {
        let db = try Database(path: dbPath)
        try PortfolioImporter.importExtract(url: URL(fileURLWithPath: extractPath), into: db, asOfDate: "2026-08-20")
        print("导入完成: assets=" + String(db.count(table: "assets")) +
              " holdings=" + String(db.count(table: "holdings")) +
              " snapshots=" + String(db.count(table: "snapshots")))
        exit(0)
    } catch {
        FileHandle.standardError.write("导入失败: \(error)\n".data(using: .utf8)!)
        exit(1)
    }
}
if args.count >= 2 && (args[1] == "backup" || args[1] == "list" || args[1] == "restore" || args[1] == "export" || args[1] == "import-json" || args[1] == "export-csv" || args[1] == "daily-backup") {
    let dbPath = args.count >= 3 ? args[2] : "tmp/portfolio.db"
    let backupDir = URL(fileURLWithPath: "tmp/backups")
    do {
        let db = try Database(path: dbPath)
        let bm = BackupManager(db: db, backupDir: backupDir)
        switch args[1] {
        case "backup":
            let dest = try bm.createBackup()
            print("已备份: " + dest.lastPathComponent)
        case "list":
            let items = bm.listBackups()
            print("备份(" + String(items.count) + "):")
            for u in items { print("  " + u.lastPathComponent) }
        case "restore":
            guard args.count >= 4 else { print("用法: pm-cli restore <db> <backup.db>"); exit(1) }
            try bm.restore(from: URL(fileURLWithPath: args[3]))
            print("已回滚到: " + args[3])
        case "export":
            let out = URL(fileURLWithPath: args.count >= 4 ? args[3] : "tmp/export.json")
            try bm.exportJSON(to: out)
            print("已导出: " + out.path)
        case "import-json":
            guard args.count >= 4 else { print("用法: pm-cli import-json <db> <export.json> [--clear-assets] [--clear-financials]"); exit(1) }
            let clearAssets = args.contains("--clear-assets")
            let clearFinancials = args.contains("--clear-financials")
            try bm.importJSON(from: URL(fileURLWithPath: args[3]),
                              clearAssets: clearAssets, clearFinancials: clearFinancials)
            print("已导入: " + args[3])
        case "export-csv":
            let csv = URL(fileURLWithPath: args.count >= 4 ? args[3] : "tmp/holdings.csv")
            try bm.exportCSV(to: csv)
            print("已导出 CSV: " + csv.path)
        case "daily-backup":
            if let dest = try bm.ensureDailyBackup() {
                print("已创建每日备份: " + dest.lastPathComponent)
            } else {
                print("今日已有备份，跳过")
            }
        default: break
        }
        exit(0)
    } catch {
        FileHandle.standardError.write("失败: \(error)\n".data(using: .utf8)!)
        exit(1)
    }
}
if args.count >= 2 && args[1] == "extract" {
    guard args.count >= 3 else {
        FileHandle.standardError.write("用法: pm-cli extract <表格文件路径>\n".data(using: .utf8)!)
        exit(1)
    }
    exit(runExtract(sourcePath: args[2]))
}
if args.count >= 2 && args[1] == "summarize" && args.count >= 3 {
    do {
        let r = try ResultImporter.decode(url: URL(fileURLWithPath: args[2]))
        print(ResultImporter.summarize(r))
        exit(0)
    } catch { FileHandle.standardError.write("解析失败: \(error)\n".data(using: .utf8)!); exit(1) }
}
if args.count >= 2 && args[1] == "optimize" {
    let extractJSON = args.count >= 3 ? args[2] : "tmp/extract_app.json"
    let dbPath = "tmp/portfolio.db"
    var totalAssets: Double? = nil
    var testTickers: [String]? = nil
    var testClass = "active"
    for i in 2..<args.count where args[i] == "--total-assets" && i + 1 < args.count {
        totalAssets = Double(args[i + 1])
    }
    for i in 2..<args.count where args[i] == "--test-class" && i + 1 < args.count {
        testClass = args[i + 1].lowercased()
    }
    for i in 2..<args.count where args[i] == "--test-tickers" && i + 1 < args.count {
        testTickers = args[i + 1].split(whereSeparator: { ",，;； \t".contains($0) })
            .map { $0.uppercased() }
    }
    do {
        let db = try Database(path: dbPath)
        let svc = OptimizationService(db: db, sidecar: sidecar(), logsDir: URL(fileURLWithPath: "tmp/optimizer_logs"))
        // CLI 一次性运行: 优化结束即删除联网管线临时文件 (App 内则等关闭优化器再删)。
        // 注意 exit() 不执行 defer, 必须在每个退出点显式清理。
        let out = try svc.runSync(extractJSON: URL(fileURLWithPath: extractJSON), totalAssets: totalAssets,
                                  testTickers: testTickers, testClass: testClass)
        OptimizationService.cleanupWorkDir()
        if let r = out.result {
            print("优化完成 (run \(out.runID)):")
            print("  预期收益: \(String(format: "%.2f%%", r.portfolio.expectedReturn * 100))")
            print("  波动: \(String(format: "%.2f%%", r.portfolio.volatility * 100))")
            print("  夏普: \(String(format: "%.3f", r.portfolio.sharpe))")
            for a in r.assets { print(String(format: "  %-8@ %-32@ %6.2f%%", a.key, a.name, a.weight * 100)) }
            if let ta = r.testAssets, !ta.isEmpty {
                print("  测试标的估算参数:")
                for e in ta {
                    print(String(format: "    %@ μ=%.2f%% σ=%.2f%% n=%d (%@/%@)",
                                 e.ticker, e.mu * 100, e.vol * 100, e.nDays, e.source, e.pool))
                }
            }
            print("步骤日志: \(out.logPath)")
            if let ws = r.warnings, !ws.isEmpty {
                print("  优化器提示 (\(ws.count)):")
                for w in ws { print("    · \(w)") }
            }
        } else {
            FileHandle.standardError.write(("优化失败: " + (out.error ?? "未知")).data(using: .utf8)!)
            exit(1)
        }
        exit(0)
    } catch {
        OptimizationService.cleanupWorkDir()
        FileHandle.standardError.write(("优化失败: " + String(describing: error)).data(using: .utf8)!)
        exit(1)
    }
}

if args.count >= 2 && args[1] == "overview" {
    let dbPath = args.count >= 3 ? args[2] : "tmp/portfolio.db"
    do {
        let db = try Database(path: dbPath)
        let repo = Repository(db: db)
        let alloc = try repo.fetchAllocation()
        let perf = try repo.fetchPerformance()
        print("总市值: \(alloc.totalValue)")
        print("境内: \(alloc.domesticValue)  境外: \(alloc.overseasValue)")
        print("总成本: \(alloc.totalCost)")
        print("境内成本: \(alloc.domesticCost)  境外成本: \(alloc.overseasCost)")
        print("配置 (按资产类别):")
        for s in alloc.slices {
            print(String(format: "  %-20@ %12.0f  %6.2f%%", s.assetClass, s.value, s.weight * 100))
        }
        let sm = perf.summary
        print("历史表现: 总收益 \(String(format: "%.2f%%", sm.totalReturn * 100))  年化波动 \(String(format: "%.2f%%", sm.annualizedVolatility * 100))  最大回撤 \(String(format: "%.2f%%", sm.maxDrawdown * 100))  (\(perf.points.count) 点)")
        exit(0)
    } catch {
        FileHandle.standardError.write(("overview 失败: " + String(describing: error)).data(using: .utf8)!)
        exit(1)
    }
}

if args.count >= 2 && args[1] == "financials" {
    let dbPath = args.count >= 3 ? args[2] : "tmp/portfolio.db"
    do {
        let db = try Database(path: dbPath)
        let repo = Repository(db: db)
        let fa = try repo.fetchFinancialAnalysis()
        print("财务分析:")
        print("  资产结构: 原始本金 \(fa.originalPrincipal) 实盈实亏 \(fa.realizedPnl) 本金 \(fa.principal) 市值 \(fa.marketValue)")
        print("           未实现资本利得 \(fa.unrealizedPnl) 收益率(实盈/原始本金) \(String(format: "%.2f%%", fa.returnRate * 100))")
        print("  收益结构: 股息 \(fa.totalDividends) 交易损益 \(fa.totalRealizedPnl) 合计收益 \(fa.totalIncome) 合计收益率 \(String(format: "%.2f%%", fa.totalReturnRate * 100))")
        print("  期间明细 (\(fa.periods.count) 条):")
        for f in fa.periods {
            print("    \(f.period.rawValue) \(f.periodEnd) 股息=\(f.dividends) 交易损益=\(f.realizedPnl)")
        }
        exit(0)
    } catch {
        FileHandle.standardError.write(("financials 失败: " + String(describing: error)).data(using: .utf8)!)
        exit(1)
    }
}

print("用法:")
print("  pm-cli summarize <portfolio_result.json>")
print("  pm-cli extract <表格文件路径>")
print("  pm-cli fetch <yahoo|fund> [symbol]")
print("  pm-cli optimize [extract.json] [--total-assets N]")
print("      --test-tickers A,B   临时测试标的（逗号分隔）")
print("      --test-class C       测试标的类别：broad=宽基/大类（50% 历史 + 50% 先验，全历史窗口）")
print("                           strategy=策略指数（67% 历史 + 33% 先验，20 年窗口）")
print("                           active=个股/主动（100% 历史，10 年窗口）；缺省 active")
print("                           类别只决定 μ 的估计方法与历史窗口；μ/σ 护栏对所有类别相同：")
print("                           μ 截断 -10~30%、σ 套 1~60%（>60% 截断，>150% 丢弃）。")
print("                           测试标的没有登记先验，选 broad/strategy 会退化为纯历史并给出提示。")
print("  pm-cli overview [db]")
print("  pm-cli financials [db]")
print("  pm-cli backup [db] / list [db] / restore <db> <backup.db>")
print("  pm-cli export [db] [out.json] / import-json <db> <export.json> [--clear-assets] [--clear-financials]")
print("  pm-cli export-csv [db] [out.csv] / daily-backup [db]")
print("  pm-cli --self-test")
exit(1)
