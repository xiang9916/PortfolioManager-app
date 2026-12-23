package io.portfoliomanager.android.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.compose.runtime.Immutable
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.AssetIdentity
import io.portfoliomanager.android.domain.AssetMarket
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.DailyNavSnapshot
import io.portfoliomanager.android.domain.DailyNavSnapshotEngine
import io.portfoliomanager.android.domain.DividendFetchMeta
import io.portfoliomanager.android.domain.DividendFetchStatus
import io.portfoliomanager.android.domain.DividendRecord
import io.portfoliomanager.android.domain.FinancialPeriod
import io.portfoliomanager.android.domain.FIRST_DAILY_NAV_SNAPSHOT_DATE
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.IncomePeriod
import io.portfoliomanager.android.domain.LEDGER_SCHEMA_VERSION
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.Pool
import io.portfoliomanager.android.domain.PricePoint
import io.portfoliomanager.android.domain.QuarterlyReport
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.domain.Snapshot
import io.portfoliomanager.android.domain.StrategyGroup
import io.portfoliomanager.android.domain.SyncMeta
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.domain.UiDensity
import io.portfoliomanager.android.domain.ValuationEngine
import java.io.File
import java.time.Instant
import java.util.Locale
import java.util.UUID

@Immutable
data class AppSnapshot(
    val accounts: List<Account>,
    val categories: List<Category>,
    val transactions: List<LedgerTransaction>,
    val assets: List<Asset>,
    val holdings: List<Holding>,
    val fxRates: List<FxRate>,
    val quotes: List<Quote>,
    val syncMeta: SyncMeta,
    val strategyGroups: List<StrategyGroup> = emptyList(),
    val dailyNavSnapshots: List<DailyNavSnapshot> = emptyList(),
)

/** 兼容旧称：账本快照即 AppSnapshot。 */
typealias LedgerSnapshot = AppSnapshot

data class JsonImportReport(
    val assetsImported: Int,
    val holdingsImported: Int,
    val quotesImported: Int,
    val fxRatesImported: Int,
    val accountsImported: Int,
    val transactionsImported: Int,
)

data class CsvImportReport(
    val format: CsvFormat,
    val importedCount: Int,
    val duplicateSkipped: Int,
    val invalidSkipped: Int,
    val warnings: List<String>,
)

data class XlsxImportReport(
    val accountsImported: Int,
    val categoriesImported: Int,
    val recordsImported: Int,
    val transfersImported: Int,
    val adjustmentsImported: Int,
    val feesImported: Int,
    val duplicateSkipped: Int,
    val invalidSkipped: Int,
    val warnings: List<String>,
)

/** CSV 等价去重键：字段口径与历史 SQL 的 IFNULL 归一化逐项一致。 */
private data class CsvTransactionMatchKey(
    val txType: TxType,
    val accountId: Long,
    val date: String,
    val timestampMillis: Long,
    val amount: Double,
    val currency: String,
    val toAccountId: Long,
    val categoryId: Long,
    val note: String,
    val linkedAssetKey: String,
    val subcategory: String,
)

private fun LedgerTransaction.csvMatchKey(): CsvTransactionMatchKey = CsvTransactionMatchKey(
    txType = txType,
    accountId = accountId,
    date = date,
    timestampMillis = timestampMillis,
    amount = amount,
    currency = currency,
    toAccountId = toAccountId ?: -1L,
    categoryId = categoryId ?: -1L,
    note = note,
    linkedAssetKey = linkedAssetKey ?: "",
    subcategory = subcategory ?: "",
)

class LedgerRepository(private val helper: LedgerDatabaseHelper) : LedgerStore {
    constructor(context: Context) : this(LedgerDatabaseHelper(context))

    @Synchronized
    override fun close() {
        helper.close()
    }

    @Synchronized
    override fun loadSnapshot(): AppSnapshot {
        val db = helper.readableDatabase
        val syncMeta = readSyncMeta(db)
        return AppSnapshot(
            accounts = readAccounts(db),
            categories = readCategories(db),
            transactions = readTransactions(db),
            assets = readAssets(db),
            holdings = readHoldings(db),
            fxRates = readFxRates(db),
            quotes = readQuotes(db),
            syncMeta = syncMeta,
            strategyGroups = readStrategyGroups(db),
            dailyNavSnapshots = readDailyNavSnapshots(db),
        )
    }

