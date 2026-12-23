package io.portfoliomanager.android.data

/** SQLite 迁移所需的窄端口；Android 与 JVM 测试（JDBC）各自适配，迁移逻辑只有这一份。 */
internal interface SchemaMigrationPort {
    fun execSql(sql: String)
    fun tableExists(table: String): Boolean
    fun columnExists(table: String, column: String): Boolean
}

/** 账本本地 schema 的增量、幂等迁移。 */
internal object LedgerSchemaMigrator {
    const val STRATEGY_GROUPS_TABLE = """
        CREATE TABLE IF NOT EXISTS strategy_groups (
            id TEXT PRIMARY KEY,
            name TEXT NOT NULL,
            icon TEXT NOT NULL DEFAULT 'folder',
            sort_order REAL NOT NULL DEFAULT 0,
            is_default INTEGER NOT NULL DEFAULT 0
        )
    """

    const val PRICES_TABLE = """
        CREATE TABLE IF NOT EXISTS prices (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            asset_key TEXT NOT NULL,
            date TEXT NOT NULL,
            close REAL NOT NULL,
            raw_close REAL,
            currency TEXT NOT NULL,
            UNIQUE(asset_key, date)
        )
    """

    const val DAILY_NAV_SNAPSHOTS_TABLE = """
        CREATE TABLE IF NOT EXISTS daily_nav_snapshots (
            date TEXT PRIMARY KEY,
            invest_market_value REAL NOT NULL,
            invest_cost REAL NOT NULL,
            invest_unrealized_gain REAL NOT NULL,
            domestic_value REAL NOT NULL DEFAULT 0,
            overseas_value REAL NOT NULL DEFAULT 0,
            strategy_breakdown_json TEXT NOT NULL DEFAULT '[]',
            holdings_baseline_json TEXT NOT NULL DEFAULT '[]',
            net_worth REAL,
            total_assets REAL,
            total_liabilities REAL,
            cash_value REAL,
            credit_debt REAL,
            receivable_value REAL,
            payable_debt REAL
        )
    """

    fun migrateToV4(port: SchemaMigrationPort) {
        port.execSql(STRATEGY_GROUPS_TABLE)
        addColumnIfMissing(port, "ledger_accounts", "note", "TEXT NOT NULL DEFAULT ''")
        addColumnIfMissing(port, "ledger_accounts", "due_date", "TEXT NOT NULL DEFAULT ''")
        addColumnIfMissing(port, "assets", "strategy_group_id", "TEXT NOT NULL DEFAULT 'default'")
        port.execSql(
            "INSERT OR IGNORE INTO strategy_groups(id, name, icon, sort_order, is_default) " +
                "VALUES ('default', '默认分组', 'folder', 999999, 1)",
        )
        if (port.tableExists("assets")) {
            port.execSql(
                "UPDATE assets SET strategy_group_id = 'default' " +
                    "WHERE strategy_group_id IS NULL OR TRIM(strategy_group_id) = '' " +
                    "OR strategy_group_id NOT IN (SELECT id FROM strategy_groups)",
            )
        }
    }

    /** v4 -> v5：历史日线 prices 与每日净值快照（投资/策略/基线 + Android 账本列）；幂等。 */
    fun migrateToV5(port: SchemaMigrationPort) {
        port.execSql(PRICES_TABLE)
        port.execSql(DAILY_NAV_SNAPSHOTS_TABLE)
    }

    private fun addColumnIfMissing(port: SchemaMigrationPort, table: String, column: String, definition: String) {
        if (!port.tableExists(table) || port.columnExists(table, column)) return
        try {
            port.execSql("ALTER TABLE $table ADD COLUMN $column $definition")
        } catch (error: Exception) {
            if (!port.columnExists(table, column)) throw error
        }
    }
}
