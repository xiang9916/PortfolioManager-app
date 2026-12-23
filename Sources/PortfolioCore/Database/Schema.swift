/// Central schema version. Bump on every breaking change; migrations bring old DBs forward.
public enum Schema {
    public static let version: Int = 12

    /// Ordered migrations: apply each version's statements in sequence to bring an
    /// existing DB forward (capability 3: forward compatibility). Version 1 = initial schema.
    public static let migrations: [(version: Int, statements: [String])] = [
        (1, [
        // version meta (capability 3: forward compatibility)
        """
        CREATE TABLE IF NOT EXISTS schema_meta (
            key TEXT PRIMARY KEY,
            value TEXT NOT NULL
        );
        """,
        """
        CREATE TABLE IF NOT EXISTS assets (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            key TEXT NOT NULL UNIQUE,
            name TEXT NOT NULL,
            ticker TEXT,
            market TEXT,
            asset_class TEXT,
            pool TEXT NOT NULL,
            currency TEXT NOT NULL DEFAULT 'CNY',
            source TEXT,
            fee_rate REAL
        );
        """,
        """
        CREATE TABLE IF NOT EXISTS holdings (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            asset_key TEXT NOT NULL,
            quantity REAL NOT NULL,
            cost_basis REAL NOT NULL,
            value_cny REAL NOT NULL,
            as_of_date TEXT NOT NULL,
            FOREIGN KEY(asset_key) REFERENCES assets(key)
        );
        """,
        """
        CREATE TABLE IF NOT EXISTS snapshots (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            date TEXT NOT NULL UNIQUE,
            total_value REAL NOT NULL,
            domestic_value REAL NOT NULL,
            overseas_value REAL NOT NULL
        );
        """,
        """
        CREATE TABLE IF NOT EXISTS prices (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            asset_key TEXT NOT NULL,
            date TEXT NOT NULL,
            close REAL NOT NULL,
            currency TEXT NOT NULL DEFAULT 'USD',
            UNIQUE(asset_key, date),
            FOREIGN KEY(asset_key) REFERENCES assets(key)
        );
        """,
        """
        CREATE TABLE IF NOT EXISTS financials (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            asset_key TEXT NOT NULL,
            period TEXT NOT NULL,
            period_end TEXT NOT NULL,
            revenue REAL,
            net_income REAL,
            eps REAL,
            source TEXT,
            UNIQUE(asset_key, period, period_end),
            FOREIGN KEY(asset_key) REFERENCES assets(key)
        );
        """,
        """
        CREATE TABLE IF NOT EXISTS optimization_runs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            started_at TEXT NOT NULL,
            finished_at TEXT,
            status TEXT NOT NULL,
            params_hash TEXT,
            result_json TEXT,
            log_path TEXT
        );
        """,
        """
        CREATE TABLE IF NOT EXISTS optimization_logs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            run_id INTEGER NOT NULL,
            seq INTEGER NOT NULL,
            step TEXT NOT NULL,
            message TEXT NOT NULL,
            level TEXT NOT NULL,
            ts TEXT NOT NULL,
            FOREIGN KEY(run_id) REFERENCES optimization_runs(id)
        );
        """,
        """
        CREATE TABLE IF NOT EXISTS backups (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            created_at TEXT NOT NULL,
            path TEXT NOT NULL,
            schema_version INTEGER NOT NULL
        );
        """,
        ]),
        (2, [
        // 能力2 币种化: holdings 重建为 value(标的币种) + currency 列,
        // 新增 fx_rates(币种→人民币) 表,权重统一成人民币后计算。
        // 现有 value_cny 已是人民币 → value 原样搬运,currency 默认 CNY。
        "BEGIN TRANSACTION;",
        """
        CREATE TABLE holdings_v2 (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            asset_key TEXT NOT NULL,
            quantity REAL NOT NULL,
            cost_basis REAL NOT NULL,
            value REAL NOT NULL,
            currency TEXT NOT NULL DEFAULT 'CNY',
            as_of_date TEXT NOT NULL,
            FOREIGN KEY(asset_key) REFERENCES assets(key)
        );
        """,
        """
        INSERT INTO holdings_v2(id, asset_key, quantity, cost_basis, value, currency, as_of_date)
            SELECT id, asset_key, quantity, cost_basis, value_cny, 'CNY', as_of_date FROM holdings;
        """,
        "DROP TABLE holdings;",
        "ALTER TABLE holdings_v2 RENAME TO holdings;",
        """
        CREATE TABLE IF NOT EXISTS fx_rates (
            currency TEXT PRIMARY KEY,
            rate_to_cny REAL NOT NULL,
            as_of_date TEXT NOT NULL,
            source TEXT
        );
        """,
        "COMMIT;",
        ]),
        (3, [
        // 能力2/能力4: 市值派生 (市值 = 份额 × 最后价, 不再存储 value 列),
        // 回填持仓币种 = 标的币种 (之前导入误记为 CNY);
        // 删除旧的「公司财报」financials 表, 新建「个人收益结构」income_periods 表。
        "BEGIN TRANSACTION;",
        """
        CREATE TABLE holdings_v3 (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            asset_key TEXT NOT NULL,
            quantity REAL NOT NULL,
            cost_basis REAL NOT NULL,
            currency TEXT NOT NULL DEFAULT 'CNY',
            as_of_date TEXT NOT NULL,
            FOREIGN KEY(asset_key) REFERENCES assets(key)
        );
        """,
        """
        INSERT INTO holdings_v3(id, asset_key, quantity, cost_basis, currency, as_of_date)
            SELECT h.id, h.asset_key, h.quantity, h.cost_basis,
                   COALESCE(a.currency, h.currency), h.as_of_date
            FROM holdings h LEFT JOIN assets a ON a.key = h.asset_key;
        """,
        "DROP TABLE holdings;",
        "ALTER TABLE holdings_v3 RENAME TO holdings;",
        "DROP TABLE IF EXISTS financials;",
        """
        CREATE TABLE IF NOT EXISTS income_periods (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            period TEXT NOT NULL,
            period_end TEXT NOT NULL,
            dividends REAL NOT NULL DEFAULT 0,
            realized_pnl REAL NOT NULL DEFAULT 0,
            source TEXT,
            UNIQUE(period, period_end)
        );
        """,
        "COMMIT;",
        ]),
        (4, [
        // 能力1: quotes 表存储最新报价 (单位净值/最新价), 与 prices (历史序列) 分离.
        // 基金: quotes = 单位净值 (用于市值计算), prices = 累计净值 (用于模拟历史财务表现图表).
        // 权益: quotes = 最新价, prices = 复权收盘价 (总回报，含分红；ADR 0005).
        """
        CREATE TABLE IF NOT EXISTS quotes (
            asset_key TEXT PRIMARY KEY,
            price REAL NOT NULL,
            date TEXT NOT NULL,
            currency TEXT NOT NULL DEFAULT 'CNY',
            source TEXT,
            FOREIGN KEY(asset_key) REFERENCES assets(key)
        );
        """,
        ]),
        (5, [
        // 模块2: assets.sort_order — 资产明细列表手动拖动排序 (0 = 未排序, 按 key 字典序回退).
        "ALTER TABLE assets ADD COLUMN sort_order REAL NOT NULL DEFAULT 0;",
        ]),
        (6, [
        // 能力2: macro_rates — 宏观利率缓存 (akshare 抓取的中美10年国债收益率, 用于动态 RF 计算).
        // RF = ov_w * us_10y + dom_w * cn_10y (池比例加权无风险利率, 替代 params.py 写死的 0.025).
        """
        CREATE TABLE IF NOT EXISTS macro_rates (
            key TEXT PRIMARY KEY,
            value REAL NOT NULL,
            as_of_date TEXT NOT NULL,
            source TEXT
        );
        """,
        ]),
        (7, [
        // 能力4 重做: quarterly_reports — 逐季度财务分析底稿 (每季一列).
        // 9 个手动字段 (总市值/总成本/境内境外利息股息资本利得/红利税资本利得税),
        // 其余行 (本金/累计/新投资/净总回报/年化/均值/95%CI...) 由 QuarterlyMetrics 派生.
        // 列可空 = 未填写; 旧 income_periods 表保留以兼容旧备份.
        """
        CREATE TABLE IF NOT EXISTS quarterly_reports (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            period_end TEXT NOT NULL UNIQUE,
            market_value REAL,
            total_cost REAL,
            interest_domestic REAL,
            interest_overseas REAL,
            dividend_domestic REAL,
            dividend_overseas REAL,
            capital_gain_domestic REAL,
            capital_gain_overseas REAL,
            taxes REAL,
            source TEXT
        );
        """,
        ]),
        (8, [
        // 全资产股息 / 全资产股息率: 自动抓取的逐笔每股(每份)现金股息 + 抓取元数据.
        // dividends: 主键 (asset_key, ex_date) — 一年多次派息按除息日逐笔存, 按自然年求和.
        //   amount = 每股/每份税前金额, 币种 = 标的报价币种 (Yahoo 会把跨币种派息折算进报价币种).
        // dividend_fetch_meta: 每个标的的抓取状态, 支撑「0(确认无分红) / NULL(数据源无覆盖或抓取失败) / 有值」
        //   三态展示与 7 天缓存; 从不抓取 = 无行 = NULL 态.
        """
        CREATE TABLE IF NOT EXISTS dividends (
            asset_key TEXT NOT NULL,
            ex_date TEXT NOT NULL,
            amount REAL NOT NULL,
            currency TEXT NOT NULL DEFAULT 'CNY',
            source TEXT,
            PRIMARY KEY (asset_key, ex_date)
        );
        """,
        """
        CREATE TABLE IF NOT EXISTS dividend_fetch_meta (
            asset_key TEXT PRIMARY KEY,
            status TEXT NOT NULL,
            source TEXT,
            fetched_at TEXT NOT NULL
        );
        """,
        ]),
        (9, [
        // 特别关注（第 4 个模块）：合成日 K 线需要日内开/高/低。
        // 三列可空 —— 基金只有净值（无日内价），历史行在下次「更新行情」前也为 NULL，
        // 两种缺失都按同一规则降级（开=高=低=昨收），不猜测、不编造。
        // 只加列、不搬数据；不要把这些列并进 v1 的 CREATE TABLE，否则新库跑到 v9 会 duplicate column。
        "ALTER TABLE prices ADD COLUMN open REAL;",
        "ALTER TABLE prices ADD COLUMN high REAL;",
        "ALTER TABLE prices ADD COLUMN low REAL;",
        ]),
        (10, [
        // 特别关注 · 当日极值两张卡要显示**现实世界的真实价格**：close 存的是复权价（Yahoo adjclose）
        // 与累计净值（东财），都不是实际成交价/份额净值。raw_close = 权益的未复权收盘价、基金的单位净值。
        // 可空：v10 之前的历史行在下次「更新行情」前为 NULL（视图诚实退回百分比，不编造价格）。
        // 只加列、不搬数据；同样不要并进 v1 的 CREATE TABLE（否则新库跑到 v10 会 duplicate column）。
        "ALTER TABLE prices ADD COLUMN raw_close REAL;",
        ]),
        (11, [
        // 策略分组（ADR 0014）：每个标的归属唯一一个分组，默认归入系统内置「默认分组」。
        // 本版不含目标占比；分组只用于展示组织，不影响优化器的资产大类 / 池。
        """
        CREATE TABLE IF NOT EXISTS strategy_groups (
            id TEXT PRIMARY KEY,
            name TEXT NOT NULL,
            icon TEXT NOT NULL DEFAULT 'folder',
            sort_order REAL NOT NULL DEFAULT 0,
            is_default INTEGER NOT NULL DEFAULT 0
        );
        """,
        "INSERT OR IGNORE INTO strategy_groups(id, name, icon, sort_order, is_default) VALUES('default', '默认分组', 'folder', 999999, 1);",
        "ALTER TABLE assets ADD COLUMN strategy_group_id TEXT NOT NULL DEFAULT 'default';",
        // 存量行 / 历史脏数据统一兜底到默认分组（幂等）。
        "UPDATE assets SET strategy_group_id = 'default' WHERE strategy_group_id IS NULL OR strategy_group_id = '' OR strategy_group_id NOT IN (SELECT id FROM strategy_groups);",
        ]),
        (12, [
        // 每日净值快照（ADR 0016）：人民币绝对金额口径，投资层 + 策略层 + 反算用持仓基线。
        // 策略明细 / 持仓基线以 JSON 文本存储；旧库升级只建新表，不动其他表。
        """
        CREATE TABLE IF NOT EXISTS daily_nav_snapshots (
          date TEXT PRIMARY KEY,
          invest_market_value REAL NOT NULL,
          invest_cost REAL NOT NULL,
          invest_unrealized_gain REAL NOT NULL,
          domestic_value REAL NOT NULL DEFAULT 0,
          overseas_value REAL NOT NULL DEFAULT 0,
          strategy_breakdown_json TEXT NOT NULL DEFAULT '[]',
          holdings_baseline_json TEXT NOT NULL DEFAULT '[]'
        );
        """,
        ]),
    ]
}
