package io.portfoliomanager.android.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import io.portfoliomanager.android.domain.DefaultCatalog
import io.portfoliomanager.android.domain.LedgerBook
import java.util.UUID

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

    const val LEDGER_BOOKS_TABLE = """
        CREATE TABLE IF NOT EXISTS ledger_books (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            uuid TEXT NOT NULL UNIQUE,
            name TEXT NOT NULL,
            currency TEXT NOT NULL,
            sort_order INTEGER NOT NULL DEFAULT 0,
            updated_at INTEGER NOT NULL,
            deleted_at INTEGER
        )
    """

    const val LEDGER_SUBCATEGORIES_TABLE = """
        CREATE TABLE IF NOT EXISTS ledger_subcategories (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            uuid TEXT NOT NULL UNIQUE,
            category_id INTEGER NOT NULL,
            name TEXT NOT NULL,
            sort_order INTEGER NOT NULL DEFAULT 0,
            updated_at INTEGER NOT NULL,
            deleted_at INTEGER
        )
    """

    const val LEDGER_SUBCATEGORIES_INDEX =
        "CREATE INDEX IF NOT EXISTS idx_ledger_subcategories_category_sort " +
            "ON ledger_subcategories(category_id, sort_order)"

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

    /**
     * v5 -> v6：多币种独立账本 + 二级分类。
     * 建表、补列、默认账本、按币种自动分本、二级分类种子写入、转账不归属账本、active_book_id 初始化。
     * 幂等可重复执行。
     */
    fun migrateToV6(db: SQLiteDatabase) {
        db.execSQL(LEDGER_BOOKS_TABLE)
        db.execSQL(LEDGER_SUBCATEGORIES_TABLE)
        db.execSQL(LEDGER_SUBCATEGORIES_INDEX)
        addColumnIfMissingSqlite(db, "ledger_categories", "book_id", "INTEGER NOT NULL DEFAULT 1")
        addColumnIfMissingSqlite(db, "ledger_transactions", "book_id", "INTEGER")
        addColumnIfMissingSqlite(db, "ledger_transactions", "account_amount", "REAL")

        val now = System.currentTimeMillis()
        val defaultBookId = ensureDefaultBook(db, now)

        // 现有分类归入默认账本（只修复非法/缺失归属，避免重复迁移时覆盖其它账本）。
        if (tableExists(db, "ledger_categories")) {
            db.execSQL(
                "UPDATE ledger_categories SET book_id = ? " +
                    "WHERE book_id IS NULL OR book_id NOT IN (SELECT id FROM ledger_books)",
                arrayOf(defaultBookId),
            )
        }

        // 为默认账本现有分类写入二级分类种子：预设 + 历史流水使用过的非空 subcategory（去重保序）。
        if (tableExists(db, "ledger_categories")) {
            seedSubcategoriesForExistingCategories(db, now)
        }

        // 扫描未删除 EXPENSE/INCOME 的去重币种，为非 CNY 币种自动创建独立账本并迁移分类/流水。
        if (tableExists(db, "ledger_transactions")) {
            val currencies = LinkedHashSet<String>()
            db.rawQuery(
                "SELECT DISTINCT UPPER(TRIM(currency)) FROM ledger_transactions " +
                    "WHERE deleted_at IS NULL AND tx_type IN ('EXPENSE', 'INCOME') " +
                    "AND TRIM(currency) != '' ORDER BY UPPER(TRIM(currency))",
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val code = cursor.getString(0)?.trim()?.uppercase().orEmpty()
                    if (code.isNotEmpty()) currencies += code
                }
            }
            for (code in currencies) {
                if (code == LedgerBook.DEFAULT_CURRENCY) continue
                migrateCurrencyBook(db, defaultBookId, code, now)
                // 仅当存在分类表时才做映射。
                if (!tableExists(db, "ledger_categories")) break
            }
            // 其余收支流水归属默认账本。
            db.execSQL(
                "UPDATE ledger_transactions SET book_id = ? " +
                    "WHERE tx_type IN ('EXPENSE', 'INCOME') " +
                    "AND (book_id IS NULL OR book_id NOT IN (SELECT id FROM ledger_books))",
                arrayOf(defaultBookId),
            )
            // 转账不归属任何账本。
            db.execSQL("UPDATE ledger_transactions SET book_id = NULL WHERE tx_type = 'TRANSFER'")
        }

        ensureActiveBookId(db, defaultBookId)
    }

    /** 确保存在活跃的默认人民币账本（或复用任一活跃账本）并返回其 id；绝不复用软删账本。 */
    fun ensureDefaultBook(db: SQLiteDatabase, now: Long = System.currentTimeMillis()): Long {
        val existingDefault = findBookIdByUuid(db, LedgerBook.DEFAULT_UUID)
        if (existingDefault != null) return existingDefault
        db.rawQuery(
            "SELECT id FROM ledger_books WHERE deleted_at IS NULL ORDER BY sort_order ASC, id ASC LIMIT 1",
            null,
        ).use { cursor ->
            if (cursor.moveToFirst()) return cursor.getLong(0)
        }
        val values = ContentValues().apply {
            put("uuid", LedgerBook.DEFAULT_UUID)
            put("name", LedgerBook.DEFAULT_NAME)
            put("currency", LedgerBook.DEFAULT_CURRENCY)
            put("sort_order", 0)
            put("updated_at", now)
            putNull("deleted_at")
        }
        return db.insertOrThrow("ledger_books", null, values)
    }

    fun findBookIdByUuid(db: SQLiteDatabase, uuid: String): Long? =
        db.rawQuery(
            "SELECT id FROM ledger_books WHERE uuid = ? AND deleted_at IS NULL LIMIT 1",
            arrayOf(uuid),
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }

    private fun ensureActiveBookId(db: SQLiteDatabase, defaultBookId: Long) {
        if (!tableExists(db, "sync_meta")) return
        val current = db.rawQuery(
            "SELECT value FROM sync_meta WHERE key = 'active_book_id' LIMIT 1",
            null,
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
        }
        if (current != null && current.trim().toLongOrNull() != null) return
        val values = ContentValues().apply {
            put("key", "active_book_id")
            put("value", defaultBookId.toString())
        }
        db.insertWithOnConflict("sync_meta", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun seedSubcategoriesForExistingCategories(db: SQLiteDatabase, now: Long) {
        data class CategoryRow(val id: Long, val name: String)

        val categories = ArrayList<CategoryRow>()
        db.rawQuery("SELECT id, name FROM ledger_categories ORDER BY id ASC", null).use { cursor ->
            while (cursor.moveToNext()) {
                categories += CategoryRow(cursor.getLong(0), cursor.getString(1).orEmpty())
            }
        }
        for (cat in categories) {
            seedSubcategoriesForCategory(db, cat.id, cat.name, now)
        }
    }

    private fun seedSubcategoriesForCategory(db: SQLiteDatabase, categoryId: Long, categoryName: String, now: Long) {
        val desired = LinkedHashSet<String>()
        desired += DefaultCatalog.subcategoriesFor(categoryName)
        db.rawQuery(
            "SELECT subcategory FROM ledger_transactions WHERE category_id = ? " +
                "AND subcategory IS NOT NULL AND TRIM(subcategory) != '' " +
                "ORDER BY timestamp_millis ASC, id ASC",
            arrayOf(categoryId.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(0)?.trim().orEmpty()
                if (name.isNotEmpty()) desired += name
            }
        }
        if (desired.isEmpty()) return
        val existingNames = HashSet<String>()
        var maxSortOrder = -1
        db.rawQuery(
            "SELECT name, sort_order FROM ledger_subcategories WHERE category_id = ?",
            arrayOf(categoryId.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                existingNames += cursor.getString(0).orEmpty().trim()
                val sort = cursor.getInt(1)
                if (sort > maxSortOrder) maxSortOrder = sort
            }
        }
        var nextSort = maxSortOrder + 1
        for (name in desired) {
            if (name in existingNames) continue
            val values = ContentValues().apply {
                put("uuid", UUID.randomUUID().toString())
                put("category_id", categoryId)
                put("name", name)
                put("sort_order", nextSort++)
                put("updated_at", now)
                putNull("deleted_at")
            }
            db.insertOrThrow("ledger_subcategories", null, values)
            existingNames += name
        }
    }

    private fun migrateCurrencyBook(db: SQLiteDatabase, defaultBookId: Long, code: String, now: Long) {
        val uuid = "book-migrated-$code"
        var bookId = findBookIdByUuid(db, uuid)
        if (bookId == null) {
            val displayName = DefaultCatalog.currencies.firstOrNull { it.code == code }?.displayName
            val name = if (displayName != null) "${displayName}账本" else "${code}账本"
            val nextSort = db.rawQuery("SELECT COALESCE(MAX(sort_order), -1) FROM ledger_books", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) + 1 else 0
            }
            val values = ContentValues().apply {
                put("uuid", uuid)
                put("name", name)
                put("currency", code)
                put("sort_order", nextSort)
                put("updated_at", now)
                putNull("deleted_at")
            }
            bookId = db.insertOrThrow("ledger_books", null, values)
        }

        // 读取默认账本的全部一级分类（含软删，保留其 deleted_at 以确保历史流水仍指向本账本副本）。
        data class CatRow(
            val id: Long,
            val name: String,
            val txType: String,
            val iconKey: String,
            val colorHex: String,
            val cardBgHex: String,
            val sortOrder: Int,
            val isPreset: Int,
            val updatedAt: Long,
            val deletedAt: Long?,
        )

        val sourceCats = ArrayList<CatRow>()
        db.rawQuery(
            "SELECT id, name, tx_type, icon_key, color_hex, card_bg_hex, sort_order, is_preset, updated_at, deleted_at " +
                "FROM ledger_categories WHERE book_id = ? ORDER BY sort_order ASC, id ASC",
            arrayOf(defaultBookId.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                sourceCats += CatRow(
                    id = cursor.getLong(0),
                    name = cursor.getString(1).orEmpty(),
                    txType = cursor.getString(2).orEmpty(),
                    iconKey = cursor.getString(3).orEmpty(),
                    colorHex = cursor.getString(4).orEmpty(),
                    cardBgHex = cursor.getString(5).orEmpty(),
                    sortOrder = cursor.getInt(6),
                    isPreset = cursor.getInt(7),
                    updatedAt = cursor.getLong(8),
                    deletedAt = if (cursor.isNull(9)) null else cursor.getLong(9),
                )
            }
        }
        // 目标账本已有的同名同类同删除态分类（重复迁移时复用）。
        val existingTarget = HashMap<Triple<String, String, Boolean>, Long>()
        db.rawQuery(
            "SELECT id, name, tx_type, deleted_at FROM ledger_categories WHERE book_id = ?",
            arrayOf(bookId.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val deleted = !cursor.isNull(3)
                existingTarget[
                    Triple(cursor.getString(1).orEmpty(), cursor.getString(2).orEmpty(), deleted)
                ] = cursor.getLong(0)
            }
        }
        val categoryMap = LinkedHashMap<Long, Long>()
        for (source in sourceCats) {
            val key = Triple(source.name, source.txType, source.deletedAt != null)
            var targetId = existingTarget[key]
            if (targetId == null) {
                val values = ContentValues().apply {
                    put("uuid", UUID.randomUUID().toString())
                    put("name", source.name)
                    put("tx_type", source.txType)
                    put("icon_key", source.iconKey)
                    put("color_hex", source.colorHex)
                    put("card_bg_hex", source.cardBgHex)
                    put("sort_order", source.sortOrder)
                    put("is_preset", source.isPreset)
                    put("updated_at", now)
                    if (source.deletedAt == null) putNull("deleted_at") else put("deleted_at", source.deletedAt)
                    put("book_id", bookId)
                }
                targetId = db.insertOrThrow("ledger_categories", null, values)
                existingTarget[key] = targetId
                copySubcategories(db, source.id, targetId, now)
            }
            categoryMap[source.id] = targetId
        }

        // 将该币种流水归入新账本并映射分类 id。
        for ((oldCatId, newCatId) in categoryMap) {
            db.execSQL(
                "UPDATE ledger_transactions SET category_id = ?, book_id = ? " +
                    "WHERE tx_type IN ('EXPENSE', 'INCOME') " +
                    "AND UPPER(TRIM(currency)) = ? AND category_id = ?",
                arrayOf(newCatId.toString(), bookId.toString(), code, oldCatId.toString()),
            )
        }
        db.execSQL(
            "UPDATE ledger_transactions SET book_id = ? " +
                "WHERE tx_type IN ('EXPENSE', 'INCOME') AND UPPER(TRIM(currency)) = ?",
            arrayOf(bookId.toString(), code),
        )
    }

    private fun copySubcategories(db: SQLiteDatabase, sourceCategoryId: Long, targetCategoryId: Long, now: Long) {
        val existing = HashSet<Pair<String, Boolean>>()
        db.rawQuery(
            "SELECT name, deleted_at FROM ledger_subcategories WHERE category_id = ?",
            arrayOf(targetCategoryId.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                existing += cursor.getString(0).orEmpty().trim() to !cursor.isNull(1)
            }
        }
        db.rawQuery(
            "SELECT name, sort_order, deleted_at FROM ledger_subcategories " +
                "WHERE category_id = ? ORDER BY sort_order ASC, id ASC",
            arrayOf(sourceCategoryId.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(0).orEmpty().trim()
                val deletedAt = if (cursor.isNull(2)) null else cursor.getLong(2)
                val key = name to (deletedAt != null)
                if (name.isEmpty() || key in existing) continue
                val values = ContentValues().apply {
                    put("uuid", UUID.randomUUID().toString())
                    put("category_id", targetCategoryId)
                    put("name", name)
                    put("sort_order", cursor.getInt(1))
                    put("updated_at", now)
                    if (deletedAt == null) putNull("deleted_at") else put("deleted_at", deletedAt)
                }
                db.insertOrThrow("ledger_subcategories", null, values)
                existing += key
            }
        }
    }

    private fun addColumnIfMissing(port: SchemaMigrationPort, table: String, column: String, definition: String) {
        if (!port.tableExists(table) || port.columnExists(table, column)) return
        try {
            port.execSql("ALTER TABLE $table ADD COLUMN $column $definition")
        } catch (error: Exception) {
            if (!port.columnExists(table, column)) throw error
        }
    }

    private fun addColumnIfMissingSqlite(db: SQLiteDatabase, table: String, column: String, definition: String) {
        if (!tableExists(db, table) || columnExists(db, table, column)) return
        try {
            db.execSQL("ALTER TABLE $table ADD COLUMN $column $definition")
        } catch (error: Exception) {
            if (!columnExists(db, table, column)) throw error
        }
    }

    private fun tableExists(db: SQLiteDatabase, table: String): Boolean =
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?",
            arrayOf(table),
        ).use { cursor -> cursor.moveToFirst() }

    private fun columnExists(db: SQLiteDatabase, table: String, column: String): Boolean =
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow("name")
            while (cursor.moveToNext()) {
                if (cursor.getString(nameIndex).equals(column, ignoreCase = true)) return true
            }
            false
        }
}