    /** 持久化当前外观主题 id（sync_meta.theme_id）。 */
    @Synchronized
    override fun setThemeId(themeId: String) {
        val db = helper.writableDatabase
        val values = ContentValues().apply {
            put("key", "theme_id")
            put("value", themeId)
        }
        db.insertWithOnConflict("sync_meta", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** 持久化当前显示密度 id（sync_meta.ui_density）。 */
    @Synchronized
    override fun setUiDensity(densityId: String) {
        val db = helper.writableDatabase
        val values = ContentValues().apply {
            put("key", "ui_density")
            put("value", densityId)
        }
        db.insertWithOnConflict("sync_meta", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    override fun upsertAccount(account: Account): Long {
        val db = helper.writableDatabase
        val existingByUuid = findIdBy(db, "ledger_accounts", "uuid", account.uuid)
        val existingById = if (account.id > 0) findIdBy(db, "ledger_accounts", "id", account.id) else null
        val values = accountValues(account)
        return when {
            existingByUuid != null -> {
                db.update("ledger_accounts", values, "id = ?", arrayOf(existingByUuid.toString()))
                existingByUuid
            }
            existingById != null -> {
                db.update("ledger_accounts", values, "id = ?", arrayOf(existingById.toString()))
                existingById
            }
            else -> {
                if (account.id > 0) values.put("id", account.id)
                db.insertOrThrow("ledger_accounts", null, values)
            }
        }
    }

    @Synchronized
    override fun softDeleteAccount(accountId: Long, deletedAt: Long): Int {
        val values = ContentValues().apply {
            put("deleted_at", deletedAt)
            put("updated_at", deletedAt)
        }
        return helper.writableDatabase.update(
            "ledger_accounts", values, "id = ?", arrayOf(accountId.toString()),
        )
    }

    @Synchronized
    override fun upsertCategory(category: Category): Long {
        val db = helper.writableDatabase
        val existingByUuid = findIdBy(db, "ledger_categories", "uuid", category.uuid)
        val existingById = if (category.id > 0) findIdBy(db, "ledger_categories", "id", category.id) else null
        val values = categoryValues(category)
        return when {
            existingByUuid != null -> {
                db.update("ledger_categories", values, "id = ?", arrayOf(existingByUuid.toString()))
                existingByUuid
            }
            existingById != null -> {
                db.update("ledger_categories", values, "id = ?", arrayOf(existingById.toString()))
                existingById
            }
            else -> {
                if (category.id > 0) values.put("id", category.id)
                db.insertOrThrow("ledger_categories", null, values)
            }
        }
    }

    @Synchronized
    override fun addOrUpdateTransaction(transaction: LedgerTransaction): Long {
        val db = helper.writableDatabase
        val existingByUuid = findIdBy(db, "ledger_transactions", "uuid", transaction.uuid)
        val existingById = if (transaction.id > 0) findIdBy(db, "ledger_transactions", "id", transaction.id) else null
        val values = transactionValues(transaction)
        return when {
            existingByUuid != null -> {
                db.update("ledger_transactions", values, "id = ?", arrayOf(existingByUuid.toString()))
                existingByUuid
            }
            existingById != null -> {
                db.update("ledger_transactions", values, "id = ?", arrayOf(existingById.toString()))
                existingById
            }
            else -> {
                if (transaction.id > 0) values.put("id", transaction.id)
                db.insertOrThrow("ledger_transactions", null, values)
            }
        }
    }

    @Synchronized
    override fun softDeleteTransaction(transactionId: Long, deletedAt: Long): Int {
        val values = ContentValues().apply {
            put("deleted_at", deletedAt)
            put("updated_at", deletedAt)
        }
        return helper.writableDatabase.update(
            "ledger_transactions", values, "id = ?", arrayOf(transactionId.toString()),
        )
    }

    @Synchronized
    override fun upsertSecurityHolding(asset: Asset, holding: Holding, quote: Quote?): Long {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val base = normalizeAsset(asset)
            val normalized = base.copy(
                strategyGroupId = base.strategyGroupId.takeIf {
                    it == StrategyGroup.DEFAULT_ID || strategyGroupExists(db, it)
                } ?: StrategyGroup.DEFAULT_ID,
            )
            val assetId = upsertAssetRow(db, normalized)
            upsertHoldingRow(db, holding.copy(assetKey = normalized.key))
            if (quote != null) upsertQuoteRow(db, quote)
            db.setTransactionSuccessful()
            return assetId
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    override fun deleteSecurityHolding(assetKey: String): Int {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            var count = 0
            count += db.delete("holdings", "asset_key = ?", arrayOf(assetKey))
            count += db.delete("quotes", "asset_key = ?", arrayOf(assetKey))
            count += db.delete("dividends", "asset_key = ?", arrayOf(assetKey))
            count += db.delete("dividend_fetch_meta", "asset_key = ?", arrayOf(assetKey))
            count += db.delete("prices", "asset_key = ?", arrayOf(assetKey))
            count += db.delete("assets", "key = ?", arrayOf(assetKey))
            db.setTransactionSuccessful()
            return count
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    override fun upsertQuote(quote: Quote): Long {
        val db = helper.writableDatabase
        val rowId = db.insertWithOnConflict("quotes", null, quoteValues(quote), SQLiteDatabase.CONFLICT_REPLACE)
        if (rowId == -1L) throw IllegalStateException("Unable to upsert quote for ${quote.symbol}")
        return rowId
    }

    @Synchronized
    override fun upsertFxRate(rate: FxRate): Long {
        val currency = rate.currency.trim().uppercase(Locale.ROOT)
        require(currency.isNotEmpty()) { "FX currency must not be blank" }
        val values = ContentValues().apply {
            put("currency", currency)
            put("rate_to_cny", rate.rateToCny)
            put("as_of_date", rate.asOfDate)
            if (rate.source == null) putNull("source") else put("source", rate.source)
        }
        val db = helper.writableDatabase
        val rowId = db.insertWithOnConflict("fx_rates", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        if (rowId == -1L) throw IllegalStateException("Unable to upsert FX rate for $currency")
        return rowId
    }

    @Synchronized
    override fun upsertPrices(points: List<PricePoint>) {
        if (points.isEmpty()) return
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            for (point in points) upsertPriceRow(db, point)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** 记录今日快照并反算补齐 2027-01-01 起的漏记自然日；today 早于首日时零写入。 */
    @Synchronized
    override fun recordAndBackfillDailyNav(today: String): List<DailyNavSnapshot> {
        val db = helper.writableDatabase
        val existing = readDailyNavSnapshots(db)
        if (today < FIRST_DAILY_NAV_SNAPSHOT_DATE) return existing
        val input = DailyNavSnapshotEngine.Input(
            accounts = readAccounts(db),
            transactions = readTransactions(db),
            assets = readAssets(db),
            holdings = readHoldings(db),
            fxRates = readFxRates(db),
            quotes = readQuotes(db),
            strategyGroups = readStrategyGroups(db),
            prices = readAllPrices(db).groupBy { it.assetKey },
            existingSnapshots = existing,
        )
        val outcome = DailyNavSnapshotEngine.recordAndBackfill(input, today)
        if (outcome.snapshotsToWrite.isNotEmpty()) {
            db.beginTransaction()
            try {
                for (snapshot in outcome.snapshotsToWrite) upsertDailyNavSnapshotRow(db, snapshot)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        return readDailyNavSnapshots(db)
    }

    @Synchronized
    override fun applyMarketSync(
        quotes: List<Quote>,
        fxRates: List<FxRate>,
        assetNames: Map<String, String>,
    ): Int = applyMarketSyncInternal(quotes, fxRates, assetNames, emptyList())

    @Synchronized
    override fun applyMarketSyncWithPrices(
        quotes: List<Quote>,
        fxRates: List<FxRate>,
        assetNames: Map<String, String>,
        prices: List<PricePoint>,
    ): Int = applyMarketSyncInternal(quotes, fxRates, assetNames, prices)

    private fun applyMarketSyncInternal(
        quotes: List<Quote>,
        fxRates: List<FxRate>,
        assetNames: Map<String, String>,
        prices: List<PricePoint>,
    ): Int {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            var applied = 0
            for (point in prices) upsertPriceRow(db, point)
            val providedPriceKeys = prices.mapTo(HashSet()) { it.assetKey to it.date }
            for (quote in quotes) {
                upsertQuoteRow(db, quote)
                if (quote.symbol.isNotBlank() && quote.date.isNotBlank() && quote.price.isFinite() &&
                    (quote.symbol to quote.date) !in providedPriceKeys
                ) {
                    val currency = quote.currency?.trim()?.uppercase(Locale.ROOT)
                        ?.takeIf { it.isNotEmpty() }
                        ?: readAssetCurrency(db, quote.symbol)
                        ?: "CNY"
                    upsertPriceRow(
                        db,
                        PricePoint(
                            assetKey = quote.symbol,
                            date = quote.date,
                            close = quote.price,
                            rawClose = quote.price,
                            currency = currency,
                        ),
                    )
                }
                applied++
            }
            for (rate in fxRates) {
                upsertFxRateRow(db, rate)
                applied++
            }
            for ((key, fetchedName) in assetNames) {
                if (fetchedName.isBlank()) continue
                val values = ContentValues().apply {
                    put("name", fetchedName)
                }
                applied += db.update(
                    "assets",
                    values,
                    "key = ? AND (name IS NULL OR TRIM(name) = '' OR name = key)",
                    arrayOf(key),
                )
            }
            db.setTransactionSuccessful()
            return applied
        } finally {
            db.endTransaction()
        }
    }

    // ---- 策略分组与手动排序 ----

    @Synchronized
    override fun saveStrategyGroup(group: StrategyGroup) {
        val id = group.id.trim()
        require(id.isNotEmpty()) { "策略分组 id 不能为空" }
        val name = group.name.trim()
        require(name.isNotEmpty()) { "策略分组名称不能为空" }
        val db = helper.writableDatabase
        val prepared = if (id == StrategyGroup.DEFAULT_ID) {
            StrategyGroup.defaultGroup()
        } else {
            val exists = strategyGroupExists(db, id)
            val sortOrder = if (!exists && group.sortOrder == 0.0) {
                nextCustomStrategyGroupSortOrder(db)
            } else {
                group.sortOrder
            }
            StrategyGroup(id, name, group.icon.ifBlank { StrategyGroup.DEFAULT_ICON }, sortOrder, false)
        }
        upsertStrategyGroupRow(db, prepared)
    }

    @Synchronized
    override fun deleteStrategyGroup(id: String) {
        val target = id.trim()
        require(target.isNotEmpty() && target != StrategyGroup.DEFAULT_ID) { "默认策略分组不可删除" }
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            db.update(
                "assets",
                ContentValues().apply { put("strategy_group_id", StrategyGroup.DEFAULT_ID) },
                "strategy_group_id = ?",
                arrayOf(target),
            )
            db.delete("strategy_groups", "id = ?", arrayOf(target))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    override fun reorderStrategyGroups(orderedIds: List<String>) {
        val ids = orderedIds.map { it.trim() }.filter { it.isNotEmpty() && it != StrategyGroup.DEFAULT_ID }.distinct()
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            ids.forEachIndexed { index, id ->
                db.update(
                    "strategy_groups",
                    ContentValues().apply { put("sort_order", index.toDouble()) },
                    "id = ?",
                    arrayOf(id),
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    override fun assignAssetsToStrategyGroup(assetKeys: List<String>, groupId: String) {
        val target = groupId.trim()
        require(target.isNotEmpty()) { "策略分组 id 不能为空" }
        val db = helper.writableDatabase
        require(target == StrategyGroup.DEFAULT_ID || strategyGroupExists(db, target)) { "未知策略分组: $target" }
        if (assetKeys.isEmpty()) return
        db.beginTransaction()
        try {
            for (key in assetKeys.distinct()) {
                db.update(
                    "assets",
                    ContentValues().apply { put("strategy_group_id", target) },
                    "key = ?",
                    arrayOf(key),
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    override fun reorderAccounts(orderedAccountIds: List<Long>) {
        val ids = orderedAccountIds.distinct()
        if (ids.isEmpty()) return
        val db = helper.writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            ids.forEachIndexed { index, id ->
                db.update(
                    "ledger_accounts",
                    ContentValues().apply {
                        put("sort_order", index)
                        put("updated_at", now)
                    },
                    "id = ?",
                    arrayOf(id.toString()),
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    override fun reorderAssets(orderedAssetKeys: List<String>) {
        val keys = orderedAssetKeys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (keys.isEmpty()) return
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            keys.forEachIndexed { index, key ->
                db.update(
                    "assets",
                    ContentValues().apply { put("sort_order", index.toDouble()) },
                    "key = ?",
                    arrayOf(key),
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** 仅导出双端共有的 7 张投资资产表（不含 Android 账本 / 快照 / 财务季报）。 */
    @Synchronized
    override fun exportAssetOnlyJson(): ByteArray {
        val db = helper.readableDatabase
        val bundle = PortfolioBackupBundle(
            schemaVersion = PortfolioBackupCodec.SCHEMA_VERSION,
            assets = readAssets(db),
            holdings = readHoldings(db),
            fxRates = readFxRates(db),
            quotes = readQuotes(db),
            dividends = readDividends(db),
            dividendFetchMeta = readDividendFetchMeta(db),
            strategyGroups = readStrategyGroups(db),
            dailyNavSnapshots = readDailyNavSnapshots(db),
        )
        val deviceName = android.os.Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android"
        return PortfolioBackupCodec.encodeAssetOnlyJson(bundle, deviceName).toByteArray(Charsets.UTF_8)
    }

    /** 覆盖 7 张投资资产表；Android 账本、快照与财务季报保持不动。 */
    @Synchronized
    override fun overwriteAssetsFromSyncJson(bytes: ByteArray, createAutoBackup: Boolean): AssetSyncPreview {
        require(bytes.isNotEmpty()) { "资产同步数据为空" }
        val preview = PortfolioBackupCodec.inspectAssetOnlyJson(bytes)
        val bundle = PortfolioBackupCodec.decodeAssetOnlyJson(bytes)
        val groups = bundle.strategyGroups.map(::canonicalStrategyGroup)
        val validGroupIds = groups.map { it.id }.toMutableSet().apply { add(StrategyGroup.DEFAULT_ID) }
        if (createAutoBackup) writeAutoBackupBeforeSync()
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            for (table in listOf(
                "holdings", "quotes", "dividends", "dividend_fetch_meta", "fx_rates", "assets", "strategy_groups",
            )) {
                db.delete(table, null, null)
            }
            for (group in groups) upsertStrategyGroupRow(db, group)
            ensureDefaultStrategyGroup(db)
            for (asset in bundle.assets) {
                val assigned = asset.strategyGroupId.trim().takeIf { it in validGroupIds } ?: StrategyGroup.DEFAULT_ID
                val normalized = normalizeAsset(asset).copy(strategyGroupId = assigned)
                db.insertWithOnConflict("assets", null, assetValues(normalized), SQLiteDatabase.CONFLICT_REPLACE)
            }
            for (holding in bundle.holdings) upsertHoldingRow(db, holding)
            for (quote in bundle.quotes) upsertQuoteRow(db, quote)
            for (rate in bundle.fxRates) upsertFxRateRow(db, rate)
            for (dividend in bundle.dividends) upsertDividendRow(db, dividend)
            for (meta in bundle.dividendFetchMeta) upsertDividendMetaRow(db, meta)
            val localSnapshotsByDate = readDailyNavSnapshots(db).associateBy { it.date }
            for (incoming in bundle.dailyNavSnapshots) {
                val merged = DailyNavSnapshotEngine.mergeSyncedSnapshot(
                    incoming = incoming,
                    local = localSnapshotsByDate[incoming.date],
                )
                upsertDailyNavSnapshotRow(db, merged)
            }
            normalizeStrategyGroupAssignments(db)
            db.setTransactionSuccessful()
            return preview
        } finally {
            db.endTransaction()
        }
    }

    private fun writeAutoBackupBeforeSync() {
        val dir = File(helper.appContext.filesDir, "auto_backups").apply { mkdirs() }
        val existing = dir.listFiles { file -> file.isFile && file.name.endsWith(".json") }?.map { it.name }?.toSet().orEmpty()
        val stamp = Instant.now().toEpochMilli().toString().padStart(13, '0')
        var suffix = 1
        var name = "auto-backup-$stamp-${suffix.toString().padStart(4, '0')}.json"
        while (name in existing) {
            suffix++
            name = "auto-backup-$stamp-${suffix.toString().padStart(4, '0')}.json"
        }
        val file = File(dir, name)
        try {
            file.writeBytes(exportBackupJson().toByteArray(Charsets.UTF_8))
        } catch (error: Exception) {
            file.delete()
            throw error
        }
        dir.listFiles { entry -> entry.isFile && entry.name.endsWith(".json") }
            ?.sortedByDescending { it.name }
            ?.drop(10)
            ?.forEach { it.delete() }
    }

    @Synchronized
    override fun exportBackupJson(): String {
        val db = helper.readableDatabase
        val bundle = PortfolioBackupBundle(
            schemaVersion = PortfolioBackupCodec.SCHEMA_VERSION,
            assets = readAssets(db),
            holdings = readHoldings(db),
            snapshots = readSnapshots(db),
            incomePeriods = readIncomePeriods(db),
            quarterlyReports = readQuarterlyReports(db),
            fxRates = readFxRates(db),
            quotes = readQuotes(db),
            dividends = readDividends(db),
            dividendFetchMeta = readDividendFetchMeta(db),
            strategyGroups = readStrategyGroups(db),
            dailyNavSnapshots = readDailyNavSnapshots(db),
            ledgerExtension = LedgerExtension(
                ledgerSchemaVersion = LEDGER_SCHEMA_VERSION,
                syncMeta = readSyncMeta(db),
                accounts = readAccounts(db),
                categories = readCategories(db),
                transactions = readTransactions(db),
            ),
        )
        return PortfolioBackupCodec.encode(bundle)
    }

    @Synchronized
    override fun importBackupJson(
        jsonText: String,
        clearPortfolio: Boolean,
        clearLedger: Boolean,
    ): JsonImportReport {
        // Parse and validate the complete document before opening the write transaction.
        val bundle = PortfolioBackupCodec.decode(jsonText)
        val assets = dedupeBy(bundle.assets) { it.key }
        val holdings = dedupeBy(bundle.holdings) { it.assetKey }
        val snapshots = dedupeBy(bundle.snapshots) { it.date }
        val incomePeriods = dedupeBy(bundle.incomePeriods) { it.period.wireValue to it.periodEnd }
        val quarterlyReports = dedupeBy(bundle.quarterlyReports) { it.periodEnd }
        val fxRates = dedupeBy(bundle.fxRates) { it.currency.uppercase(Locale.ROOT) }
        val quotes = dedupeBy(bundle.quotes) { it.symbol }
        val dividends = dedupeBy(bundle.dividends) { it.assetKey to it.exDate }
        val fetchMeta = dedupeBy(bundle.dividendFetchMeta) { it.assetKey }
        val strategyGroups = dedupeBy(bundle.strategyGroups) { it.id.trim() }.filter { it.id.isNotBlank() }
        val dailyNavSnapshots = dedupeBy(bundle.dailyNavSnapshots) { it.date }

        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            if (clearPortfolio) clearPortfolioTables(db)
            if (clearLedger) clearLedgerTables(db)
            ensureDefaultStrategyGroup(db)
            val validGroupIds = HashSet<String>().apply { add(StrategyGroup.DEFAULT_ID) }
            for (group in strategyGroups) {
                val normalized = canonicalStrategyGroup(group)
                upsertStrategyGroupRow(db, normalized)
                validGroupIds += normalized.id
            }

            for (asset in assets) {
                // 批量备份导入不消费资产 rowId，直接 upsert，省去逐条回查。
                val normalizedAsset = normalizeAsset(asset).copy(
                    strategyGroupId = asset.strategyGroupId.trim().takeIf { it in validGroupIds } ?: StrategyGroup.DEFAULT_ID,
                )
                db.insertWithOnConflict(
                    "assets", null, assetValues(normalizedAsset), SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            normalizeStrategyGroupAssignments(db)
            for (holding in holdings) upsertHoldingRow(db, holding)
            for (snapshot in snapshots) upsertSnapshotRow(db, snapshot)
            for (dailySnapshot in dailyNavSnapshots) upsertDailyNavSnapshotRow(db, dailySnapshot)
            for (period in incomePeriods) upsertIncomePeriodRow(db, period)
            for (report in quarterlyReports) upsertQuarterlyReportRow(db, report)
            for (rate in fxRates) upsertFxRateRow(db, rate)
            for (quote in quotes) upsertQuoteRow(db, quote)
            for (dividend in dividends) upsertDividendRow(db, dividend)
            for (meta in fetchMeta) upsertDividendMetaRow(db, meta)

            var accountsImported = 0
            var transactionsImported = 0
            val extension = bundle.ledgerExtension
            if (extension != null) {
                val merged = mergeLedger(db, extension)
                accountsImported = merged.first
                transactionsImported = merged.second
            }
            updateSyncMetaAfterImport(db, extension, clearLedger)
            db.setTransactionSuccessful()
            return JsonImportReport(
                assetsImported = assets.size,
                holdingsImported = holdings.size,
                quotesImported = quotes.size,
                fxRatesImported = fxRates.size,
                accountsImported = accountsImported,
                transactionsImported = transactionsImported,
            )
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    override fun exportTransactionsCsv(): String {
        val db = helper.readableDatabase
        val accounts = readAccounts(db).associateBy { it.id }
        val categories = readCategories(db).associateBy { it.id }
        val transactions = readTransactions(db).filter { it.deletedAt == null }
        return exportTransactionsCsv(transactions, accounts, categories)
    }

    @Synchronized
    override fun exportHoldingsCsv(): String {
        val db = helper.readableDatabase
        val assets = readAssets(db)
        val assetsByKey = assets.associateBy { it.key }
        val holdings = readHoldings(db)
        val holdingsByKey = holdings.associateBy { it.assetKey }
        val quotes = readQuotes(db).associateBy { it.symbol }
        val fxRates = ValuationEngine.fxRateMap(readFxRates(db))
        val valuation = ValuationEngine.valueSecurities(holdings, assets, quotes, fxRates)
        val rows = valuation.positions.map { position ->
            HoldingValuation(
                assetKey = position.assetKey,
                quantity = position.quantity,
                costBasis = position.costBasis,
                currency = position.currency,
                latestPrice = position.quotePrice,
                latestPriceDate = position.quoteDate,
                marketValueLocal = position.marketValueLocal,
                marketValueCny = position.marketValueCny,
                unrealizedPnlCny = position.unrealizedPnlCny,
                quotePrice = position.quotePrice,
                quoteDate = position.quoteDate,
                asOfDate = holdingsByKey[position.assetKey]?.asOfDate ?: "",
                costCny = position.costCny,
                name = position.name,
                market = position.market,
                pool = position.pool,
            )
        }
        return exportHoldingsCsv(rows, assetsByKey)
    }

    @Synchronized
    override fun importCsvBytes(bytes: ByteArray, defaultAccountId: Long): CsvImportReport {
        val text = decodeCsvBytes(bytes)
        val preview = parseTransactionsCsv(text)
        val warnings = preview.warnings.toMutableList()
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            val allAccounts = readAccounts(db)
            val activeAccounts = allAccounts.filter { it.deletedAt == null }
            val accountsByName = LinkedHashMap<String, Account>()
            for (account in activeAccounts) {
                val key = account.name.trim().lowercase(Locale.ROOT)
                if (key.isNotEmpty() && !accountsByName.containsKey(key)) accountsByName[key] = account
            }
            val defaultAccount = activeAccounts.firstOrNull { it.id == defaultAccountId }
            val activeCategories = readCategories(db).filter { it.deletedAt == null }
            val categoryIdsByKey = HashMap<Pair<TxType, String>, Long>()
            val nextCategorySortOrder = HashMap<TxType, Int>()
            for (category in activeCategories) {
                categoryIdsByKey.putIfAbsent(
                    category.txType to category.name.trim().lowercase(Locale.ROOT),
                    category.id,
                )
                val candidateSortOrder = category.sortOrder + 1
                val currentSortOrder = nextCategorySortOrder[category.txType]
                nextCategorySortOrder[category.txType] = if (currentSortOrder == null) {
                    candidateSortOrder
                } else {
                    maxOf(currentSortOrder, candidateSortOrder)
                }
            }
            // 一次预载 UUID 与等价匹配集合，替代逐行 SQL 查询。
            val existingTransactions = readTransactions(db)
            val existingUuids = HashSet<String>(existingTransactions.size)
            val activeMatchKeys = HashSet<CsvTransactionMatchKey>(existingTransactions.size)
            for (tx in existingTransactions) {
                existingUuids += tx.uuid
                if (tx.deletedAt == null) activeMatchKeys += tx.csvMatchKey()
            }
            var importedCount = 0
            var duplicateSkipped = 0
            var invalidSkipped = preview.skippedCount

            fun categoryIdFor(parsed: ParsedCsvTransaction): Long? {
                val name = parsed.categoryName.trim()
                if (name.isEmpty() || parsed.txType == TxType.TRANSFER) return null
                val lookupKey = parsed.txType to name.lowercase(Locale.ROOT)
                categoryIdsByKey[lookupKey]?.let { return it }
                val sortOrder = nextCategorySortOrder[parsed.txType] ?: 0
                val fresh = Category(
                    id = 0,
                    uuid = UUID.randomUUID().toString(),
                    name = name,
                    txType = parsed.txType,
                    iconKey = "label",
                    colorHex = "#90A4AE",
                    sortOrder = sortOrder,
                    isPreset = false,
                    updatedAt = now,
                    deletedAt = null,
                )
                val id = db.insertOrThrow("ledger_categories", null, categoryValues(fresh))
                categoryIdsByKey[lookupKey] = id
                nextCategorySortOrder[parsed.txType] = sortOrder + 1
                return id
            }

            for (parsed in preview.rows) {
                val accountNameKey = parsed.accountName.trim().lowercase(Locale.ROOT)
                val matchedAccount = if (accountNameKey.isNotEmpty()) accountsByName[accountNameKey] else null
                val account = matchedAccount ?: defaultAccount
                if (account == null) {
                    invalidSkipped++
                    warnings += "无法匹配账户「${parsed.accountName}」且默认账户不存在，已跳过"
                    continue
                }
                if (accountNameKey.isNotEmpty() && matchedAccount == null) {
                    warnings += "未找到账户「${parsed.accountName}」，已使用默认账户"
                }
                if (!parsed.amount.isFinite()) {
                    invalidSkipped++
                    warnings += "金额非法，已跳过"
                    continue
                }
                var toAccountId: Long? = null
                val toName = parsed.toAccountName?.trim().orEmpty()
                if (toName.isNotEmpty()) {
                    toAccountId = accountsByName[toName.lowercase(Locale.ROOT)]?.id
                    if (toAccountId == null) {
                        warnings += "未找到转入账户「$toName」，已留空"
                    }
                }
                val categoryId = categoryIdFor(parsed)
                val incomingUuid = parsed.uuid?.trim()?.takeIf { it.isNotEmpty() }
                val currency = parsed.currency.trim().ifEmpty { "CNY" }
                val matchKey = CsvTransactionMatchKey(
                    txType = parsed.txType,
                    accountId = account.id,
                    date = parsed.date,
                    timestampMillis = parsed.timestampMillis,
                    amount = parsed.amount,
                    currency = currency,
                    toAccountId = toAccountId ?: -1L,
                    categoryId = categoryId ?: -1L,
                    note = parsed.note,
                    linkedAssetKey = parsed.linkedAssetKey ?: "",
                    subcategory = parsed.subcategory ?: "",
                )
                if (incomingUuid != null) {
                    if (!existingUuids.add(incomingUuid)) {
                        duplicateSkipped++
                        continue
                    }
                } else if (matchKey in activeMatchKeys) {
                    duplicateSkipped++
                    continue
                }

                val uuid = incomingUuid ?: UUID.randomUUID().toString()
                val tx = LedgerTransaction(
                    id = 0,
                    uuid = uuid,
                    txType = parsed.txType,
                    accountId = account.id,
                    toAccountId = toAccountId,
                    categoryId = categoryId,
                    amount = parsed.amount,
                    currency = currency,
                    toAmount = parsed.toAmount,
                    toCurrency = parsed.toCurrency,
                    date = parsed.date,
                    timestampMillis = parsed.timestampMillis,
                    note = parsed.note,
                    tags = parsed.tags,
                    linkedAssetKey = parsed.linkedAssetKey,
                    updatedAt = now,
                    deletedAt = null,
                    subcategory = parsed.subcategory,
                )
                db.insertOrThrow("ledger_transactions", null, transactionValues(tx))
                existingUuids += uuid
                activeMatchKeys += matchKey
                importedCount++
            }
            db.setTransactionSuccessful()
            return CsvImportReport(
                format = preview.format,
                importedCount = importedCount,
                duplicateSkipped = duplicateSkipped,
                invalidSkipped = invalidSkipped,
                warnings = warnings,
            )
        } finally {
            db.endTransaction()
        }
    }
    private fun clearPortfolioTables(db: SQLiteDatabase) {
        for (table in listOf(
            "holdings", "quotes", "dividends", "dividend_fetch_meta", "snapshots",
            "income_periods", "quarterly_reports", "fx_rates", "assets", "daily_nav_snapshots",
        )) {
            db.delete(table, null, null)
        }
        db.delete("strategy_groups", "id != ?", arrayOf(StrategyGroup.DEFAULT_ID))
        ensureDefaultStrategyGroup(db)
    }

    private fun clearLedgerTables(db: SQLiteDatabase) {
        db.delete("ledger_transactions", null, null)
        db.delete("ledger_categories", null, null)
        db.delete("ledger_accounts", null, null)
    }

    @Synchronized
    override fun importBudgetXlsxBytes(bytes: ByteArray, clearLedger: Boolean): XlsxImportReport {
        // Parse and validate the complete workbook before opening the write transaction.
        val parsed = BudgetXlsxCodec.parse(bytes)
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            if (clearLedger) clearLedgerTables(db)
            val now = System.currentTimeMillis()
            // 事务内一次预载 UUID -> 行，替代逐账户/逐分类/逐流水查询。
            val localAccountsByUuid = readAccounts(db).associateBy { it.uuid }.toMutableMap()
            val accountIdByUuid = HashMap<String, Long>()
            for (account in parsed.accounts) {
                val existing = localAccountsByUuid[account.uuid]
                val id = if (existing == null) {
                    db.insertOrThrow("ledger_accounts", null, accountValues(account))
                } else {
                    db.update("ledger_accounts", accountValues(account), "id = ?", arrayOf(existing.id.toString()))
                    existing.id
                }
                accountIdByUuid[account.uuid] = id
                localAccountsByUuid[account.uuid] = account.copy(id = id)
            }
            val localCategoriesByUuid = readCategories(db).associateBy { it.uuid }.toMutableMap()
            val categoryIdByUuid = HashMap<String, Long>()
            for (category in parsed.categories) {
                val existing = localCategoriesByUuid[category.uuid]
                val id = if (existing == null) {
                    db.insertOrThrow("ledger_categories", null, categoryValues(category))
                } else {
                    db.update("ledger_categories", categoryValues(category), "id = ?", arrayOf(existing.id.toString()))
                    existing.id
                }
                categoryIdByUuid[category.uuid] = id
                localCategoriesByUuid[category.uuid] = category.copy(id = id)
            }
            val activeLocalAccounts = readAccounts(db).filter { it.deletedAt == null }
            val importedDefault = parsed.accounts
                .filter { it.deletedAt == null }
                .sortedWith(compareBy<Account> { it.sortOrder }.thenBy { it.uuid })
                .firstNotNullOfOrNull { accountIdByUuid[it.uuid] }
            val localDefault = activeLocalAccounts
                .sortedWith(compareBy<Account> { it.sortOrder }.thenBy { it.id })
                .firstOrNull()?.id
            val fallbackAccountId: Long = importedDefault ?: localDefault ?: run {
                val fallbackUuid = "budget-acc:fallback"
                val existing = findIdBy(db, "ledger_accounts", "uuid", fallbackUuid)
                if (existing != null) {
                    existing
                } else {
                    val fallback = Account(
                        id = 0L,
                        uuid = fallbackUuid,
                        name = "导入默认账户",
                        type = AccountType.DEBIT,
                        currency = "CNY",
                        updatedAt = now,
                        includeInAssets = true,
                    )
                    db.insertOrThrow("ledger_accounts", null, accountValues(fallback))
                }
            }
            val accountsByName = HashMap<String, Long>()
            for (account in activeLocalAccounts) {
                accountsByName.putIfAbsent(account.name.trim().lowercase(Locale.ROOT), account.id)
            }
            var recordsImported = 0
            var transfersImported = 0
            var adjustmentsImported = 0
            var feesImported = 0
            var duplicateSkipped = 0
            val existingTransactionUuids = readTransactions(db).mapTo(HashSet()) { it.uuid }
            for (tx in parsed.transactions) {
                if (!existingTransactionUuids.add(tx.uuid)) {
                    duplicateSkipped++
                    continue
                }
                val accountId = tx.accountUuid?.let { accountIdByUuid[it] }
                    ?: tx.accountNameHint?.trim()?.lowercase(Locale.ROOT)?.let { accountsByName[it] }
                    ?: fallbackAccountId
                val toAccountId = tx.toAccountUuid?.let { accountIdByUuid[it] }
                val categoryId = tx.categoryUuid?.let { categoryIdByUuid[it] }
                val ledgerTx = LedgerTransaction(
                    id = 0L,
                    uuid = tx.uuid,
                    txType = tx.txType,
                    accountId = accountId,
                    toAccountId = toAccountId,
                    categoryId = categoryId,
                    amount = tx.amount,
                    currency = tx.currency,
                    toAmount = tx.toAmount,
                    toCurrency = tx.toCurrency,
                    date = tx.date,
                    timestampMillis = tx.timestampMillis,
                    note = tx.note,
                    tags = tx.tags,
                    linkedAssetKey = null,
                    updatedAt = tx.updatedAt,
                    deletedAt = null,
                    subcategory = tx.subcategory,
                )
                db.insertOrThrow("ledger_transactions", null, transactionValues(ledgerTx))
                when (tx.kind) {
                    BudgetXlsxTxKind.RECORD -> recordsImported++
                    BudgetXlsxTxKind.TRANSFER -> transfersImported++
                    BudgetXlsxTxKind.ADJUSTMENT -> adjustmentsImported++
                    BudgetXlsxTxKind.FEE -> feesImported++
                }
            }
            db.setTransactionSuccessful()
            return XlsxImportReport(
                accountsImported = parsed.accounts.size,
                categoriesImported = parsed.categories.size,
                recordsImported = recordsImported,
                transfersImported = transfersImported,
                adjustmentsImported = adjustmentsImported,
                feesImported = feesImported,
                duplicateSkipped = duplicateSkipped,
                invalidSkipped = parsed.invalidSkipped,
                warnings = parsed.warnings,
            )
        } finally {
            db.endTransaction()
        }
    }

    private fun mergeLedger(db: SQLiteDatabase, extension: LedgerExtension): Pair<Int, Int> {
        val accountIdMap = HashMap<Long, Long>()
        val categoryIdMap = HashMap<Long, Long>()
        var accountsImported = 0
        var transactionsImported = 0
        // 单次预载 UUID 索引；事务内每次写入同步更新索引，保持逐行 findLocalByUuid 的可见性。
        val localAccountsByUuid = readAccounts(db).associateBy { it.uuid }.toMutableMap()
        val localCategoriesByUuid = readCategories(db).associateBy { it.uuid }.toMutableMap()
        val localTransactionsByUuid = readTransactions(db).associateBy { it.uuid }.toMutableMap()

        for (account in extension.accounts) {
            val existing = localAccountsByUuid[account.uuid]
            if (existing == null) {
                val newId = db.insertOrThrow("ledger_accounts", null, accountValues(account))
                accountIdMap[account.id] = newId
                localAccountsByUuid[account.uuid] = account.copy(id = newId)
                accountsImported++
            } else {
                accountIdMap[account.id] = existing.id
                if (account.updatedAt >= existing.updatedAt) {
                    db.update(
                        "ledger_accounts", accountValues(account), "id = ?",
                        arrayOf(existing.id.toString()),
                    )
                    localAccountsByUuid[account.uuid] = account.copy(id = existing.id)
                    accountsImported++
                }
            }
        }

        for (category in extension.categories) {
            val existing = localCategoriesByUuid[category.uuid]
            if (existing == null) {
                val newId = db.insertOrThrow("ledger_categories", null, categoryValues(category))
                categoryIdMap[category.id] = newId
                localCategoriesByUuid[category.uuid] = category.copy(id = newId)
            } else {
                categoryIdMap[category.id] = existing.id
                if (category.updatedAt >= existing.updatedAt) {
                    db.update(
                        "ledger_categories", categoryValues(category), "id = ?",
                        arrayOf(existing.id.toString()),
                    )
                    localCategoriesByUuid[category.uuid] = category.copy(id = existing.id)
                }
            }
        }

        for (transaction in extension.transactions) {
            val existing = localTransactionsByUuid[transaction.uuid]
            if (existing != null && transaction.updatedAt < existing.updatedAt) continue
            val mapped = transaction.copy(
                accountId = accountIdMap[transaction.accountId] ?: transaction.accountId,
                toAccountId = transaction.toAccountId?.let { accountIdMap[it] ?: it },
                categoryId = transaction.categoryId?.let { categoryIdMap[it] ?: it },
            )
            val id = if (existing == null) {
                db.insertOrThrow("ledger_transactions", null, transactionValues(mapped))
            } else {
                db.update(
                    "ledger_transactions", transactionValues(mapped), "id = ?",
                    arrayOf(existing.id.toString()),
                )
                existing.id
            }
            localTransactionsByUuid[transaction.uuid] = mapped.copy(id = id)
            transactionsImported++
        }
        return accountsImported to transactionsImported
    }

    private fun updateSyncMetaAfterImport(db: SQLiteDatabase, extension: LedgerExtension?, clearLedger: Boolean) {
        val local = readSyncMeta(db)
        var deviceId = local.deviceId
        var lastSyncAt = local.lastSyncAt
        var schemaVersion = local.schemaVersion
        if (clearLedger) {
            lastSyncAt = extension?.syncMeta?.lastSyncAt
            if (extension != null && extension.syncMeta.deviceId.isNotBlank()) {
                deviceId = extension.syncMeta.deviceId
            }
        } else if (extension != null) {
            val incoming = extension.syncMeta.lastSyncAt
            if (incoming != null && (lastSyncAt == null || incoming > lastSyncAt)) lastSyncAt = incoming
        }
        if (clearLedger && extension != null && extension.syncMeta.schemaVersion > 0) {
            schemaVersion = extension.syncMeta.schemaVersion
        }
        if (deviceId.isBlank()) deviceId = UUID.randomUUID().toString()
        if (schemaVersion <= 0) schemaVersion = LEDGER_SCHEMA_VERSION
        writeSyncMeta(db, deviceId, lastSyncAt, schemaVersion, local.themeId, local.uiDensity)
    }

}

// ---- 策略分组 SQLite helpers ----

private fun ensureDefaultStrategyGroup(db: SQLiteDatabase) {
    db.execSQL(
        "INSERT OR IGNORE INTO strategy_groups(id, name, icon, sort_order, is_default) " +
            "VALUES ('default', '默认分组', 'folder', 999999, 1)",
    )
}

private fun strategyGroupExists(db: SQLiteDatabase, id: String): Boolean =
    db.query("strategy_groups", arrayOf("id"), "id = ?", arrayOf(id), null, null, null, "1")
        .use { cursor -> cursor.moveToFirst() }

private fun nextCustomStrategyGroupSortOrder(db: SQLiteDatabase): Double {
    db.rawQuery("SELECT MAX(sort_order) FROM strategy_groups WHERE id != ?", arrayOf(StrategyGroup.DEFAULT_ID))
        .use { cursor ->
            if (!cursor.moveToFirst() || cursor.isNull(0)) return 0.0
            return cursor.getDouble(0) + 1.0
        }
}

private fun canonicalStrategyGroup(group: StrategyGroup): StrategyGroup {
    val id = group.id.trim()
    if (id == StrategyGroup.DEFAULT_ID) return StrategyGroup.defaultGroup()
    return group.copy(
        id = id,
        name = group.name.trim().ifEmpty { id },
        icon = group.icon.ifBlank { StrategyGroup.DEFAULT_ICON },
        isDefault = false,
    )
}

private fun strategyGroupValues(group: StrategyGroup): ContentValues = ContentValues().apply {
    put("id", group.id)
    put("name", group.name)
    put("icon", group.icon)
    put("sort_order", group.sortOrder)
    put("is_default", if (group.isDefault || group.id == StrategyGroup.DEFAULT_ID) 1 else 0)
}

private fun upsertStrategyGroupRow(db: SQLiteDatabase, group: StrategyGroup) {
    db.insertWithOnConflict("strategy_groups", null, strategyGroupValues(group), SQLiteDatabase.CONFLICT_REPLACE)
}

private fun normalizeStrategyGroupAssignments(db: SQLiteDatabase) {
    ensureDefaultStrategyGroup(db)
    db.execSQL(
        "UPDATE assets SET strategy_group_id = 'default' " +
            "WHERE strategy_group_id IS NULL OR TRIM(strategy_group_id) = '' " +
            "OR strategy_group_id NOT IN (SELECT id FROM strategy_groups)",
    )
}

private fun readStrategyGroups(db: SQLiteDatabase): List<StrategyGroup> {
    val result = ArrayList<StrategyGroup>()
    db.query(
        "strategy_groups", null, null, null, null, null,
        "is_default ASC, sort_order ASC, name ASC",
    ).use { cursor ->
        while (cursor.moveToNext()) {
            val id = cursor.getString(cursor.getColumnIndexOrThrow("id"))
            result += StrategyGroup(
                id = id,
                name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                icon = cursor.getStringOrNull("icon")?.takeIf { it.isNotBlank() } ?: StrategyGroup.DEFAULT_ICON,
                sortOrder = cursor.getDouble(cursor.getColumnIndexOrThrow("sort_order")),
                isDefault = cursor.getInt(cursor.getColumnIndexOrThrow("is_default")) != 0 ||
                    id == StrategyGroup.DEFAULT_ID,
            )
        }
    }
    return result
}

// ---- SQLite read helpers ----

private fun readSyncMeta(db: SQLiteDatabase): SyncMeta {
    val values = HashMap<String, String>()
    db.query("sync_meta", arrayOf("key", "value"), null, null, null, null, null).use { cursor ->
        while (cursor.moveToNext()) values[cursor.getString(0)] = cursor.getString(1)
    }
    return SyncMeta(
        deviceId = values["device_id"] ?: "",
        lastSyncAt = values["last_sync_at"]?.toLongOrNull(),
        schemaVersion = values["schema_version"]?.toIntOrNull() ?: LEDGER_SCHEMA_VERSION,
        themeId = values["theme_id"]?.takeIf { it.isNotBlank() } ?: "classic_yellow",
        uiDensity = values["ui_density"]?.takeIf { it.isNotBlank() } ?: UiDensity.COMPACT.id,
    )
}

private fun writeSyncMeta(
    db: SQLiteDatabase,
    deviceId: String,
    lastSyncAt: Long?,
    schemaVersion: Int,
    themeId: String,
    uiDensity: String,
) {
    fun writeEntry(key: String, value: String) {
        val values = ContentValues().apply {
            this.put("key", key)
            this.put("value", value)
        }
        db.insertWithOnConflict("sync_meta", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }
    writeEntry("device_id", deviceId)
    writeEntry("schema_version", schemaVersion.toString())
    writeEntry("theme_id", themeId)
    writeEntry("ui_density", uiDensity)
    if (lastSyncAt == null) {
        db.delete("sync_meta", "key = ?", arrayOf("last_sync_at"))
    } else {
        writeEntry("last_sync_at", lastSyncAt.toString())
    }
}

private fun readAccounts(db: SQLiteDatabase): List<Account> {
    val result = ArrayList<Account>()
    db.query("ledger_accounts", null, null, null, null, null, "sort_order ASC, id ASC").use { cursor ->
        while (cursor.moveToNext()) {
            val rawType = cursor.getString(cursor.getColumnIndexOrThrow("type"))
            val type = AccountType.entries.firstOrNull { it.name.equals(rawType, ignoreCase = true) } ?: AccountType.CASH
            val includeIndex = cursor.getColumnIndex("include_in_assets")
            val includeInAssets = if (includeIndex >= 0 && !cursor.isNull(includeIndex)) {
                cursor.getInt(includeIndex) != 0
            } else {
                true
            }
            result += Account(
                id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                uuid = cursor.getString(cursor.getColumnIndexOrThrow("uuid")),
                name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                type = type,
                currency = cursor.getString(cursor.getColumnIndexOrThrow("currency")),
                initialBalance = cursor.getDouble(cursor.getColumnIndexOrThrow("initial_balance")),
                creditLimit = cursor.getDoubleOrNull("credit_limit"),
                colorHex = cursor.getString(cursor.getColumnIndexOrThrow("color_hex")),
                sortOrder = cursor.getInt(cursor.getColumnIndexOrThrow("sort_order")),
                archived = cursor.getInt(cursor.getColumnIndexOrThrow("archived")) != 0,
                updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow("updated_at")),
                deletedAt = cursor.getLongOrNull("deleted_at"),
                cardTail = cursor.getStringOrNull("card_tail") ?: "",
                includeInAssets = includeInAssets,
                note = cursor.getStringOrNull("note") ?: "",
                dueDate = cursor.getStringOrNull("due_date") ?: "",
            )
        }
    }
    return result
}

private fun readCategories(db: SQLiteDatabase): List<Category> {
    val result = ArrayList<Category>()
    db.query("ledger_categories", null, null, null, null, null, "sort_order ASC, id ASC").use { cursor ->
        while (cursor.moveToNext()) {
            val rawType = cursor.getString(cursor.getColumnIndexOrThrow("tx_type"))
            val txType = TxType.entries.firstOrNull { it.name.equals(rawType, ignoreCase = true) } ?: TxType.EXPENSE
            result += Category(
                id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                uuid = cursor.getString(cursor.getColumnIndexOrThrow("uuid")),
                name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                txType = txType,
                iconKey = cursor.getString(cursor.getColumnIndexOrThrow("icon_key")),
                colorHex = cursor.getString(cursor.getColumnIndexOrThrow("color_hex")),
                sortOrder = cursor.getInt(cursor.getColumnIndexOrThrow("sort_order")),
                isPreset = cursor.getInt(cursor.getColumnIndexOrThrow("is_preset")) != 0,
                updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow("updated_at")),
                deletedAt = cursor.getLongOrNull("deleted_at"),
                cardBgHex = cursor.getStringOrNull("card_bg_hex")
                    ?.takeIf { it.isNotBlank() } ?: "#FFF9EB",
            )
        }
    }
    return result
}

private fun readTransactions(db: SQLiteDatabase): List<LedgerTransaction> {
    val result = ArrayList<LedgerTransaction>()
    db.query(
        "ledger_transactions", null, null, null, null, null,
        "timestamp_millis ASC, id ASC",
    ).use { cursor ->
        while (cursor.moveToNext()) {
            val rawType = cursor.getString(cursor.getColumnIndexOrThrow("tx_type"))
            val txType = TxType.entries.firstOrNull { it.name.equals(rawType, ignoreCase = true) } ?: TxType.EXPENSE
            result += LedgerTransaction(
                id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                uuid = cursor.getString(cursor.getColumnIndexOrThrow("uuid")),
                txType = txType,
                accountId = cursor.getLong(cursor.getColumnIndexOrThrow("account_id")),
                toAccountId = cursor.getLongOrNull("to_account_id"),
                categoryId = cursor.getLongOrNull("category_id"),
                amount = cursor.getDouble(cursor.getColumnIndexOrThrow("amount")),
                currency = cursor.getString(cursor.getColumnIndexOrThrow("currency")),
                toAmount = cursor.getDoubleOrNull("to_amount"),
                toCurrency = cursor.getStringOrNull("to_currency"),
                date = cursor.getString(cursor.getColumnIndexOrThrow("date")),
                timestampMillis = cursor.getLong(cursor.getColumnIndexOrThrow("timestamp_millis")),
                note = cursor.getString(cursor.getColumnIndexOrThrow("note")),
                tags = decodeTags(cursor.getStringOrNull("tags")),
                linkedAssetKey = cursor.getStringOrNull("linked_asset_key"),
                updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow("updated_at")),
                deletedAt = cursor.getLongOrNull("deleted_at"),
                subcategory = cursor.getStringOrNull("subcategory")
                    ?.takeIf { it.isNotBlank() },
            )
        }
    }
    return result
}

private fun readAssets(db: SQLiteDatabase): List<Asset> {
    val result = ArrayList<Asset>()
    db.query(
        "assets", null, null, null, null, null,
        "CASE WHEN sort_order IS NULL THEN 1 ELSE 0 END, sort_order ASC, key ASC",
    ).use { cursor ->
        while (cursor.moveToNext()) {
            val rawMarket = cursor.getStringOrNull("market")
            val market = rawMarket?.let { raw ->
                AssetMarket.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
                    ?: AssetMarket.canonical(raw)
            }
            val pool = parsePool(cursor.getStringOrNull("pool"))
            result += Asset(
                id = cursor.getLongOrNull("id"),
                key = cursor.getString(cursor.getColumnIndexOrThrow("key")),
                name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                ticker = cursor.getStringOrNull("ticker"),
                market = market,
                assetClass = cursor.getStringOrNull("asset_class"),
                pool = pool,
                currency = cursor.getString(cursor.getColumnIndexOrThrow("currency")),
                source = cursor.getStringOrNull("source"),
                feeRate = cursor.getDoubleOrNull("fee_rate"),
                sortOrder = cursor.getDoubleOrNull("sort_order"),
                strategyGroupId = cursor.getStringOrNull("strategy_group_id")
                    ?.takeIf { it.isNotBlank() } ?: StrategyGroup.DEFAULT_ID,
            )
        }
    }
    return result
}

private fun readHoldings(db: SQLiteDatabase): List<Holding> {
    val result = ArrayList<Holding>()
    db.query("holdings", null, null, null, null, null, "asset_key ASC").use { cursor ->
        while (cursor.moveToNext()) {
            result += Holding(
                id = cursor.getLongOrNull("id"),
                assetKey = cursor.getString(cursor.getColumnIndexOrThrow("asset_key")),
                quantity = cursor.getDouble(cursor.getColumnIndexOrThrow("quantity")),
                costBasis = cursor.getDouble(cursor.getColumnIndexOrThrow("cost_basis")),
                currency = cursor.getString(cursor.getColumnIndexOrThrow("currency")),
                asOfDate = cursor.getString(cursor.getColumnIndexOrThrow("as_of_date")),
            )
        }
    }
    return result
}

private fun readSnapshots(db: SQLiteDatabase): List<Snapshot> {
    val result = ArrayList<Snapshot>()
    db.query("snapshots", null, null, null, null, null, "date ASC").use { cursor ->
        while (cursor.moveToNext()) {
            result += Snapshot(
                id = cursor.getLongOrNull("id"),
                date = cursor.getString(cursor.getColumnIndexOrThrow("date")),
                totalValue = cursor.getDouble(cursor.getColumnIndexOrThrow("total_value")),
                domesticValue = cursor.getDouble(cursor.getColumnIndexOrThrow("domestic_value")),
                overseasValue = cursor.getDouble(cursor.getColumnIndexOrThrow("overseas_value")),
            )
        }
    }
    return result
}

private fun readIncomePeriods(db: SQLiteDatabase): List<IncomePeriod> {
    val result = ArrayList<IncomePeriod>()
    db.query("income_periods", null, null, null, null, null, "period_end ASC, id ASC").use { cursor ->
        while (cursor.moveToNext()) {
            val rawPeriod = cursor.getString(cursor.getColumnIndexOrThrow("period"))
            val period = FinancialPeriod.entries.firstOrNull { it.wireValue == rawPeriod } ?: continue
            result += IncomePeriod(
                id = cursor.getLongOrNull("id"),
                period = period,
                periodEnd = cursor.getString(cursor.getColumnIndexOrThrow("period_end")),
                dividends = cursor.getDouble(cursor.getColumnIndexOrThrow("dividends")),
                realizedPnl = cursor.getDouble(cursor.getColumnIndexOrThrow("realized_pnl")),
                source = cursor.getStringOrNull("source"),
            )
        }
    }
    return result
}

private fun readQuarterlyReports(db: SQLiteDatabase): List<QuarterlyReport> {
    val result = ArrayList<QuarterlyReport>()
    db.query("quarterly_reports", null, null, null, null, null, "period_end ASC").use { cursor ->
        while (cursor.moveToNext()) {
            result += QuarterlyReport(
                id = cursor.getLongOrNull("id"),
                periodEnd = cursor.getString(cursor.getColumnIndexOrThrow("period_end")),
                marketValue = cursor.getDoubleOrNull("market_value"),
                totalCost = cursor.getDoubleOrNull("total_cost"),
                interestDomestic = cursor.getDoubleOrNull("interest_domestic"),
                interestOverseas = cursor.getDoubleOrNull("interest_overseas"),
                dividendDomestic = cursor.getDoubleOrNull("dividend_domestic"),
                dividendOverseas = cursor.getDoubleOrNull("dividend_overseas"),
                capitalGainDomestic = cursor.getDoubleOrNull("capital_gain_domestic"),
                capitalGainOverseas = cursor.getDoubleOrNull("capital_gain_overseas"),
                taxes = cursor.getDoubleOrNull("taxes"),
                source = cursor.getStringOrNull("source"),
            )
        }
    }
    return result
}

private fun readFxRates(db: SQLiteDatabase): List<FxRate> {
    val result = ArrayList<FxRate>()
    db.query("fx_rates", null, null, null, null, null, "currency ASC").use { cursor ->
        while (cursor.moveToNext()) {
            result += FxRate(
                currency = cursor.getString(cursor.getColumnIndexOrThrow("currency")),
                rateToCny = cursor.getDouble(cursor.getColumnIndexOrThrow("rate_to_cny")),
                asOfDate = cursor.getString(cursor.getColumnIndexOrThrow("as_of_date")),
                source = cursor.getStringOrNull("source"),
            )
        }
    }
    return result
}

private fun readQuotes(db: SQLiteDatabase): List<Quote> {
    val result = ArrayList<Quote>()
    db.query("quotes", null, null, null, null, null, "asset_key ASC").use { cursor ->
        while (cursor.moveToNext()) {
            result += Quote(
                symbol = cursor.getString(cursor.getColumnIndexOrThrow("asset_key")),
                price = cursor.getDouble(cursor.getColumnIndexOrThrow("price")),
                currency = cursor.getStringOrNull("currency"),
                date = cursor.getString(cursor.getColumnIndexOrThrow("date")),
                source = cursor.getStringOrNull("source") ?: "",
            )
        }
    }
    return result
}

private fun readAllPrices(db: SQLiteDatabase): List<PricePoint> {
    val result = ArrayList<PricePoint>()
    db.query(
        "prices", arrayOf("asset_key", "date", "close", "raw_close", "currency"),
        null, null, null, null, "asset_key ASC, date ASC",
    ).use { cursor ->
        while (cursor.moveToNext()) {
            result += PricePoint(
                assetKey = cursor.getString(cursor.getColumnIndexOrThrow("asset_key")),
                date = cursor.getString(cursor.getColumnIndexOrThrow("date")),
                close = cursor.getDouble(cursor.getColumnIndexOrThrow("close")),
                rawClose = cursor.getDoubleOrNull("raw_close"),
                currency = cursor.getString(cursor.getColumnIndexOrThrow("currency")),
            )
        }
    }
    return result
}

private fun readAssetCurrency(db: SQLiteDatabase, assetKey: String): String? =
    db.query("assets", arrayOf("currency"), "key = ?", arrayOf(assetKey), null, null, null, "1")
        .use { cursor ->
            if (!cursor.moveToFirst() || cursor.isNull(0)) return@use null
            cursor.getString(0)?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        }

private fun readDailyNavSnapshots(db: SQLiteDatabase): List<DailyNavSnapshot> {
    val result = ArrayList<DailyNavSnapshot>()
    db.query("daily_nav_snapshots", null, null, null, null, null, "date ASC").use { cursor ->
        while (cursor.moveToNext()) {
            result += DailyNavSnapshot(
                date = cursor.getString(cursor.getColumnIndexOrThrow("date")),
                investMarketValue = cursor.getDouble(cursor.getColumnIndexOrThrow("invest_market_value")),
                investCost = cursor.getDouble(cursor.getColumnIndexOrThrow("invest_cost")),
                investUnrealizedGain = cursor.getDouble(cursor.getColumnIndexOrThrow("invest_unrealized_gain")),
                domesticValue = cursor.getDouble(cursor.getColumnIndexOrThrow("domestic_value")),
                overseasValue = cursor.getDouble(cursor.getColumnIndexOrThrow("overseas_value")),
                strategies = DailyNavSnapshotJson.parseStrategies(
                    cursor.getStringOrNull("strategy_breakdown_json"),
                ),
                holdingsBaseline = DailyNavSnapshotJson.parseBaselines(
                    cursor.getStringOrNull("holdings_baseline_json"),
                ),
                netWorth = cursor.getDoubleOrNull("net_worth"),
                totalAssets = cursor.getDoubleOrNull("total_assets"),
                totalLiabilities = cursor.getDoubleOrNull("total_liabilities"),
                cashValue = cursor.getDoubleOrNull("cash_value"),
                creditDebt = cursor.getDoubleOrNull("credit_debt"),
                receivableValue = cursor.getDoubleOrNull("receivable_value"),
                payableDebt = cursor.getDoubleOrNull("payable_debt"),
            )
        }
    }
    return result
}

private fun readDividends(db: SQLiteDatabase): List<DividendRecord> {
    val result = ArrayList<DividendRecord>()
    db.query("dividends", null, null, null, null, null, "asset_key ASC, ex_date ASC").use { cursor ->
        while (cursor.moveToNext()) {
            result += DividendRecord(
                assetKey = cursor.getString(cursor.getColumnIndexOrThrow("asset_key")),
                exDate = cursor.getString(cursor.getColumnIndexOrThrow("ex_date")),
                amount = cursor.getDouble(cursor.getColumnIndexOrThrow("amount")),
                currency = cursor.getString(cursor.getColumnIndexOrThrow("currency")),
                source = cursor.getString(cursor.getColumnIndexOrThrow("source")),
            )
        }
    }
    return result
}

private fun readDividendFetchMeta(db: SQLiteDatabase): List<DividendFetchMeta> {
    val result = ArrayList<DividendFetchMeta>()
    db.query("dividend_fetch_meta", null, null, null, null, null, "asset_key ASC").use { cursor ->
        while (cursor.moveToNext()) {
            val rawStatus = cursor.getString(cursor.getColumnIndexOrThrow("status"))
            val status = DividendFetchStatus.entries.firstOrNull { it.wireValue == rawStatus }
                ?: DividendFetchStatus.OK
            result += DividendFetchMeta(
                assetKey = cursor.getString(cursor.getColumnIndexOrThrow("asset_key")),
                status = status,
                source = cursor.getStringOrNull("source"),
                fetchedAt = cursor.getString(cursor.getColumnIndexOrThrow("fetched_at")),
            )
        }
    }
    return result
}

// ---- row writers ----

private fun normalizeAsset(asset: Asset): Asset {
    val identity = AssetIdentity(
        key = asset.key,
        ticker = asset.ticker,
        marketRaw = asset.market?.name,
        currency = asset.currency,
    )
    return asset.copy(
        market = identity.market,
        pool = identity.pool,
        strategyGroupId = asset.strategyGroupId.trim().ifEmpty { StrategyGroup.DEFAULT_ID },
    )
}

private fun upsertAssetRow(db: SQLiteDatabase, asset: Asset): Long {
    db.insertWithOnConflict("assets", null, assetValues(asset), SQLiteDatabase.CONFLICT_REPLACE)
    return findIdByColumn(db, "assets", "id", "key", asset.key) ?: 0L
}

private fun upsertHoldingRow(db: SQLiteDatabase, holding: Holding) {
    db.insertWithOnConflict("holdings", null, holdingValues(holding), SQLiteDatabase.CONFLICT_REPLACE)
}

private fun upsertSnapshotRow(db: SQLiteDatabase, snapshot: Snapshot) {
    val values = ContentValues().apply {
        put("date", snapshot.date)
        put("total_value", snapshot.totalValue)
        put("domestic_value", snapshot.domesticValue)
        put("overseas_value", snapshot.overseasValue)
    }
    db.insertWithOnConflict("snapshots", null, values, SQLiteDatabase.CONFLICT_REPLACE)
}

private fun upsertPriceRow(db: SQLiteDatabase, point: PricePoint) {
    val values = ContentValues().apply {
        put("asset_key", point.assetKey)
        put("date", point.date)
        put("close", point.close)
        putNullableDouble("raw_close", point.rawClose)
        put("currency", point.currency.trim().uppercase(Locale.ROOT).ifEmpty { "CNY" })
    }
    db.insertWithOnConflict("prices", null, values, SQLiteDatabase.CONFLICT_REPLACE)
}

private fun upsertDailyNavSnapshotRow(db: SQLiteDatabase, snapshot: DailyNavSnapshot) {
    val values = ContentValues().apply {
        put("date", snapshot.date)
        put("invest_market_value", snapshot.investMarketValue)
        put("invest_cost", snapshot.investCost)
        put("invest_unrealized_gain", snapshot.investUnrealizedGain)
        put("domestic_value", snapshot.domesticValue)
        put("overseas_value", snapshot.overseasValue)
        put("strategy_breakdown_json", DailyNavSnapshotJson.encodeStrategiesText(snapshot.strategies))
        put("holdings_baseline_json", DailyNavSnapshotJson.encodeBaselinesText(snapshot.holdingsBaseline))
        putNullableDouble("net_worth", snapshot.netWorth)
        putNullableDouble("total_assets", snapshot.totalAssets)
        putNullableDouble("total_liabilities", snapshot.totalLiabilities)
        putNullableDouble("cash_value", snapshot.cashValue)
        putNullableDouble("credit_debt", snapshot.creditDebt)
        putNullableDouble("receivable_value", snapshot.receivableValue)
        putNullableDouble("payable_debt", snapshot.payableDebt)
    }
    db.insertWithOnConflict("daily_nav_snapshots", null, values, SQLiteDatabase.CONFLICT_REPLACE)
}

private fun upsertIncomePeriodRow(db: SQLiteDatabase, period: IncomePeriod) {
    val values = ContentValues().apply {
        put("period", period.period.wireValue)
        put("period_end", period.periodEnd)
        put("dividends", period.dividends)
        put("realized_pnl", period.realizedPnl)
        if (period.source == null) putNull("source") else put("source", period.source)
    }
    db.insertWithOnConflict("income_periods", null, values, SQLiteDatabase.CONFLICT_REPLACE)
}

private fun upsertQuarterlyReportRow(db: SQLiteDatabase, report: QuarterlyReport) {
    val values = ContentValues().apply {
        put("period_end", report.periodEnd)
        putNullableDouble("market_value", report.marketValue)
        putNullableDouble("total_cost", report.totalCost)
        putNullableDouble("interest_domestic", report.interestDomestic)
        putNullableDouble("interest_overseas", report.interestOverseas)
        putNullableDouble("dividend_domestic", report.dividendDomestic)
        putNullableDouble("dividend_overseas", report.dividendOverseas)
        putNullableDouble("capital_gain_domestic", report.capitalGainDomestic)
        putNullableDouble("capital_gain_overseas", report.capitalGainOverseas)
        putNullableDouble("taxes", report.taxes)
        if (report.source == null) putNull("source") else put("source", report.source)
    }
    db.insertWithOnConflict("quarterly_reports", null, values, SQLiteDatabase.CONFLICT_REPLACE)
}

private fun upsertFxRateRow(db: SQLiteDatabase, rate: FxRate) {
    val currency = rate.currency.trim().uppercase(Locale.ROOT)
    val values = ContentValues().apply {
        put("currency", currency)
        put("rate_to_cny", rate.rateToCny)
        put("as_of_date", rate.asOfDate)
        if (rate.source == null) putNull("source") else put("source", rate.source)
    }
    db.insertWithOnConflict("fx_rates", null, values, SQLiteDatabase.CONFLICT_REPLACE)
}

private fun upsertQuoteRow(db: SQLiteDatabase, quote: Quote) {
    db.insertWithOnConflict("quotes", null, quoteValues(quote), SQLiteDatabase.CONFLICT_REPLACE)
}

private fun upsertDividendRow(db: SQLiteDatabase, dividend: DividendRecord) {
    val values = ContentValues().apply {
        put("asset_key", dividend.assetKey)
        put("ex_date", dividend.exDate)
        put("amount", dividend.amount)
        put("currency", dividend.currency)
        put("source", dividend.source)
    }
    db.insertWithOnConflict("dividends", null, values, SQLiteDatabase.CONFLICT_REPLACE)
}

private fun upsertDividendMetaRow(db: SQLiteDatabase, meta: DividendFetchMeta) {
    val values = ContentValues().apply {
        put("asset_key", meta.assetKey)
        put("status", meta.status.wireValue)
        if (meta.source == null) putNull("source") else put("source", meta.source)
        put("fetched_at", meta.fetchedAt)
    }
    db.insertWithOnConflict("dividend_fetch_meta", null, values, SQLiteDatabase.CONFLICT_REPLACE)
}

private fun accountValues(account: Account): ContentValues = ContentValues().apply {
    put("uuid", account.uuid)
    put("name", account.name)
    put("type", account.type.name)
    put("currency", account.currency)
    put("initial_balance", account.initialBalance)
    if (account.creditLimit == null) putNull("credit_limit") else put("credit_limit", account.creditLimit)
    put("color_hex", account.colorHex)
    put("sort_order", account.sortOrder)
    put("archived", if (account.archived) 1 else 0)
    put("updated_at", account.updatedAt)
    if (account.deletedAt == null) putNull("deleted_at") else put("deleted_at", account.deletedAt)
    put("card_tail", account.cardTail)
    put("include_in_assets", if (account.includeInAssets) 1 else 0)
    put("note", account.note)
    put("due_date", account.dueDate)
}

private fun categoryValues(category: Category): ContentValues = ContentValues().apply {
    put("uuid", category.uuid)
    put("name", category.name)
    put("tx_type", category.txType.name)
    put("icon_key", category.iconKey)
    put("color_hex", category.colorHex)
    put("sort_order", category.sortOrder)
    put("is_preset", if (category.isPreset) 1 else 0)
    put("updated_at", category.updatedAt)
    if (category.deletedAt == null) putNull("deleted_at") else put("deleted_at", category.deletedAt)
    put("card_bg_hex", category.cardBgHex)
}

private fun transactionValues(tx: LedgerTransaction): ContentValues = ContentValues().apply {
    put("uuid", tx.uuid)
    put("tx_type", tx.txType.name)
    put("account_id", tx.accountId)
    if (tx.toAccountId == null) putNull("to_account_id") else put("to_account_id", tx.toAccountId)
    if (tx.categoryId == null) putNull("category_id") else put("category_id", tx.categoryId)
    put("amount", tx.amount)
    put("currency", tx.currency)
    if (tx.toAmount == null) putNull("to_amount") else put("to_amount", tx.toAmount)
    if (tx.toCurrency == null) putNull("to_currency") else put("to_currency", tx.toCurrency)
    put("date", tx.date)
    put("timestamp_millis", tx.timestampMillis)
    put("note", tx.note)
    put("tags", encodeTags(tx.tags))
    if (tx.linkedAssetKey == null) putNull("linked_asset_key") else put("linked_asset_key", tx.linkedAssetKey)
    put("updated_at", tx.updatedAt)
    if (tx.deletedAt == null) putNull("deleted_at") else put("deleted_at", tx.deletedAt)
    if (tx.subcategory == null) putNull("subcategory") else put("subcategory", tx.subcategory)
}

private fun assetValues(asset: Asset): ContentValues = ContentValues().apply {
    put("key", asset.key)
    put("name", asset.name)
    if (asset.ticker == null) putNull("ticker") else put("ticker", asset.ticker)
    if (asset.market == null) putNull("market") else put("market", asset.market.name)
    if (asset.assetClass == null) putNull("asset_class") else put("asset_class", asset.assetClass)
    put("pool", asset.pool.wireValue)
    put("currency", asset.currency)
    if (asset.source == null) putNull("source") else put("source", asset.source)
    if (asset.feeRate == null) putNull("fee_rate") else put("fee_rate", asset.feeRate)
    if (asset.sortOrder == null) putNull("sort_order") else put("sort_order", asset.sortOrder)
    put("strategy_group_id", asset.strategyGroupId.trim().ifEmpty { StrategyGroup.DEFAULT_ID })
}

private fun holdingValues(holding: Holding): ContentValues = ContentValues().apply {
    put("asset_key", holding.assetKey)
    put("quantity", holding.quantity)
    put("cost_basis", holding.costBasis)
    put("currency", holding.currency)
    put("as_of_date", holding.asOfDate)
}

private fun quoteValues(quote: Quote): ContentValues = ContentValues().apply {
    put("asset_key", quote.symbol)
    put("price", quote.price)
    put("date", quote.date)
    if (quote.currency == null) putNull("currency") else put("currency", quote.currency)
    put("source", quote.source)
}

private fun ContentValues.putNullableDouble(column: String, value: Double?) {
    if (value == null) putNull(column) else put(column, value)
}

private fun encodeTags(tags: List<String>): String =
    SimpleJson.stringify(
        JsonValue.JsonArray(tags.map { JsonValue.JsonString(it) }),
        pretty = false,
        sortKeys = false,
    )

private fun decodeTags(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return try {
        val parsed = SimpleJson.parse(raw)
        if (parsed is JsonValue.JsonArray) {
            parsed.items.mapNotNull { (it as? JsonValue.JsonString)?.value }
        } else {
            emptyList()
        }
    } catch (_: IllegalArgumentException) {
        raw.split(';').map { it.trim() }.filter { it.isNotEmpty() }
    }
}

private fun parsePool(raw: String?): Pool = when (raw?.trim()?.lowercase(Locale.ROOT)) {
    "domestic", "境内" -> Pool.DOMESTIC
    else -> Pool.OVERSEAS
}

private fun findIdBy(db: SQLiteDatabase, table: String, column: String, value: Any): Long? =
    findIdByColumn(db, table, "id", column, value)

private fun findIdByColumn(
    db: SQLiteDatabase,
    table: String,
    idColumn: String,
    column: String,
    value: Any,
): Long? {
    db.query(
        table, arrayOf(idColumn), "$column = ?", arrayOf(value.toString()),
        null, null, null, "1",
    ).use { cursor ->
        if (cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getLong(0)
    }
    return null
}

private fun Cursor.getDoubleOrNull(column: String): Double? {
    val index = getColumnIndexOrThrow(column)
    return if (isNull(index)) null else getDouble(index)
}

private fun Cursor.getLongOrNull(column: String): Long? {
    val index = getColumnIndexOrThrow(column)
    return if (isNull(index)) null else getLong(index)
}

private fun Cursor.getStringOrNull(column: String): String? {
    val index = getColumnIndexOrThrow(column)
    return if (isNull(index)) null else getString(index)
}

private fun <T, K> dedupeBy(items: List<T>, key: (T) -> K): List<T> {
    val map = LinkedHashMap<K, T>()
    for (item in items) map[key(item)] = item
    return map.values.toList()
}
