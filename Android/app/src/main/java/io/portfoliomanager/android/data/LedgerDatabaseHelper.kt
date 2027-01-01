package io.portfoliomanager.android.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.portfoliomanager.android.domain.DefaultCatalog
import io.portfoliomanager.android.domain.LEDGER_SCHEMA_VERSION
import io.portfoliomanager.android.domain.LedgerBook
import java.time.LocalDate
import java.util.UUID

/** SQLite schema: nine macOS Schema v10 tables plus the Android ledger extension. */
class LedgerDatabaseHelper(context: Context) : SQLiteOpenHelper(
    context.applicationContext ?: context,
    DB_NAME,
    null,
    DB_VERSION,
) {
    internal val appContext: Context = context.applicationContext ?: context

    override fun onCreate(db: SQLiteDatabase) {
        for (statement in CREATE_STATEMENTS) db.execSQL(statement)
        seedDefaults(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) migrateToV2(db)
        if (oldVersion < 3) migrateToV3(db)
        if (oldVersion < 4) migrateToV4(db)
        if (oldVersion < 5) migrateToV5(db)
        if (oldVersion < 6) LedgerSchemaMigrator.migrateToV6(db)
    }

    /** v4 -> v5：历史日线 prices 与每日净值快照表；幂等可重复执行。 */
    private fun migrateToV5(db: SQLiteDatabase) {
        LedgerSchemaMigrator.migrateToV5(object : SchemaMigrationPort {
            override fun execSql(sql: String) = db.execSQL(sql)
            override fun tableExists(table: String): Boolean = this@LedgerDatabaseHelper.tableExists(db, table)
            override fun columnExists(table: String, column: String): Boolean =
                this@LedgerDatabaseHelper.columnExists(db, table, column)
        })
    }

    /** v3 -> v4：策略分组、资产分组归属、账户备注/到期日；幂等可重复执行。 */
    private fun migrateToV4(db: SQLiteDatabase) {
        LedgerSchemaMigrator.migrateToV4(object : SchemaMigrationPort {
            override fun execSql(sql: String) = db.execSQL(sql)
            override fun tableExists(table: String): Boolean = this@LedgerDatabaseHelper.tableExists(db, table)
            override fun columnExists(table: String, column: String): Boolean =
                this@LedgerDatabaseHelper.columnExists(db, table, column)
        })
    }

    /** v1 -> v2：逐列检查后补列，旧数据无损保留；可重复执行。 */
    private fun migrateToV2(db: SQLiteDatabase) {
        for ((table, column, definition) in V2_COLUMNS) {
            if (!tableExists(db, table) || columnExists(db, table, column)) continue
            try {
                db.execSQL("ALTER TABLE $table ADD COLUMN $column $definition")
            } catch (error: Exception) {
                if (!columnExists(db, table, column)) throw error
            }
        }
    }

    private fun tableExists(db: SQLiteDatabase, table: String): Boolean =
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?",
            arrayOf(table),
        ).use { cursor -> cursor.moveToFirst() }

    /** v2 -> v3：为账户补充 include_in_assets（默认计入总资产）；可重复执行。 */
    private fun migrateToV3(db: SQLiteDatabase) {
        val table = "ledger_accounts"
        val column = "include_in_assets"
        if (!tableExists(db, table) || columnExists(db, table, column)) return
        try {
            db.execSQL("ALTER TABLE $table ADD COLUMN $column INTEGER NOT NULL DEFAULT 1")
        } catch (error: Exception) {
            if (!columnExists(db, table, column)) throw error
        }
    }

    private fun columnExists(db: SQLiteDatabase, table: String, column: String): Boolean =
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIndex >= 0 && cursor.getString(nameIndex).equals(column, ignoreCase = true)) {
                    return true
                }
            }
            false
        }

    private fun seedDefaults(db: SQLiteDatabase) {
        val now = System.currentTimeMillis()
        db.execSQL(
            "INSERT OR IGNORE INTO strategy_groups(id, name, icon, sort_order, is_default) " +
                "VALUES ('default', '默认分组', 'folder', 999999, 1)",
        )
        val defaultBookValues = ContentValues().apply {
            put("uuid", LedgerBook.DEFAULT_UUID)
            put("name", LedgerBook.DEFAULT_NAME)
            put("currency", LedgerBook.DEFAULT_CURRENCY)
            put("sort_order", 0)
            put("updated_at", now)
            putNull("deleted_at")
        }
        val defaultBookId = db.insertOrThrow("ledger_books", null, defaultBookValues)
        for (preset in DefaultCatalog.categories) {
            val values = ContentValues().apply {
                put("uuid", UUID.randomUUID().toString())
                put("name", preset.name)
                put("tx_type", preset.txType.name)
                put("icon_key", preset.iconKey)
                put("color_hex", preset.colorHex)
                put("card_bg_hex", preset.cardBgHex)
                put("sort_order", preset.sortOrder)
                put("is_preset", 1)
                put("updated_at", now)
                putNull("deleted_at")
                put("book_id", defaultBookId)
            }
            val categoryId = db.insertOrThrow("ledger_categories", null, values)
            DefaultCatalog.subcategoriesFor(preset.name).forEachIndexed { index, subName ->
                val subValues = ContentValues().apply {
                    put("uuid", UUID.randomUUID().toString())
                    put("category_id", categoryId)
                    put("name", subName)
                    put("sort_order", index)
                    put("updated_at", now)
                    putNull("deleted_at")
                }
                db.insertOrThrow("ledger_subcategories", null, subValues)
            }
        }

        DefaultCatalog.accountTemplates.forEachIndexed { index, presetAccount ->
            val values = ContentValues().apply {
                put("uuid", UUID.randomUUID().toString())
                put("name", presetAccount.name)
                put("type", presetAccount.type.name)
                put("currency", presetAccount.currency)
                put("initial_balance", presetAccount.initialBalance)
                putNull("credit_limit")
                put("color_hex", presetAccount.colorHex)
                put("card_tail", presetAccount.cardTail)
                put("sort_order", index)
                put("archived", 0)
                put("include_in_assets", 1)
                put("note", "")
                put("due_date", "")
                put("updated_at", now)
                putNull("deleted_at")
            }
            db.insertOrThrow("ledger_accounts", null, values)
        }

        val today = LocalDate.now().toString()
        for ((currency, rate) in DefaultCatalog.defaultFxRates) {
            val values = ContentValues().apply {
                put("currency", currency)
                put("rate_to_cny", rate)
                put("as_of_date", today)
                put("source", "default")
            }
            db.insertOrThrow("fx_rates", null, values)
        }

        val deviceValues = ContentValues().apply {
            put("key", "device_id")
            put("value", UUID.randomUUID().toString())
        }
        db.insertOrThrow("sync_meta", null, deviceValues)
        val schemaValues = ContentValues().apply {
            put("key", "schema_version")
            put("value", LEDGER_SCHEMA_VERSION.toString())
        }
        db.insertOrThrow("sync_meta", null, schemaValues)
        val activeBookValues = ContentValues().apply {
            put("key", "active_book_id")
            put("value", defaultBookId.toString())
        }
        db.insertOrThrow("sync_meta", null, activeBookValues)
    }

    companion object {
        const val DB_NAME: String = "portfolio_ledger.db"
        const val DB_VERSION: Int = 6
        const val DATABASE_NAME: String = DB_NAME
        const val DATABASE_VERSION: Int = DB_VERSION

        private val V2_COLUMNS: List<Triple<String, String, String>> = listOf(
            Triple("ledger_accounts", "card_tail", "TEXT NOT NULL DEFAULT ''"),
            Triple("ledger_categories", "card_bg_hex", "TEXT NOT NULL DEFAULT '#FFF9EB'"),
            Triple("ledger_transactions", "subcategory", "TEXT"),
        )

        private val CREATE_STATEMENTS: List<String> = listOf(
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
                fee_rate REAL,
                sort_order REAL,
                strategy_group_id TEXT NOT NULL DEFAULT 'default'
            )
            """.trimIndent(),
            LedgerSchemaMigrator.STRATEGY_GROUPS_TABLE,
            """
            CREATE TABLE IF NOT EXISTS holdings (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                asset_key TEXT NOT NULL UNIQUE,
                quantity REAL NOT NULL,
                cost_basis REAL NOT NULL,
                currency TEXT NOT NULL DEFAULT 'CNY',
                as_of_date TEXT NOT NULL,
                FOREIGN KEY(asset_key) REFERENCES assets(key)
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS snapshots (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                date TEXT NOT NULL UNIQUE,
                total_value REAL NOT NULL,
                domestic_value REAL NOT NULL,
                overseas_value REAL NOT NULL
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS income_periods (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                period TEXT NOT NULL,
                period_end TEXT NOT NULL,
                dividends REAL NOT NULL DEFAULT 0,
                realized_pnl REAL NOT NULL DEFAULT 0,
                source TEXT,
                UNIQUE(period, period_end)
            )
            """.trimIndent(),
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
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS fx_rates (
                currency TEXT PRIMARY KEY,
                rate_to_cny REAL NOT NULL,
                as_of_date TEXT NOT NULL,
                source TEXT
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS quotes (
                asset_key TEXT PRIMARY KEY,
                price REAL NOT NULL,
                date TEXT NOT NULL,
                currency TEXT,
                source TEXT,
                FOREIGN KEY(asset_key) REFERENCES assets(key)
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS dividends (
                asset_key TEXT NOT NULL,
                ex_date TEXT NOT NULL,
                amount REAL NOT NULL,
                currency TEXT NOT NULL DEFAULT 'CNY',
                source TEXT,
                PRIMARY KEY (asset_key, ex_date)
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS dividend_fetch_meta (
                asset_key TEXT PRIMARY KEY,
                status TEXT NOT NULL,
                source TEXT,
                fetched_at TEXT NOT NULL
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS ledger_accounts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                uuid TEXT NOT NULL UNIQUE,
                name TEXT NOT NULL,
                type TEXT NOT NULL,
                currency TEXT NOT NULL DEFAULT 'CNY',
                initial_balance REAL NOT NULL DEFAULT 0,
                credit_limit REAL,
                color_hex TEXT NOT NULL DEFAULT '#607D8B',
                card_tail TEXT NOT NULL DEFAULT '',
                sort_order INTEGER NOT NULL DEFAULT 0,
                archived INTEGER NOT NULL DEFAULT 0,
                include_in_assets INTEGER NOT NULL DEFAULT 1,
                note TEXT NOT NULL DEFAULT '',
                due_date TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL DEFAULT 0,
                deleted_at INTEGER
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS ledger_categories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                uuid TEXT NOT NULL UNIQUE,
                name TEXT NOT NULL,
                tx_type TEXT NOT NULL,
                icon_key TEXT NOT NULL,
                color_hex TEXT NOT NULL,
                card_bg_hex TEXT NOT NULL DEFAULT '#FFF9EB',
                sort_order INTEGER NOT NULL DEFAULT 0,
                is_preset INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL DEFAULT 0,
                deleted_at INTEGER,
                book_id INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS ledger_transactions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                uuid TEXT NOT NULL UNIQUE,
                tx_type TEXT NOT NULL,
                account_id INTEGER NOT NULL,
                to_account_id INTEGER,
                category_id INTEGER,
                amount REAL NOT NULL,
                currency TEXT NOT NULL DEFAULT 'CNY',
                to_amount REAL,
                to_currency TEXT,
                date TEXT NOT NULL,
                timestamp_millis INTEGER NOT NULL,
                note TEXT NOT NULL DEFAULT '',
                tags TEXT NOT NULL DEFAULT '[]',
                subcategory TEXT,
                linked_asset_key TEXT,
                updated_at INTEGER NOT NULL DEFAULT 0,
                deleted_at INTEGER,
                book_id INTEGER,
                account_amount REAL,
                FOREIGN KEY(account_id) REFERENCES ledger_accounts(id),
                FOREIGN KEY(to_account_id) REFERENCES ledger_accounts(id),
                FOREIGN KEY(category_id) REFERENCES ledger_categories(id)
            )
            """.trimIndent(),
            LedgerSchemaMigrator.LEDGER_BOOKS_TABLE,
            LedgerSchemaMigrator.LEDGER_SUBCATEGORIES_TABLE,
            LedgerSchemaMigrator.LEDGER_SUBCATEGORIES_INDEX,
            """
            CREATE TABLE IF NOT EXISTS sync_meta (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
            """.trimIndent(),
            LedgerSchemaMigrator.PRICES_TABLE,
            LedgerSchemaMigrator.DAILY_NAV_SNAPSHOTS_TABLE,
        )
    }
}
