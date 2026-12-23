package io.portfoliomanager.android.data

import android.database.sqlite.SQLiteDatabase
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.DividendFetchMeta
import io.portfoliomanager.android.domain.DividendFetchStatus
import io.portfoliomanager.android.domain.DividendRecord
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.Pool
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.domain.StrategyGroup
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.domain.UiDensity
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
            assertEquals(5, db.version)
            assertEquals(5, LedgerDatabaseHelper.DB_VERSION)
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
}
