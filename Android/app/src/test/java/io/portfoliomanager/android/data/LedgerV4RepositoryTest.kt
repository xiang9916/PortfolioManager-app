package io.portfoliomanager.android.data

import android.database.sqlite.SQLiteDatabase
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.DividendFetchMeta
import io.portfoliomanager.android.domain.DividendFetchStatus
import io.portfoliomanager.android.domain.DefaultCatalog
import io.portfoliomanager.android.domain.DividendRecord
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.LedgerBook
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.Pool
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.domain.StrategyGroup
import io.portfoliomanager.android.domain.Subcategory
import io.portfoliomanager.android.domain.SyncMeta
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.domain.UiDensity
import io.portfoliomanager.android.domain.ValuationEngine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** SQLite v3→v4、策略分组、排序与资产专用覆盖（全部为虚构 fixture）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LedgerV4RepositoryTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun cleanBefore() = clearStorage()

    @After
    fun cleanAfter() = clearStorage()

    private fun clearStorage() {
        context.deleteDatabase(LedgerDatabaseHelper.DB_NAME)
        File(context.filesDir, "auto_backups").deleteRecursively()
    }

    private fun newRepository(): LedgerRepository = LedgerRepository(LedgerDatabaseHelper(context))

    private fun createLegacyV3Database() {
        val file = context.getDatabasePath(LedgerDatabaseHelper.DB_NAME)
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        db.execSQL(
            "CREATE TABLE assets (id INTEGER PRIMARY KEY AUTOINCREMENT, key TEXT NOT NULL UNIQUE, " +
                "name TEXT NOT NULL, ticker TEXT, market TEXT, asset_class TEXT, pool TEXT NOT NULL, " +
                "currency TEXT NOT NULL DEFAULT 'CNY', source TEXT, fee_rate REAL, sort_order REAL)",
        )
        db.execSQL(
            "CREATE TABLE ledger_accounts (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE, " +
                "name TEXT NOT NULL, type TEXT NOT NULL, currency TEXT NOT NULL DEFAULT 'CNY', " +
                "initial_balance REAL NOT NULL DEFAULT 0, credit_limit REAL, " +
                "color_hex TEXT NOT NULL DEFAULT '#607D8B', card_tail TEXT NOT NULL DEFAULT '', " +
                "sort_order INTEGER NOT NULL DEFAULT 0, archived INTEGER NOT NULL DEFAULT 0, " +
                "include_in_assets INTEGER NOT NULL DEFAULT 1, updated_at INTEGER NOT NULL DEFAULT 0, deleted_at INTEGER)",
        )
        db.execSQL("INSERT INTO assets(key,name,pool,currency,sort_order) VALUES('OLD-A','虚构旧资产','domestic','CNY',1)")
        db.execSQL("INSERT INTO assets(key,name,pool,currency,sort_order) VALUES('OLD-B','虚构旧资产B','overseas','USD',2)")
        db.execSQL(
            "INSERT INTO ledger_accounts(uuid,name,type,currency,initial_balance,sort_order,updated_at) " +
                "VALUES('v3-account','虚构旧账户','CASH','CNY',10,0,5)",
        )
        db.version = 3
        db.close()
    }

    private fun migratorPort(db: SQLiteDatabase): SchemaMigrationPort = object : SchemaMigrationPort {
        override fun execSql(sql: String) = db.execSQL(sql)
        override fun tableExists(table: String): Boolean = db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table),
        ).use { it.moveToFirst() }
        override fun columnExists(table: String, column: String): Boolean = db.rawQuery(
            "PRAGMA table_info($table)", null,
        ).use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow("name")
            var found = false
            while (cursor.moveToNext()) {
                if (cursor.getString(nameIndex).equals(column, ignoreCase = true)) found = true
            }
            found
        }
    }

    private fun queryStrings(db: SQLiteDatabase, sql: String): List<String> =
        db.rawQuery(sql, null).use { cursor ->
            val out = ArrayList<String>()
            while (cursor.moveToNext()) out += if (cursor.isNull(0)) "" else cursor.getString(0)
            out
        }

    @Test
    fun migratesV3ToV4AddingColumnsDefaultGroupAndNormalizingAssignments() {
        createLegacyV3Database()
        val helper = LedgerDatabaseHelper(context)
        val db = helper.writableDatabase
        try {
            assertEquals(6, db.version)
            assertEquals(6, LedgerDatabaseHelper.DB_VERSION)
            assertEquals(2, db.rawQuery("PRAGMA table_info(ledger_accounts)", null).use { cursor ->
                var count = 0
                val names = ArrayList<String>()
                while (cursor.moveToNext()) names += cursor.getString(cursor.getColumnIndexOrThrow("name"))
                if ("note" in names) count++
                if ("due_date" in names) count++
                count
            })
            assertEquals(listOf("default"), queryStrings(db, "SELECT id FROM strategy_groups ORDER BY id"))
            db.rawQuery("SELECT name, icon, sort_order, is_default FROM strategy_groups WHERE id='default'", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("默认分组", c.getString(0))
                assertEquals("folder", c.getString(1))
                assertEquals(999999.0, c.getDouble(2), 1e-9)
                assertEquals(1, c.getInt(3))
            }
            assertEquals(listOf("OLD-A", "OLD-B"), queryStrings(db, "SELECT key FROM assets ORDER BY key"))
            assertEquals(listOf("default", "default"), queryStrings(db, "SELECT strategy_group_id FROM assets ORDER BY key"))
            db.rawQuery("SELECT note, due_date, name FROM ledger_accounts WHERE uuid='v3-account'", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("", c.getString(0))
                assertEquals("", c.getString(1))
                assertEquals("虚构旧账户", c.getString(2))
            }

            // 幂等重跑：不重复建默认分组，不丢自定义分组，孤儿/空分组回退 default。
            db.execSQL("INSERT INTO strategy_groups(id,name,icon,sort_order) VALUES('custom','虚构自定义','star',1)")
            db.execSQL("UPDATE assets SET strategy_group_id='ghost' WHERE key='OLD-A'")
            db.execSQL("UPDATE assets SET strategy_group_id='' WHERE key='OLD-B'")
            LedgerSchemaMigrator.migrateToV4(migratorPort(db))
            assertEquals(listOf("custom", "default"), queryStrings(db, "SELECT id FROM strategy_groups ORDER BY id"))
            assertEquals(listOf("default", "default"), queryStrings(db, "SELECT strategy_group_id FROM assets ORDER BY key"))
            assertEquals(listOf("v3-account"), queryStrings(db, "SELECT uuid FROM ledger_accounts WHERE name='虚构旧账户'"))
        } finally {
            helper.close()
        }
    }

    @Test
    fun freshV4SeedsDefaultStrategyGroup() {
        val repo = newRepository()
        try {
            val snapshot = repo.loadSnapshot()
            assertEquals(listOf(StrategyGroup.DEFAULT_ID), snapshot.strategyGroups.map { it.id })
            val def = snapshot.strategyGroups.single()
            assertTrue(def.isDefault)
            assertEquals("默认分组", def.name)
            assertEquals("folder", def.icon)
            assertEquals(999999.0, def.sortOrder, 1e-9)
        } finally {
            repo.close()
        }
    }

    @Test
    fun uiDensityDefaultsCompactPersistsIndependentlyAndSurvivesReopen() {
        val repo = newRepository()
        try {
            val meta = repo.loadSnapshot().syncMeta
            assertEquals("compact", meta.uiDensity)
            assertEquals(UiDensity.COMPACT.id, meta.uiDensity)

            repo.setThemeId("mint_lilac")
            repo.setUiDensity(UiDensity.STANDARD.id)
            val updated = repo.loadSnapshot().syncMeta
            assertEquals("standard", updated.uiDensity)
            assertEquals("mint_lilac", updated.themeId)
        } finally {
            repo.close()
        }

        val reopened = newRepository()
        try {
            val meta = reopened.loadSnapshot().syncMeta
            assertEquals("standard", meta.uiDensity)
            assertEquals("mint_lilac", meta.themeId)
            reopened.setUiDensity(UiDensity.COMPACT.id)
            assertEquals("compact", reopened.loadSnapshot().syncMeta.uiDensity)
        } finally {
            reopened.close()
        }
    }

    @Test
    fun strategyGroupCrudReorderAssignAndDeleteFallback() {
        val repo = newRepository()
        try {
            val holding = Holding(assetKey = "DEMO-A", quantity = 1.0, costBasis = 10.0, currency = "CNY", asOfDate = "2031-01-01")
            val holdingB = holding.copy(assetKey = "DEMO-B")
            repo.upsertSecurityHolding(Asset(key = "DEMO-A", name = "虚构A", pool = Pool.DOMESTIC), holding, quote("DEMO-A"))
            repo.upsertSecurityHolding(Asset(key = "DEMO-B", name = "虚构B", pool = Pool.DOMESTIC), holdingB, quote("DEMO-B"))
            repo.saveStrategyGroup(StrategyGroup(id = "growth", name = "虚构成长", icon = "chart"))
            repo.saveStrategyGroup(StrategyGroup(id = "income", name = "虚构稳健", icon = "shield"))
            var groups = repo.loadSnapshot().strategyGroups
            assertEquals(listOf("growth", "income", "default"), groups.map { it.id })
            assertTrue(groups[0].sortOrder < StrategyGroup.DEFAULT_SORT_ORDER)
            assertTrue(groups[1].sortOrder < StrategyGroup.DEFAULT_SORT_ORDER)

            repo.reorderStrategyGroups(listOf("income", "growth"))
            groups = repo.loadSnapshot().strategyGroups
            assertEquals(listOf("income", "growth", "default"), groups.map { it.id })
            assertEquals(0.0, groups[0].sortOrder, 1e-9)
            assertEquals(1.0, groups[1].sortOrder, 1e-9)
            assertEquals(999999.0, groups[2].sortOrder, 1e-9)

            repo.saveStrategyGroup(StrategyGroup(id = "growth", name = "虚构成长更新", icon = "star", sortOrder = 1.0))
            val updated = repo.loadSnapshot().strategyGroups.first { it.id == "growth" }
            assertEquals("虚构成长更新", updated.name)
            assertEquals("star", updated.icon)

            repo.assignAssetsToStrategyGroup(listOf("DEMO-A", "DEMO-B"), "income")
            assertEquals(setOf("income"), repo.loadSnapshot().assets.map { it.strategyGroupId }.toSet())
            try {
                repo.assignAssetsToStrategyGroup(listOf("DEMO-A"), "missing")
                fail("unknown group must be rejected")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().isNotBlank())
            }
            try {
                repo.deleteStrategyGroup(StrategyGroup.DEFAULT_ID)
                fail("default group must not be deleted")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().isNotBlank())
            }
            assertTrue(repo.loadSnapshot().strategyGroups.any { it.id == "default" })

            repo.deleteStrategyGroup("income")
            assertFalse(repo.loadSnapshot().strategyGroups.any { it.id == "income" })
            assertEquals(setOf("default"), repo.loadSnapshot().assets.map { it.strategyGroupId }.toSet())
            repo.deleteStrategyGroup("growth")
            assertEquals(listOf("default"), repo.loadSnapshot().strategyGroups.map { it.id })

            repo.saveStrategyGroup(StrategyGroup(id = "alpha", name = "虚构甲"))
            repo.saveStrategyGroup(StrategyGroup(id = "beta", name = "虚构乙"))
            repo.reorderAssets(listOf("DEMO-B", "DEMO-A"))
            val ordered = repo.loadSnapshot().assets
            assertEquals(listOf("DEMO-B", "DEMO-A"), ordered.map { it.key })
            assertEquals(0.0, ordered[0].sortOrder!!, 1e-9)
            assertEquals(1.0, ordered[1].sortOrder!!, 1e-9)
        } finally {
            repo.close()
        }
    }

    private fun quote(key: String) = Quote(symbol = key, price = 12.0, currency = "CNY", date = "2031-01-01", source = "fixture")

    @Test
    fun reorderAccountsPersistsOrderAndUpdatedAt() {
        val repo = newRepository()
        try {
            val before = repo.loadSnapshot().accounts.filter { it.deletedAt == null }
            assertTrue(before.size >= 2)
            val first = before.first()
            repo.upsertAccount(first.copy(updatedAt = 1L))
            val ordered = before.map { it.id }.reversed()
            repo.reorderAccounts(ordered)
            val after = repo.loadSnapshot().accounts
            assertEquals(ordered, after.map { it.id })
            ordered.forEachIndexed { index, id ->
                val row = after.first { it.id == id }
                assertEquals(index, row.sortOrder)
                assertTrue(row.updatedAt > 1L)
            }
        } finally {
            repo.close()
        }
    }

    private fun remotePayload(): ByteArray {
        val remote = PortfolioBackupBundle(
            strategyGroups = listOf(
                StrategyGroup.defaultGroup(),
                StrategyGroup(id = "remote-growth", name = "虚构远端成长", icon = "rocket", sortOrder = 2.0),
            ),
            assets = listOf(
                Asset(key = "REMOTE-A", name = "虚构远端A", pool = Pool.OVERSEAS, currency = "USD", sortOrder = 1.0, strategyGroupId = "remote-growth"),
                Asset(key = "REMOTE-B", name = "虚构远端B", pool = Pool.DOMESTIC, currency = "CNY", sortOrder = 2.0),
            ),
            holdings = listOf(
                Holding(assetKey = "REMOTE-A", quantity = 2.0, costBasis = 20.0, currency = "USD", asOfDate = "2031-01-02"),
                Holding(assetKey = "REMOTE-B", quantity = 3.0, costBasis = 30.0, currency = "CNY", asOfDate = "2031-01-02"),
            ),
            fxRates = listOf(FxRate(currency = "USD", rateToCny = 6.5, asOfDate = "2031-01-02", source = "fixture")),
            quotes = listOf(
                Quote(symbol = "REMOTE-A", price = 14.0, currency = "USD", date = "2031-01-02", source = "fixture"),
                Quote(symbol = "REMOTE-B", price = 11.0, currency = "CNY", date = "2031-01-02", source = "fixture"),
            ),
            dividends = listOf(DividendRecord(assetKey = "REMOTE-A", exDate = "2030-12-01", amount = 0.5, currency = "USD", source = "fixture")),
            dividendFetchMeta = listOf(
                DividendFetchMeta(assetKey = "REMOTE-A", status = DividendFetchStatus.OK, source = "fixture", fetchedAt = "2031-01-02 09:00:00"),
                DividendFetchMeta(assetKey = "REMOTE-B", status = DividendFetchStatus.UNAVAILABLE, source = null, fetchedAt = "2031-01-02 09:00:00"),
            ),
        )
        return PortfolioBackupCodec.encodeAssetOnlyJson(
            remote, "虚构Mac设备", exportedAt = "2031-01-02T03:04:05Z",
        ).toByteArray(Charsets.UTF_8)
    }

    @Test
    fun assetOnlyOverwriteKeepsAndroidLedgerAndCreatesRotatingAutoBackups() {
        val repo = newRepository()
        try {
            val accountId = repo.upsertAccount(
                Account(
                    id = 0, uuid = "local-account-uuid", name = "虚构本地账本账户", type = AccountType.RECEIVABLE,
                    currency = "CNY", initialBalance = 12.5, sortOrder = 7, updatedAt = 5L,
                    note = "保留的虚构备注", dueDate = "2031-12-31",
                ),
            )
            val categoryId = repo.upsertCategory(
                Category(
                    id = 0, uuid = "local-category-uuid", name = "虚构本地分类", txType = TxType.EXPENSE,
                    iconKey = "label", colorHex = "#607D8B", sortOrder = 2, isPreset = false, updatedAt = 5L,
                ),
            )
            repo.addOrUpdateTransaction(
                LedgerTransaction(
                    id = 0, uuid = "local-tx-uuid", txType = TxType.EXPENSE, accountId = accountId,
                    categoryId = categoryId, amount = 3.5, currency = "CNY", date = "2031-01-01",
                    timestampMillis = 10L, note = "虚构本地流水", updatedAt = 5L,
                ),
            )
            repo.setThemeId("mint_lilac")
            repo.upsertSecurityHolding(
                Asset(key = "OLD-A", name = "虚构本机旧资产", pool = Pool.DOMESTIC),
                Holding(assetKey = "OLD-A", quantity = 1.0, costBasis = 1.0, currency = "CNY", asOfDate = "2031-01-01"),
                quote("OLD-A"),
            )
            val before = repo.loadSnapshot()
            val payload = remotePayload()
            val preview = PortfolioBackupCodec.inspectAssetOnlyJson(payload)
            assertEquals("虚构Mac设备", preview.deviceName)
            assertEquals("2031-01-02T03:04:05Z", preview.exportedAt)
            assertEquals(2, preview.assetCount)
            assertEquals(2, preview.holdingCount)
            assertEquals(2, preview.strategyGroupCount)

            val applied = repo.overwriteAssetsFromSyncJson(payload)
            assertEquals(preview, applied)
            val after = repo.loadSnapshot()
            assertEquals(before.accounts, after.accounts)
            assertEquals(before.categories, after.categories)
            assertEquals(before.transactions, after.transactions)
            assertEquals(before.syncMeta, after.syncMeta)
            assertTrue(after.accounts.any { it.uuid == "local-account-uuid" && it.note == "保留的虚构备注" && it.dueDate == "2031-12-31" })
            assertEquals(setOf("default", "remote-growth"), after.strategyGroups.map { it.id }.toSet())
            assertEquals(listOf("REMOTE-A", "REMOTE-B"), after.assets.map { it.key })
            assertEquals("remote-growth", after.assets.first { it.key == "REMOTE-A" }.strategyGroupId)
            assertEquals(2, after.holdings.size)
            assertEquals(2, after.quotes.size)
            assertEquals(1, after.fxRates.size)
            assertEquals(6.5, after.fxRates.single().rateToCny, 1e-9)
            val backupsDir = File(context.filesDir, "auto_backups")
            val backups = backupsDir.listFiles { file -> file.isFile && file.name.endsWith(".json") }!!
            assertEquals(1, backups.size)
            val backup = PortfolioBackupCodec.decode(backups.single().readText())
            assertTrue(backup.assets.any { it.key == "OLD-A" })
            val backupLedger = backup.ledgerExtension!!
            assertTrue(backupLedger.accounts.any { it.uuid == "local-account-uuid" && it.note == "保留的虚构备注" })
            assertTrue(backupLedger.transactions.any { it.uuid == "local-tx-uuid" })
            assertEquals("mint_lilac", backupLedger.syncMeta.themeId)

            val exported = repo.exportAssetOnlyJson()
            val root = SimpleJson.parse(String(exported, Charsets.UTF_8)) as JsonValue.JsonObject
            assertEquals(
                setOf(
                    "schema_version", "exported_at", "device_name", "strategy_groups",
                    "assets", "holdings", "quotes", "fx_rates", "dividends", "dividend_fetch_meta",
                    "daily_nav_snapshots",
                ),
                root.entries.keys,
            )
            assertEquals(12L, root.lng("schema_version"))
            assertNull(root.entries["ledger_extension"])
            assertNull(root.entries["quarterly_reports"])
            val exportedPreview = PortfolioBackupCodec.inspectAssetOnlyJson(exported)
            assertEquals(2, exportedPreview.assetCount)
            assertEquals(2, exportedPreview.holdingCount)
            assertEquals(2, exportedPreview.strategyGroupCount)

            for (i in 0 until 11) {
                repo.overwriteAssetsFromSyncJson(payload)
            }
            val retained = backupsDir.listFiles { file -> file.isFile && file.name.endsWith(".json") }!!
            assertEquals(10, retained.size)
            repo.overwriteAssetsFromSyncJson(payload, createAutoBackup = false)
            val afterNoBackup = backupsDir.listFiles { file -> file.isFile && file.name.endsWith(".json") }!!
            assertEquals(10, afterNoBackup.size)
            assertNotNull(repo.loadSnapshot().accounts.firstOrNull { it.uuid == "local-account-uuid" })
        } finally {
            repo.close()
        }
    }

    @Test
    fun freshV6SeedsDefaultBookCategoriesSubcategoriesAndActiveBook() {
        val repo = newRepository()
        try {
            val snapshot = repo.loadSnapshot()
            val book = snapshot.books.single()
            assertEquals(LedgerBook.DEFAULT_UUID, book.uuid)
            assertEquals(LedgerBook.DEFAULT_NAME, book.name)
            assertEquals(LedgerBook.DEFAULT_CURRENCY, book.currency)
            assertNull(book.deletedAt)
            assertEquals(book.id, snapshot.syncMeta.activeBookId)
            assertEquals(DefaultCatalog.categories.size, snapshot.categories.size)
            assertTrue(snapshot.categories.all { it.bookId == book.id })
            val food = snapshot.categories.single { it.name == "餐饮" }
            val subs = snapshot.subcategories
                .filter { it.categoryId == food.id && it.deletedAt == null }
                .sortedBy { it.sortOrder }
                .map { it.name }
            assertEquals(DefaultCatalog.subcategoriesFor("餐饮"), subs)
        } finally {
            repo.close()
        }
    }

    @Test
    fun migratesV5PureCnyKeepsSingleDefaultBookAndAssignsAllNonTransfers() {
        val initial = newRepository()
        val initialSnap = initial.loadSnapshot()
        val foodId = initialSnap.categories.first { it.name == "餐饮" && it.txType == TxType.EXPENSE }.id
        val incomeCatId = initialSnap.categories.first { it.txType == TxType.INCOME }.id
        val accountId = initialSnap.accounts.first().id
        initial.close()

        val file = context.getDatabasePath(LedgerDatabaseHelper.DB_NAME)
        val raw = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            raw.execSQL("DELETE FROM ledger_transactions")
            raw.execSQL("DELETE FROM ledger_subcategories")
            raw.execSQL("DELETE FROM ledger_books")
            raw.execSQL("DELETE FROM sync_meta WHERE key = 'active_book_id'")
            raw.execSQL(
                "INSERT INTO ledger_transactions(uuid, tx_type, account_id, category_id, amount, currency, " +
                    "date, timestamp_millis, updated_at) VALUES " +
                    "('cny-exp','EXPENSE',?,?,12.0,'CNY','2031-01-01',1,1)",
                arrayOf(accountId.toString(), foodId.toString()),
            )
            raw.execSQL(
                "INSERT INTO ledger_transactions(uuid, tx_type, account_id, category_id, amount, currency, " +
                    "date, timestamp_millis, updated_at) VALUES " +
                    "('cny-inc','INCOME',?,?,30.0,'CNY','2031-01-02',2,2)",
                arrayOf(accountId.toString(), incomeCatId.toString()),
            )
            raw.execSQL(
                "INSERT INTO ledger_transactions(uuid, tx_type, account_id, amount, currency, " +
                    "date, timestamp_millis, updated_at) VALUES " +
                    "('cny-xfer','TRANSFER',?,4.0,'CNY','2031-01-03',3,3)",
                arrayOf(accountId.toString()),
            )
            raw.version = 5
        } finally {
            raw.close()
        }

        val repo = newRepository()
        try {
            val snapshot = repo.loadSnapshot()
            assertEquals(1, snapshot.books.size)
            val book = snapshot.books.single()
            assertEquals(LedgerBook.DEFAULT_UUID, book.uuid)
            assertEquals("CNY", book.currency)
            assertEquals(book.id, snapshot.syncMeta.activeBookId)
            assertTrue(snapshot.categories.all { it.bookId == book.id })
            assertTrue(snapshot.transactions.any { it.uuid == "cny-exp" && it.bookId == book.id })
            assertTrue(snapshot.transactions.any { it.uuid == "cny-inc" && it.bookId == book.id })
            assertNull(snapshot.transactions.single { it.uuid == "cny-xfer" }.bookId)
            val foodSubs = snapshot.subcategories
                .filter { it.categoryId == foodId && it.deletedAt == null }
                .map { it.name }
            assertTrue(foodSubs.containsAll(DefaultCatalog.subcategoriesFor("餐饮")))
        } finally {
            repo.close()
        }
    }

    @Test
    fun migratesV5ToV6SplitsCurrenciesAssignsTransfersNullAndKeepsHistoricalSubcategories() {
        val initial = newRepository()
        val initialSnap = initial.loadSnapshot()
        val foodId = initialSnap.categories.first { it.name == "餐饮" && it.txType == TxType.EXPENSE }.id
        val accountId = initialSnap.accounts.first().id
        initial.close()

        val file = context.getDatabasePath(LedgerDatabaseHelper.DB_NAME)
        val raw = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
        var defaultBookId: Long
        try {
            raw.execSQL("DELETE FROM ledger_transactions")
            raw.execSQL("DELETE FROM ledger_subcategories")
            raw.execSQL("DELETE FROM ledger_books")
            raw.execSQL("DELETE FROM sync_meta WHERE key = 'active_book_id'")
            raw.execSQL(
                "INSERT INTO ledger_transactions(uuid, tx_type, account_id, category_id, amount, currency, " +
                    "date, timestamp_millis, subcategory, updated_at) VALUES " +
                    "('mig-cny','EXPENSE',?,?,10.0,'CNY','2031-01-01',1,'自定义历史',1)",
                arrayOf(accountId.toString(), foodId.toString()),
            )
            raw.execSQL(
                "INSERT INTO ledger_transactions(uuid, tx_type, account_id, category_id, amount, currency, " +
                    "date, timestamp_millis, subcategory, updated_at) VALUES " +
                    "('mig-hkd','EXPENSE',?,?,20.0,'hkd','2031-01-02',2,'境外餐',2)",
                arrayOf(accountId.toString(), foodId.toString()),
            )
            raw.execSQL(
                "INSERT INTO ledger_transactions(uuid, tx_type, account_id, category_id, amount, currency, " +
                    "date, timestamp_millis, subcategory, updated_at) VALUES " +
                    "('mig-usd','INCOME',?,?,30.0,'USD','2031-01-03',3,NULL,3)",
                arrayOf(accountId.toString(), foodId.toString()),
            )
            raw.execSQL(
                "INSERT INTO ledger_transactions(uuid, tx_type, account_id, amount, currency, " +
                    "date, timestamp_millis, updated_at) VALUES " +
                    "('mig-xfer','TRANSFER',?,5.0,'CNY','2031-01-04',4,4)",
                arrayOf(accountId.toString()),
            )
            raw.version = 5
        } finally {
            raw.close()
        }

        val repo = newRepository()
        try {
            val snapshot = repo.loadSnapshot()
            val defaultBook = snapshot.books.single { it.uuid == LedgerBook.DEFAULT_UUID }
            defaultBookId = defaultBook.id
            val hkdBook = snapshot.books.single { it.uuid == "book-migrated-HKD" }
            assertEquals("港币账本", hkdBook.name)
            assertEquals("HKD", hkdBook.currency)
            val usdBook = snapshot.books.single { it.uuid == "book-migrated-USD" }
            assertEquals("美元账本", usdBook.name)
            assertEquals("USD", usdBook.currency)
            assertEquals(snapshot.books.size, snapshot.books.count { it.deletedAt == null })
            assertEquals(defaultBookId, snapshot.syncMeta.activeBookId)

            val byUuid = snapshot.transactions.associateBy { it.uuid }
            assertEquals(defaultBookId, byUuid.getValue("mig-cny").bookId)
            assertEquals(hkdBook.id, byUuid.getValue("mig-hkd").bookId)
            assertEquals(usdBook.id, byUuid.getValue("mig-usd").bookId)
            assertNull(byUuid.getValue("mig-xfer").bookId)
            assertNull(byUuid.getValue("mig-xfer").deletedAt)

            val hkdFood = snapshot.categories.single {
                it.id == byUuid.getValue("mig-hkd").categoryId
            }
            assertEquals("餐饮", hkdFood.name)
            assertEquals(hkdBook.id, hkdFood.bookId)
            assertTrue(hkdFood.id != foodId)
            val defaultFoodSubs = snapshot.subcategories
                .filter { it.categoryId == foodId && it.deletedAt == null }
                .map { it.name }
            assertTrue("早餐" in defaultFoodSubs)
            assertTrue("自定义历史" in defaultFoodSubs)
            assertTrue("境外餐" in defaultFoodSubs)
            val hkdFoodSubs = snapshot.subcategories
                .filter { it.categoryId == hkdFood.id && it.deletedAt == null }
                .map { it.name }
            assertTrue("早餐" in hkdFoodSubs)
            assertTrue("境外餐" in hkdFoodSubs)
        } finally {
            repo.close()
        }

        val raw2 = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            val booksBefore = queryStrings(raw2, "SELECT COUNT(*) FROM ledger_books")
            val catsBefore = queryStrings(raw2, "SELECT COUNT(*) FROM ledger_categories")
            val subsBefore = queryStrings(raw2, "SELECT COUNT(*) FROM ledger_subcategories")
            LedgerSchemaMigrator.migrateToV6(raw2)
            LedgerSchemaMigrator.migrateToV6(raw2)
            assertEquals(booksBefore, queryStrings(raw2, "SELECT COUNT(*) FROM ledger_books"))
            assertEquals(catsBefore, queryStrings(raw2, "SELECT COUNT(*) FROM ledger_categories"))
            assertEquals(subsBefore, queryStrings(raw2, "SELECT COUNT(*) FROM ledger_subcategories"))
            assertEquals(
                listOf(defaultBookId.toString()),
                queryStrings(raw2, "SELECT value FROM sync_meta WHERE key = 'active_book_id'"),
            )
        } finally {
            raw2.close()
        }
    }

    @Test
    fun bookCrudTemplatesRenameReorderDeleteCascadeAndActiveBookSwitch() {
        val repo = newRepository()
        try {
            val defaultBook = repo.loadSnapshot().books.single()
            val created = repo.createBook("  虚构旅行  ", "hkd")
            assertEquals("虚构旅行", created.name)
            assertEquals("HKD", created.currency)
            val afterCreate = repo.loadSnapshot()
            assertEquals(2, afterCreate.books.count { it.deletedAt == null })
            val createdCats = afterCreate.categories.filter { it.bookId == created.id && it.deletedAt == null }
            assertEquals(DefaultCatalog.categories.size, createdCats.size)
            assertTrue(afterCreate.subcategories.any { it.categoryId == createdCats.first().id })

            val copied = repo.createBook("虚构复制", "USD", copyCategoriesFromBookId = defaultBook.id)
            val afterCopy = repo.loadSnapshot()
            val defaultCats = afterCopy.categories.filter { it.bookId == defaultBook.id && it.deletedAt == null }
            val copiedCats = afterCopy.categories.filter { it.bookId == copied.id && it.deletedAt == null }
            assertEquals(defaultCats.map { it.name }.toSet(), copiedCats.map { it.name }.toSet())
            assertTrue(defaultCats.map { it.uuid }.toSet().intersect(copiedCats.map { it.uuid }.toSet()).isEmpty())
            val defaultSubs = afterCopy.subcategories.filter { it.categoryId == defaultCats.first().id && it.deletedAt == null }
            val copiedSubs = afterCopy.subcategories.filter { it.categoryId == copiedCats.first().id && it.deletedAt == null }
            assertEquals(defaultSubs.size, copiedSubs.size)

            try {
                repo.createBook("   ", "CNY")
                fail("blank name must be rejected")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().isNotBlank())
            }
            try {
                repo.createBook("虚构币种空", "   ")
                fail("blank currency must be rejected")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().isNotBlank())
            }
            try {
                repo.renameBook(created.id, "  ")
                fail("blank rename must be rejected")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().isNotBlank())
            }

            repo.renameBook(created.id, "虚构改名")
            assertEquals("虚构改名", repo.loadSnapshot().books.single { it.id == created.id }.name)
            assertEquals("HKD", repo.loadSnapshot().books.single { it.id == created.id }.currency)

            repo.reorderBooks(listOf(copied.id, created.id, defaultBook.id))
            assertEquals(
                listOf(copied.id, created.id, defaultBook.id),
                repo.loadSnapshot().books.filter { it.deletedAt == null }.map { it.id },
            )
            repo.setActiveBookId(copied.id)
            assertEquals(copied.id, repo.loadSnapshot().syncMeta.activeBookId)

            val accountA = repo.upsertAccount(
                Account(id = 0, uuid = "book-acc-a", name = "虚构钱包A", type = AccountType.CASH, currency = "CNY", initialBalance = 1000.0),
            )
            val accountB = repo.upsertAccount(
                Account(id = 0, uuid = "book-acc-b", name = "虚构钱包B", type = AccountType.CASH, currency = "CNY", initialBalance = 0.0),
            )
            val food = repo.loadSnapshot().categories.first { it.bookId == created.id && it.name == "餐饮" }
            val income = repo.loadSnapshot().categories.first { it.bookId == created.id && it.txType == TxType.INCOME }
            repo.addOrUpdateTransaction(
                LedgerTransaction(
                    id = 0, uuid = "del-income", txType = TxType.INCOME, accountId = accountA,
                    categoryId = income.id, amount = 200.0, currency = "CNY", date = "2031-02-01",
                    timestampMillis = 10L, bookId = created.id,
                ),
            )
            repo.addOrUpdateTransaction(
                LedgerTransaction(
                    id = 0, uuid = "del-expense", txType = TxType.EXPENSE, accountId = accountA,
                    categoryId = food.id, amount = 50.0, currency = "CNY", date = "2031-02-02",
                    timestampMillis = 20L, bookId = created.id,
                ),
            )
            repo.addOrUpdateTransaction(
                LedgerTransaction(
                    id = 0, uuid = "global-xfer", txType = TxType.TRANSFER, accountId = accountA,
                    toAccountId = accountB, amount = 100.0, currency = "CNY", date = "2031-02-03",
                    timestampMillis = 30L, bookId = created.id,
                ),
            )
            val beforeDelete = repo.loadSnapshot()
            val fxBefore = ValuationEngine.fxRateMap(beforeDelete.fxRates)
            assertEquals(1050.0, ValuationEngine.accountBalances(beforeDelete.accounts, beforeDelete.transactions, fxBefore).balanceOf(accountA)!!, 1e-9)

            repo.deleteBook(created.id)
            val afterDelete = repo.loadSnapshot()
            assertNotNull(afterDelete.books.single { it.id == created.id }.deletedAt)
            val deleted = afterDelete.transactions.first { it.uuid == "del-expense" }
            assertNotNull(deleted.deletedAt)
            assertNotNull(afterDelete.transactions.first { it.uuid == "del-income" }.deletedAt)
            val transfer = afterDelete.transactions.single { it.uuid == "global-xfer" }
            assertNull(transfer.deletedAt)
            assertNull(transfer.bookId)
            assertEquals(
                beforeDelete.accounts.count { it.deletedAt == null },
                afterDelete.accounts.count { it.deletedAt == null },
            )
            assertTrue(afterDelete.accounts.any { it.id == accountA && it.deletedAt == null })
            assertTrue(afterDelete.accounts.any { it.id == accountB && it.deletedAt == null })
            assertTrue(afterDelete.categories.filter { it.bookId == created.id }.all { it.deletedAt != null })
            val deletedCatIds = afterDelete.categories.filter { it.bookId == created.id }.map { it.id }.toSet()
            assertTrue(afterDelete.subcategories.filter { it.categoryId in deletedCatIds }.all { it.deletedAt != null })
            assertEquals(copied.id, afterDelete.syncMeta.activeBookId)
            val fxAfter = ValuationEngine.fxRateMap(afterDelete.fxRates)
            val balancesAfter = ValuationEngine.accountBalances(afterDelete.accounts, afterDelete.transactions, fxAfter)
            assertEquals(900.0, balancesAfter.balanceOf(accountA)!!, 1e-9)
            assertEquals(100.0, balancesAfter.balanceOf(accountB)!!, 1e-9)

            repo.deleteBook(copied.id)
            try {
                repo.deleteBook(defaultBook.id)
                fail("last active book must not be deleted")
            } catch (expected: IllegalStateException) {
                assertEquals("至少保留一个账本", expected.message)
            }
            val remaining = repo.loadSnapshot()
            assertEquals(listOf(defaultBook.id), remaining.books.filter { it.deletedAt == null }.map { it.id })
            assertEquals(defaultBook.id, remaining.syncMeta.activeBookId)
        } finally {
            repo.close()
        }
    }

    @Test
    fun categoryAndSubcategoryCrudPreserveHistoryGuardLastPresetAndRestoreDefaults() {
        val repo = newRepository()
        try {
            val book = repo.loadSnapshot().books.single()
            val customId = repo.upsertCategory(
                Category(
                    id = 0, uuid = "custom-cat-uuid", name = "虚构自定义分类", txType = TxType.EXPENSE,
                    iconKey = "label", colorHex = "#90A4AE", sortOrder = 50, isPreset = false,
                    updatedAt = 10L, bookId = book.id,
                ),
            )
            val snapAfterCat = repo.loadSnapshot()
            assertEquals(book.id, snapAfterCat.categories.single { it.id == customId }.bookId)
            val activeExpenses = snapAfterCat.categories
                .filter { it.bookId == book.id && it.txType == TxType.EXPENSE && it.deletedAt == null }
            repo.reorderCategories(book.id, TxType.EXPENSE, activeExpenses.map { it.id }.reversed())
            val reordered = repo.loadSnapshot().categories
                .filter { it.bookId == book.id && it.txType == TxType.EXPENSE && it.deletedAt == null }
                .sortedBy { it.sortOrder }
            assertEquals(activeExpenses.map { it.id }.reversed(), reordered.map { it.id })

            val sub1 = repo.upsertSubcategory(
                Subcategory(id = 0, uuid = "sub-1-uuid", categoryId = customId, name = "子类一", sortOrder = 0, updatedAt = 11L),
            )
            try {
                repo.upsertSubcategory(
                    Subcategory(id = 0, uuid = "sub-dup-uuid", categoryId = customId, name = "子类一", sortOrder = 1, updatedAt = 12L),
                )
                fail("duplicate subcategory name must be rejected")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().isNotBlank())
            }
            repo.upsertSubcategory(
                Subcategory(id = sub1, uuid = "sub-1-uuid", categoryId = customId, name = "子类一改", sortOrder = 0, updatedAt = 13L),
            )
            val sub2 = repo.upsertSubcategory(
                Subcategory(id = 0, uuid = "sub-2-uuid", categoryId = customId, name = "子类二", sortOrder = 1, updatedAt = 14L),
            )
            assertEquals(
                "子类一改",
                repo.loadSnapshot().subcategories.single { it.id == sub1 }.name,
            )
            repo.reorderSubcategories(customId, listOf(sub2, sub1))
            val reorderedSubs = repo.loadSnapshot().subcategories
                .filter { it.categoryId == customId && it.deletedAt == null }
                .sortedBy { it.sortOrder }
            assertEquals(listOf(sub2, sub1), reorderedSubs.map { it.id })

            val accountId = repo.loadSnapshot().accounts.first().id
            repo.addOrUpdateTransaction(
                LedgerTransaction(
                    id = 0, uuid = "hist-cat-tx", txType = TxType.EXPENSE, accountId = accountId,
                    categoryId = customId, amount = 12.0, currency = "CNY", date = "2031-03-01",
                    timestampMillis = 15L, bookId = book.id, subcategory = "子类一改",
                ),
            )
            repo.softDeleteSubcategory(sub1)
            repo.softDeleteCategory(customId)
            val afterDelete = repo.loadSnapshot()
            assertNotNull(afterDelete.subcategories.single { it.id == sub1 }.deletedAt)
            assertNotNull(afterDelete.categories.single { it.id == customId }.deletedAt)
            val histTx = afterDelete.transactions.single { it.uuid == "hist-cat-tx" }
            assertEquals(customId, histTx.categoryId)
            assertEquals("子类一改", histTx.subcategory)

            // Delete all but one active expense category then assert guard.
            val expenseIds = afterDelete.categories
                .filter { it.bookId == book.id && it.txType == TxType.EXPENSE && it.deletedAt == null }
                .map { it.id }
            assertTrue(expenseIds.size > 1)
            expenseIds.dropLast(1).forEach { repo.softDeleteCategory(it) }
            try {
                repo.softDeleteCategory(expenseIds.last())
                fail("last category of a type must not be deleted")
            } catch (expected: IllegalStateException) {
                assertEquals("每种类型至少保留一个分类", expected.message)
            }

            // Soft delete one preset subcategory then restore defaults for expense type.
            val food = repo.loadSnapshot().categories.first { it.name == "餐饮" && it.txType == TxType.EXPENSE && it.bookId == book.id }
            val breakfast = repo.loadSnapshot().subcategories.first { it.categoryId == food.id && it.name == "早餐" && it.deletedAt == null }
            repo.softDeleteSubcategory(breakfast.id)
            repo.restoreDefaultCategories(book.id, TxType.EXPENSE)
            val restored = repo.loadSnapshot()
            val activeExpenseNames = restored.categories
                .filter { it.bookId == book.id && it.txType == TxType.EXPENSE && it.deletedAt == null }
                .map { it.name }
            assertTrue(activeExpenseNames.containsAll(DefaultCatalog.expenseCategories.map { it.name }))
            assertFalse("虚构自定义分类" in activeExpenseNames)
            val restoredFood = restored.categories.single { it.name == "餐饮" && it.bookId == book.id }
            val restoredSubs = restored.subcategories
                .filter { it.categoryId == restoredFood.id && it.deletedAt == null }
                .map { it.name }
            assertTrue(restoredSubs.containsAll(DefaultCatalog.subcategoriesFor("餐饮")))
        } finally {
            repo.close()
        }
    }

    @Test
    fun foreignAccountExpenseUsesAutoFxOrManualAccountAmountWithoutChangingBookStats() {
        val repo = newRepository()
        try {
            val book = repo.loadSnapshot().books.single()
            val category = repo.loadSnapshot().categories.first { it.txType == TxType.EXPENSE && it.bookId == book.id }
            val usdAccount = repo.upsertAccount(
                Account(id = 0, uuid = "usd-account", name = "虚构美元账户", type = AccountType.DEBIT, currency = "USD", initialBalance = 100.0),
            )
            val txUuid = "fx-tx-uuid"
            repo.addOrUpdateTransaction(
                LedgerTransaction(
                    id = 0, uuid = txUuid, txType = TxType.EXPENSE, accountId = usdAccount,
                    categoryId = category.id, amount = 100.0, currency = "HKD", date = "2031-05-01",
                    timestampMillis = 1L, bookId = book.id,
                ),
            )
            var snapshot = repo.loadSnapshot()
            val fx = ValuationEngine.fxRateMap(snapshot.fxRates)
            var balance = ValuationEngine.accountBalances(snapshot.accounts, snapshot.transactions, fx).balanceOf(usdAccount)!!
            assertEquals(100.0 - 100.0 * 0.92 / 7.2, balance, 1e-9)
            var monthly = ValuationEngine.monthlySummary(snapshot.transactions, snapshot.categories, 2031, 5, fx, book.id)
            assertEquals(92.0, monthly.expenseCny, 1e-9)

            val original = snapshot.transactions.single { it.uuid == txUuid }
            repo.addOrUpdateTransaction(original.copy(accountAmount = 20.0, updatedAt = 2L))
            snapshot = repo.loadSnapshot()
            balance = ValuationEngine.accountBalances(snapshot.accounts, snapshot.transactions, fx).balanceOf(usdAccount)!!
            assertEquals(80.0, balance, 1e-9)
            monthly = ValuationEngine.monthlySummary(snapshot.transactions, snapshot.categories, 2031, 5, fx, book.id)
            assertEquals(92.0, monthly.expenseCny, 1e-9)
            assertEquals(20.0, snapshot.transactions.single { it.uuid == txUuid }.accountAmount!!, 1e-9)

            repo.addOrUpdateTransaction(original.copy(accountAmount = 15.5, updatedAt = 3L))
            snapshot = repo.loadSnapshot()
            balance = ValuationEngine.accountBalances(snapshot.accounts, snapshot.transactions, fx).balanceOf(usdAccount)!!
            assertEquals(84.5, balance, 1e-9)
            assertEquals(92.0, ValuationEngine.monthlySummary(
                snapshot.transactions, snapshot.categories, 2031, 5, fx, book.id,
            ).expenseCny, 1e-9)
        } finally {
            repo.close()
        }
    }

    @Test
    fun moveAssetToStrategyGroupIsAtomicAndLeavesDailyNavSnapshotsUntouched() {
        val repo = newRepository()
        try {
            val holding = Holding(assetKey = "DEMO-A", quantity = 1.0, costBasis = 10.0, currency = "CNY", asOfDate = "2027-01-01")
            listOf("DEMO-A", "DEMO-B", "DEMO-C").forEach { key ->
                repo.upsertSecurityHolding(
                    Asset(key = key, name = "虚构$key", pool = Pool.DOMESTIC),
                    holding.copy(assetKey = key),
                    quote(key),
                )
            }
            repo.saveStrategyGroup(StrategyGroup(id = "growth", name = "虚构成长"))
            repo.saveStrategyGroup(StrategyGroup(id = "income", name = "虚构稳健"))
            val snapsBefore = repo.recordAndBackfillDailyNav("2027-01-01")
            assertTrue(snapsBefore.isNotEmpty())

            repo.moveAssetToStrategyGroup("DEMO-A", "growth", listOf("DEMO-B", "DEMO-A", "DEMO-C"))
            var snapshot = repo.loadSnapshot()
            assertEquals("growth", snapshot.assets.single { it.key == "DEMO-A" }.strategyGroupId)
            assertEquals(
                listOf(0.0, 1.0, 2.0),
                listOf("DEMO-B", "DEMO-A", "DEMO-C").map { key ->
                    snapshot.assets.single { it.key == key }.sortOrder!!
                },
            )
            assertEquals(snapsBefore, snapshot.dailyNavSnapshots)

            repo.moveAssetToStrategyGroup("DEMO-B", "income", emptyList())
            snapshot = repo.loadSnapshot()
            assertEquals("income", snapshot.assets.single { it.key == "DEMO-B" }.strategyGroupId)
            assertEquals(snapsBefore, snapshot.dailyNavSnapshots)

            repo.moveAssetToStrategyGroup("DEMO-A", StrategyGroup.DEFAULT_ID, listOf("DEMO-C", "DEMO-A"))
            snapshot = repo.loadSnapshot()
            assertEquals(StrategyGroup.DEFAULT_ID, snapshot.assets.single { it.key == "DEMO-A" }.strategyGroupId)
            assertEquals(snapsBefore, snapshot.dailyNavSnapshots)

            val beforeFailure = snapshot.assets.associate { it.key to (it.strategyGroupId to it.sortOrder) }
            try {
                repo.moveAssetToStrategyGroup("DEMO-C", "missing-group", listOf("DEMO-C", "DEMO-A"))
                fail("unknown strategy group must roll back")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().isNotBlank())
            }
            snapshot = repo.loadSnapshot()
            assertEquals(beforeFailure, snapshot.assets.associate { it.key to (it.strategyGroupId to it.sortOrder) })
            assertEquals(snapsBefore, snapshot.dailyNavSnapshots)
        } finally {
            repo.close()
        }
    }

    @Test
    fun backupExportImportRestoresBooksSubcategoriesAccountAmountAndActiveBook() {
        val repo = newRepository()
        try {
            val defaultBook = repo.loadSnapshot().books.single()
            val hkdBook = repo.createBook("虚构港币", "HKD", copyCategoriesFromBookId = defaultBook.id)
            val hkdFood = repo.loadSnapshot().categories.first {
                it.bookId == hkdBook.id && it.name == "餐饮" && it.txType == TxType.EXPENSE
            }
            val subId = repo.upsertSubcategory(
                Subcategory(id = 0, uuid = "backup-sub-uuid", categoryId = hkdFood.id, name = "境外子类", sortOrder = 99, updatedAt = 20L),
            )
            val accountId = repo.upsertAccount(
                Account(id = 0, uuid = "backup-account", name = "虚构多币账户", type = AccountType.DEBIT, currency = "USD", initialBalance = 50.0),
            )
            repo.addOrUpdateTransaction(
                LedgerTransaction(
                    id = 0, uuid = "backup-tx", txType = TxType.EXPENSE, accountId = accountId,
                    categoryId = hkdFood.id, amount = 100.0, currency = "HKD", date = "2031-06-01",
                    timestampMillis = 5L, bookId = hkdBook.id, subcategory = "境外子类", accountAmount = 13.5,
                ),
            )
            repo.setActiveBookId(hkdBook.id)
            val before = repo.loadSnapshot()
            val json = repo.exportBackupJson()

            val report = repo.importBackupJson(json, clearLedger = true)
            assertEquals(1, report.transactionsImported)
            val after = repo.loadSnapshot()
            val restoredDefault = after.books.single { it.uuid == LedgerBook.DEFAULT_UUID && it.deletedAt == null }
            val restoredHkd = after.books.single { it.uuid == hkdBook.uuid && it.deletedAt == null }
            assertEquals("虚构港币", restoredHkd.name)
            assertEquals("HKD", restoredHkd.currency)
            assertEquals(restoredHkd.id, after.syncMeta.activeBookId)
            val restoredTx = after.transactions.single { it.uuid == "backup-tx" }
            assertEquals(restoredHkd.id, restoredTx.bookId)
            assertEquals(13.5, restoredTx.accountAmount!!, 1e-9)
            val restoredCat = after.categories.single { it.id == restoredTx.categoryId }
            assertEquals(restoredHkd.id, restoredCat.bookId)
            assertTrue(after.subcategories.any { it.uuid == "backup-sub-uuid" && it.categoryId == restoredCat.id })
            assertEquals(before.accounts.count { it.deletedAt == null }, after.accounts.count { it.deletedAt == null })
            assertTrue(after.books.any { it.id == restoredDefault.id })
            assertTrue(after.categories.any { it.bookId == restoredDefault.id && it.name == "餐饮" })
            assertEquals(subId, before.subcategories.single { it.uuid == "backup-sub-uuid" }.id)

            // Legacy v1 backup import goes through the same currency split + default subcategory seeding.
            val legacy = PortfolioBackupBundle(
                ledgerExtension = LedgerExtension(
                    ledgerSchemaVersion = 1,
                    syncMeta = SyncMeta(deviceId = "legacy-import-device", schemaVersion = 1),
                    accounts = listOf(
                        Account(id = 1, uuid = "legacy-import-acc", name = "虚构旧账户", type = AccountType.CASH, currency = "CNY"),
                    ),
                    categories = listOf(
                        Category(
                            id = 7, uuid = "legacy-import-cat", name = "餐饮", txType = TxType.EXPENSE,
                            iconKey = "restaurant", colorHex = "#FECC5A", sortOrder = 0,
                            isPreset = true, updatedAt = 1L,
                        ),
                    ),
                    transactions = listOf(
                        LedgerTransaction(
                            id = 8, uuid = "legacy-import-tx", txType = TxType.EXPENSE, accountId = 1,
                            categoryId = 7, amount = 15.0, currency = "USD", date = "2031-07-01",
                            timestampMillis = 9L, subcategory = "旧二级",
                        ),
                    ),
                ),
            )
            val legacyJson = PortfolioBackupCodec.encode(legacy)
            repo.importBackupJson(legacyJson, clearLedger = true)
            val migrated = repo.loadSnapshot()
            val migratedUsd = migrated.books.single { it.uuid == "book-migrated-USD" && it.deletedAt == null }
            val migratedTx = migrated.transactions.single { it.uuid == "legacy-import-tx" }
            assertEquals(migratedUsd.id, migratedTx.bookId)
            val migratedCat = migrated.categories.single { it.id == migratedTx.categoryId }
            assertEquals(migratedUsd.id, migratedCat.bookId)
            assertTrue(migrated.subcategories.any { it.categoryId == migratedCat.id && it.name == "旧二级" && it.deletedAt == null })
            assertTrue(migrated.subcategories.any { it.categoryId == migratedCat.id && it.name == "午餐" && it.deletedAt == null })
        } finally {
            repo.close()
        }
    }

    @Test
    fun migratesV5SoftDeletedCategoryAndForeignTransactionToBookScopedDeletedCopy() {
        val initial = newRepository()
        val initialSnap = initial.loadSnapshot()
        val foodId = initialSnap.categories.first { it.name == "餐饮" && it.txType == TxType.EXPENSE }.id
        val accountId = initialSnap.accounts.first().id
        initial.close()

        val file = context.getDatabasePath(LedgerDatabaseHelper.DB_NAME)
        val raw = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            raw.execSQL("DELETE FROM ledger_transactions")
            raw.execSQL("DELETE FROM ledger_subcategories")
            raw.execSQL("DELETE FROM ledger_books")
            raw.execSQL("DELETE FROM sync_meta WHERE key = 'active_book_id'")
            raw.execSQL(
                "UPDATE ledger_categories SET deleted_at = 5555 WHERE id = ?",
                arrayOf(foodId.toString()),
            )
            raw.execSQL(
                "INSERT INTO ledger_transactions(uuid, tx_type, account_id, category_id, amount, currency, " +
                    "date, timestamp_millis, updated_at) VALUES " +
                    "('soft-del-hkd','EXPENSE',?,?,20.0,'HKD','2031-01-02',2,2)",
                arrayOf(accountId.toString(), foodId.toString()),
            )
            raw.version = 5
        } finally {
            raw.close()
        }

        val repo = newRepository()
        try {
            val snapshot = repo.loadSnapshot()
            val defaultBook = snapshot.books.single { it.uuid == LedgerBook.DEFAULT_UUID }
            val hkdBook = snapshot.books.single { it.uuid == "book-migrated-HKD" }
            val tx = snapshot.transactions.single { it.uuid == "soft-del-hkd" }
            assertEquals(hkdBook.id, tx.bookId)
            val hkdCategory = snapshot.categories.single { it.id == tx.categoryId }
            assertEquals(hkdBook.id, hkdCategory.bookId)
            assertTrue(hkdCategory.id != foodId)
            assertEquals("餐饮", hkdCategory.name)
            assertNotNull(hkdCategory.deletedAt)
            val defaultCategory = snapshot.categories.single { it.id == foodId }
            assertEquals(defaultBook.id, defaultCategory.bookId)
            assertNotNull(defaultCategory.deletedAt)
        } finally {
            repo.close()
        }
    }

    @Test
    fun mergeImportAfterDeletingDefaultBookPlacesDataInActiveBook() {
        val repo = newRepository()
        try {
            val defaultBook = repo.loadSnapshot().books.single()
            val hkdBook = repo.createBook("虚构港币", "HKD")
            repo.deleteBook(defaultBook.id)
            val before = repo.loadSnapshot()
            assertNotNull(before.books.single { it.id == defaultBook.id }.deletedAt)
            assertEquals(hkdBook.id, before.syncMeta.activeBookId)

            val legacy = PortfolioBackupBundle(
                ledgerExtension = LedgerExtension(
                    ledgerSchemaVersion = 1,
                    syncMeta = SyncMeta(deviceId = "merge-device", schemaVersion = 1),
                    accounts = listOf(
                        Account(
                            id = 1, uuid = "merge-acc", name = "虚构合并账户",
                            type = AccountType.CASH, currency = "CNY",
                        ),
                    ),
                    categories = listOf(
                        Category(
                            id = 7, uuid = "merge-cat", name = "餐饮", txType = TxType.EXPENSE,
                            iconKey = "restaurant", colorHex = "#FECC5A", sortOrder = 0,
                            isPreset = true, updatedAt = 1L,
                        ),
                    ),
                    transactions = listOf(
                        LedgerTransaction(
                            id = 8, uuid = "merge-tx", txType = TxType.EXPENSE, accountId = 1,
                            categoryId = 7, amount = 15.0, currency = "CNY", date = "2031-07-01",
                            timestampMillis = 9L,
                        ),
                    ),
                ),
            )
            val json = PortfolioBackupCodec.encode(legacy)
            repo.importBackupJson(json, clearPortfolio = false, clearLedger = false)
            val after = repo.loadSnapshot()
            val tx = after.transactions.single { it.uuid == "merge-tx" }
            assertEquals(hkdBook.id, tx.bookId)
            val txBook = after.books.single { it.id == tx.bookId }
            assertNull(txBook.deletedAt)
            val category = after.categories.single { it.id == tx.categoryId }
            assertEquals(hkdBook.id, category.bookId)
            assertNull(category.deletedAt)
        } finally {
            repo.close()
        }
    }
}
