package io.portfoliomanager.android.data

import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.AssetIdentity
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.DailyNavSnapshot
import io.portfoliomanager.android.domain.DefaultCatalog
import io.portfoliomanager.android.domain.DividendFetchMeta
import io.portfoliomanager.android.domain.DividendFetchStatus
import io.portfoliomanager.android.domain.DividendRecord
import io.portfoliomanager.android.domain.FinancialPeriod
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.IncomePeriod
import io.portfoliomanager.android.domain.LedgerBook
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.QuarterlyReport
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.domain.Snapshot
import io.portfoliomanager.android.domain.StrategyGroup
import io.portfoliomanager.android.domain.Subcategory
import io.portfoliomanager.android.domain.SyncMeta
import io.portfoliomanager.android.domain.TxType
import java.time.Instant
import java.util.Locale
import java.util.UUID

data class LedgerExtension(
    val ledgerSchemaVersion: Int = 1,
    val syncMeta: SyncMeta = SyncMeta(deviceId = ""),
    val accounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val transactions: List<LedgerTransaction> = emptyList(),
    val books: List<LedgerBook> = emptyList(),
    val subcategories: List<Subcategory> = emptyList(),
)

data class PortfolioBackupBundle(
    val schemaVersion: Int = 12,
    val assets: List<Asset> = emptyList(),
    val holdings: List<Holding> = emptyList(),
    val snapshots: List<Snapshot> = emptyList(),
    val incomePeriods: List<IncomePeriod> = emptyList(),
    val quarterlyReports: List<QuarterlyReport> = emptyList(),
    val fxRates: List<FxRate> = emptyList(),
    val quotes: List<Quote> = emptyList(),
    val dividends: List<DividendRecord> = emptyList(),
    val dividendFetchMeta: List<DividendFetchMeta> = emptyList(),
    val ledgerExtension: LedgerExtension? = null,
    val strategyGroups: List<StrategyGroup> = emptyList(),
    val dailyNavSnapshots: List<DailyNavSnapshot> = emptyList(),
)

/** 局域网扫码同步前的摘要：来源设备 / 导出时间 / 各表数量。 */
data class AssetSyncPreview(
    val deviceName: String,
    val exportedAt: String,
    val assetCount: Int,
    val holdingCount: Int,
    val strategyGroupCount: Int,
)

/**
 * Schema v12 backup codec. The portfolio tables mirror macOS BackupManager.exportJSON
 * column-for-column; the Android-only ledger tables live under ledger_extension.
 */
object PortfolioBackupCodec {
    const val SCHEMA_VERSION: Int = 12

    fun encode(bundle: PortfolioBackupBundle): String {
        val root = LinkedHashMap<String, JsonValue>()
        root["schema_version"] = SCHEMA_VERSION.toJsonValue()
        root["strategy_groups"] = JsonValue.JsonArray(normalizeStrategyGroups(bundle.strategyGroups).map(::encodeStrategyGroup))
        root["assets"] = JsonValue.JsonArray(bundle.assets.map(::encodeAsset))
        root["holdings"] = JsonValue.JsonArray(bundle.holdings.map(::encodeHolding))
        root["snapshots"] = JsonValue.JsonArray(bundle.snapshots.map(::encodeSnapshot))
        root["income_periods"] = JsonValue.JsonArray(bundle.incomePeriods.map(::encodeIncomePeriod))
        root["quarterly_reports"] = JsonValue.JsonArray(bundle.quarterlyReports.map(::encodeQuarterlyReport))
        root["fx_rates"] = JsonValue.JsonArray(bundle.fxRates.map(::encodeFxRate))
        root["quotes"] = JsonValue.JsonArray(bundle.quotes.map(::encodeQuote))
        root["dividends"] = JsonValue.JsonArray(bundle.dividends.map(::encodeDividend))
        root["dividend_fetch_meta"] = JsonValue.JsonArray(bundle.dividendFetchMeta.map(::encodeDividendMeta))
        root["daily_nav_snapshots"] = JsonValue.JsonArray(
            bundle.dailyNavSnapshots.map { encodeDailyNavSnapshot(it, includeLedgerColumns = true) },
        )
        bundle.ledgerExtension?.let { root["ledger_extension"] = encodeLedgerExtension(it) }
        return SimpleJson.stringify(JsonValue.JsonObject(root))
    }

    fun decode(jsonText: String): PortfolioBackupBundle {
        val root = SimpleJson.parse(jsonText) as? JsonValue.JsonObject
            ?: throw IllegalArgumentException("Backup JSON root must be an object")
        val schemaVersion = root.lng("schema_version")?.toInt() ?: SCHEMA_VERSION
        val assets = rows(root, "assets").mapIndexed { index, row -> decodeAsset(row, index) }
        val strategyGroups = normalizeStrategyGroups(
            rows(root, "strategy_groups").mapIndexed { index, row -> decodeStrategyGroup(row, index) },
        )
        val holdings = rows(root, "holdings").mapIndexed { index, row -> decodeHolding(row, index) }
        val snapshots = rows(root, "snapshots").mapIndexed { index, row -> decodeSnapshot(row, index) }
        val incomePeriods = rows(root, "income_periods").mapIndexed { index, row -> decodeIncomePeriod(row, index) }
        val quarterlyReports = rows(root, "quarterly_reports").mapIndexed { index, row -> decodeQuarterlyReport(row, index) }
        val fxRates = rows(root, "fx_rates").mapIndexed { index, row -> decodeFxRate(row, index) }
        val quotes = rows(root, "quotes").mapIndexed { index, row -> decodeQuote(row, index) }
        val dividends = rows(root, "dividends").mapIndexed { index, row -> decodeDividend(row, index) }
        val metaByAsset = LinkedHashMap<String, DividendFetchMeta>()
        rows(root, "dividend_fetch_meta").forEachIndexed { index, row ->
            val meta = decodeDividendMeta(row, index)
            metaByAsset[meta.assetKey] = meta
        }
        for (dividend in dividends) {
            if (!metaByAsset.containsKey(dividend.assetKey)) {
                metaByAsset[dividend.assetKey] = DividendFetchMeta(
                    assetKey = dividend.assetKey,
                    status = DividendFetchStatus.OK,
                    source = null,
                    fetchedAt = "",
                )
            }
        }
        val ledgerExtension = root.entries["ledger_extension"]?.let(::decodeLedgerExtension)
        val dailyNavSnapshots = rows(root, "daily_nav_snapshots").mapIndexedNotNull { index, row ->
            decodeDailyNavSnapshot(row, index)
        }
        return PortfolioBackupBundle(
            schemaVersion = schemaVersion,
            assets = assets,
            holdings = holdings,
            snapshots = snapshots,
            incomePeriods = incomePeriods,
            quarterlyReports = quarterlyReports,
            fxRates = fxRates,
            quotes = quotes,
            dividends = dividends,
            dividendFetchMeta = metaByAsset.values.toList(),
            ledgerExtension = ledgerExtension,
            strategyGroups = strategyGroups,
            dailyNavSnapshots = dailyNavSnapshots,
        )
    }

    /** 仅导出 7 张投资资产表；不含账本、快照、财务季报。 */
    fun encodeAssetOnlyJson(
        snapshot: PortfolioBackupBundle,
        deviceName: String,
        exportedAt: String = Instant.now().toString(),
    ): String {
        val root = LinkedHashMap<String, JsonValue>()
        root["schema_version"] = SCHEMA_VERSION.toJsonValue()
        root["exported_at"] = exportedAt.toJsonValue()
        root["device_name"] = deviceName.trim().ifEmpty { "Android" }.toJsonValue()
        root["strategy_groups"] = JsonValue.JsonArray(
            normalizeStrategyGroups(snapshot.strategyGroups).map(::encodeStrategyGroup),
        )
        root["assets"] = JsonValue.JsonArray(snapshot.assets.map(::encodeAsset))
        root["holdings"] = JsonValue.JsonArray(snapshot.holdings.map(::encodeHolding))
        root["quotes"] = JsonValue.JsonArray(snapshot.quotes.map(::encodeQuote))
        root["fx_rates"] = JsonValue.JsonArray(snapshot.fxRates.map(::encodeFxRate))
        root["dividends"] = JsonValue.JsonArray(snapshot.dividends.map(::encodeDividend))
        root["dividend_fetch_meta"] = JsonValue.JsonArray(snapshot.dividendFetchMeta.map(::encodeDividendMeta))
        root["daily_nav_snapshots"] = JsonValue.JsonArray(
            snapshot.dailyNavSnapshots.map { encodeDailyNavSnapshot(it, includeLedgerColumns = false) },
        )
        return SimpleJson.stringify(JsonValue.JsonObject(root))
    }

    /** 校验资产专用 JSON，并返回覆盖前的摘要；拒绝非对象、缺版本或非法表类型。 */
    fun encodeAssetOnlyJson(
        snapshot: AppSnapshot,
        deviceName: String,
        exportedAt: String = Instant.now().toString(),
    ): String = encodeAssetOnlyJson(
        PortfolioBackupBundle(
            schemaVersion = SCHEMA_VERSION,
            strategyGroups = snapshot.strategyGroups,
            assets = snapshot.assets,
            holdings = snapshot.holdings,
            fxRates = snapshot.fxRates,
            quotes = snapshot.quotes,
            dailyNavSnapshots = snapshot.dailyNavSnapshots,
        ),
        deviceName = deviceName,
        exportedAt = exportedAt,
    )

    fun inspectAssetOnlyJson(bytes: ByteArray): AssetSyncPreview {
        val text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        val root = SimpleJson.parse(text) as? JsonValue.JsonObject
            ?: throw IllegalArgumentException("资产同步 JSON 根节点必须为对象")
        val version = root.lng("schema_version")?.toInt()
            ?: throw IllegalArgumentException("资产同步 JSON 缺少 schema_version")
        if (version < 1 || version > SCHEMA_VERSION) {
            throw IllegalArgumentException("不支持的资产同步 schema_version: $version")
        }
        for (table in ASSET_ONLY_TABLES) {
            val node = root.entries[table] ?: continue
            if (node !is JsonValue.JsonArray) throw IllegalArgumentException("资产同步字段 '$table' 必须为数组")
            node.items.forEachIndexed { index, item ->
                if (item !is JsonValue.JsonObject) {
                    throw IllegalArgumentException("资产同步字段 '$table'[$index] 必须为对象")
                }
            }
        }
        val groups = rows(root, "strategy_groups")
        return AssetSyncPreview(
            deviceName = root.str("device_name") ?: "",
            exportedAt = root.str("exported_at") ?: "",
            assetCount = rows(root, "assets").size,
            holdingCount = rows(root, "holdings").size,
            strategyGroupCount = if (groups.isEmpty()) 1 else groups.size,
        )
    }

    fun inspectAssetOnlyJson(jsonText: String): AssetSyncPreview =
        inspectAssetOnlyJson(jsonText.removePrefix("\uFEFF").toByteArray(Charsets.UTF_8))

    /** 解码资产专用 / 局域网同步 JSON（与 macOS AssetOnlyJSONCodec 互通的字段口径）。 */
    fun decodeAssetOnlyJson(jsonText: String): PortfolioBackupBundle =
        decode(jsonText.removePrefix("\uFEFF"))

    fun decodeAssetOnlyJson(bytes: ByteArray): PortfolioBackupBundle =
        decodeAssetOnlyJson(String(bytes, Charsets.UTF_8))

    // ---- encoding ----

    private fun encodeAsset(asset: Asset): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "key" to asset.key.toJsonValue(),
        "name" to asset.name.toJsonValue(),
        "ticker" to nullableString(asset.ticker),
        "market" to nullableString(asset.market?.name),
        "asset_class" to nullableString(asset.assetClass),
        "pool" to asset.pool.wireValue.toJsonValue(),
        "currency" to asset.currency.toJsonValue(),
        "source" to nullableString(asset.source),
        "fee_rate" to nullableDouble(asset.feeRate),
        "sort_order" to nullableDouble(asset.sortOrder),
        "strategy_group_id" to asset.strategyGroupId.trim().ifEmpty { StrategyGroup.DEFAULT_ID }.toJsonValue(),
    ))

    private fun encodeStrategyGroup(group: StrategyGroup): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "id" to group.id.toJsonValue(),
        "name" to group.name.toJsonValue(),
        "icon" to group.icon.ifBlank { StrategyGroup.DEFAULT_ICON }.toJsonValue(),
        "sort_order" to group.sortOrder.toJsonValue(),
        "is_default" to (group.isDefault || group.id == StrategyGroup.DEFAULT_ID).toJsonValue(),
    ))

    private fun encodeHolding(holding: Holding): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "asset_key" to holding.assetKey.toJsonValue(),
        "quantity" to holding.quantity.toJsonValue(),
        "cost_basis" to holding.costBasis.toJsonValue(),
        "currency" to holding.currency.toJsonValue(),
        "as_of_date" to holding.asOfDate.toJsonValue(),
    ))

    private fun encodeSnapshot(snapshot: Snapshot): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "date" to snapshot.date.toJsonValue(),
        "total_value" to snapshot.totalValue.toJsonValue(),
        "domestic_value" to snapshot.domesticValue.toJsonValue(),
        "overseas_value" to snapshot.overseasValue.toJsonValue(),
    ))

    private fun encodeIncomePeriod(period: IncomePeriod): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "id" to nullableLong(period.id),
        "period" to period.period.wireValue.toJsonValue(),
        "period_end" to period.periodEnd.toJsonValue(),
        "dividends" to period.dividends.toJsonValue(),
        "realized_pnl" to period.realizedPnl.toJsonValue(),
        "source" to nullableString(period.source),
    ))

    private fun encodeQuarterlyReport(report: QuarterlyReport): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "id" to nullableLong(report.id),
        "period_end" to report.periodEnd.toJsonValue(),
        "market_value" to nullableDouble(report.marketValue),
        "total_cost" to nullableDouble(report.totalCost),
        "interest_domestic" to nullableDouble(report.interestDomestic),
        "interest_overseas" to nullableDouble(report.interestOverseas),
        "dividend_domestic" to nullableDouble(report.dividendDomestic),
        "dividend_overseas" to nullableDouble(report.dividendOverseas),
        "capital_gain_domestic" to nullableDouble(report.capitalGainDomestic),
        "capital_gain_overseas" to nullableDouble(report.capitalGainOverseas),
        "taxes" to nullableDouble(report.taxes),
        "source" to nullableString(report.source),
    ))

    private fun encodeFxRate(rate: FxRate): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "currency" to rate.currency.toJsonValue(),
        "rate_to_cny" to rate.rateToCny.toJsonValue(),
        "as_of_date" to rate.asOfDate.toJsonValue(),
        "source" to nullableString(rate.source),
    ))

    private fun encodeQuote(quote: Quote): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "asset_key" to quote.symbol.toJsonValue(),
        "price" to quote.price.toJsonValue(),
        "date" to quote.date.toJsonValue(),
        "currency" to nullableString(quote.currency),
        "source" to quote.source.toJsonValue(),
    ))

    private fun encodeDividend(dividend: DividendRecord): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "asset_key" to dividend.assetKey.toJsonValue(),
        "ex_date" to dividend.exDate.toJsonValue(),
        "amount" to dividend.amount.toJsonValue(),
        "currency" to dividend.currency.toJsonValue(),
        "source" to dividend.source.toJsonValue(),
    ))

    private fun encodeDividendMeta(meta: DividendFetchMeta): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "asset_key" to meta.assetKey.toJsonValue(),
        "status" to meta.status.wireValue.toJsonValue(),
        "source" to nullableString(meta.source),
        "fetched_at" to meta.fetchedAt.toJsonValue(),
    ))

    private fun encodeDailyNavSnapshot(
        snapshot: DailyNavSnapshot,
        includeLedgerColumns: Boolean,
    ): JsonValue {
        val fields = linkedMapOf<String, JsonValue>(
            "date" to snapshot.date.toJsonValue(),
            "invest_market_value" to snapshot.investMarketValue.toJsonValue(),
            "invest_cost" to snapshot.investCost.toJsonValue(),
            "invest_unrealized_gain" to snapshot.investUnrealizedGain.toJsonValue(),
            "domestic_value" to snapshot.domesticValue.toJsonValue(),
            "overseas_value" to snapshot.overseasValue.toJsonValue(),
            "strategy_breakdown_json" to
                DailyNavSnapshotJson.encodeStrategiesText(snapshot.strategies).toJsonValue(),
            "holdings_baseline_json" to
                DailyNavSnapshotJson.encodeBaselinesText(snapshot.holdingsBaseline).toJsonValue(),
        )
        if (includeLedgerColumns) {
            fields["net_worth"] = nullableDouble(snapshot.netWorth)
            fields["total_assets"] = nullableDouble(snapshot.totalAssets)
            fields["total_liabilities"] = nullableDouble(snapshot.totalLiabilities)
            fields["cash_value"] = nullableDouble(snapshot.cashValue)
            fields["credit_debt"] = nullableDouble(snapshot.creditDebt)
            fields["receivable_value"] = nullableDouble(snapshot.receivableValue)
            fields["payable_debt"] = nullableDouble(snapshot.payableDebt)
        }
        return JsonValue.JsonObject(fields)
    }

    private fun encodeLedgerExtension(extension: LedgerExtension): JsonValue {
        val bookUuidById = extension.books.associate { it.id to it.uuid }
        return JsonValue.JsonObject(linkedMapOf(
            "ledger_schema_version" to extension.ledgerSchemaVersion.toJsonValue(),
            "sync_meta" to JsonValue.JsonObject(linkedMapOf(
                "device_id" to extension.syncMeta.deviceId.toJsonValue(),
                "last_sync_at" to nullableLong(extension.syncMeta.lastSyncAt),
                "schema_version" to extension.syncMeta.schemaVersion.toJsonValue(),
                "theme_id" to extension.syncMeta.themeId.toJsonValue(),
                "ui_density" to extension.syncMeta.uiDensity.toJsonValue(),
                "active_book_id" to nullableLong(extension.syncMeta.activeBookId),
            )),
            "books" to JsonValue.JsonArray(extension.books.map(::encodeBook)),
            "subcategories" to JsonValue.JsonArray(extension.subcategories.map(::encodeSubcategory)),
            "accounts" to JsonValue.JsonArray(extension.accounts.map(::encodeAccount)),
            "categories" to JsonValue.JsonArray(
                extension.categories.map { encodeCategory(it, bookUuidById[it.bookId]) },
            ),
            "transactions" to JsonValue.JsonArray(
                extension.transactions.map { tx ->
                    encodeTransaction(tx, tx.bookId?.let { bookUuidById[it] })
                },
            ),
        ))
    }

    private fun encodeBook(book: LedgerBook): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "id" to book.id.toJsonValue(),
        "uuid" to book.uuid.toJsonValue(),
        "name" to book.name.toJsonValue(),
        "currency" to book.currency.toJsonValue(),
        "sort_order" to book.sortOrder.toJsonValue(),
        "updated_at" to book.updatedAt.toJsonValue(),
        "deleted_at" to nullableLong(book.deletedAt),
    ))

    private fun encodeSubcategory(subcategory: Subcategory): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "id" to subcategory.id.toJsonValue(),
        "uuid" to subcategory.uuid.toJsonValue(),
        "category_id" to subcategory.categoryId.toJsonValue(),
        "name" to subcategory.name.toJsonValue(),
        "sort_order" to subcategory.sortOrder.toJsonValue(),
        "updated_at" to subcategory.updatedAt.toJsonValue(),
        "deleted_at" to nullableLong(subcategory.deletedAt),
    ))

    private fun encodeAccount(account: Account): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "id" to account.id.toJsonValue(),
        "uuid" to account.uuid.toJsonValue(),
        "name" to account.name.toJsonValue(),
        "type" to account.type.name.toJsonValue(),
        "currency" to account.currency.toJsonValue(),
        "initial_balance" to account.initialBalance.toJsonValue(),
        "credit_limit" to nullableDouble(account.creditLimit),
        "color_hex" to account.colorHex.toJsonValue(),
        "sort_order" to account.sortOrder.toJsonValue(),
        "archived" to account.archived.toJsonValue(),
        "updated_at" to account.updatedAt.toJsonValue(),
        "deleted_at" to nullableLong(account.deletedAt),
        "card_tail" to account.cardTail.toJsonValue(),
        "include_in_assets" to account.includeInAssets.toJsonValue(),
        "note" to account.note.toJsonValue(),
        "due_date" to account.dueDate.toJsonValue(),
    ))

    private fun encodeCategory(category: Category, bookUuid: String?): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "id" to category.id.toJsonValue(),
        "uuid" to category.uuid.toJsonValue(),
        "name" to category.name.toJsonValue(),
        "tx_type" to category.txType.name.toJsonValue(),
        "icon_key" to category.iconKey.toJsonValue(),
        "color_hex" to category.colorHex.toJsonValue(),
        "sort_order" to category.sortOrder.toJsonValue(),
        "is_preset" to category.isPreset.toJsonValue(),
        "updated_at" to category.updatedAt.toJsonValue(),
        "deleted_at" to nullableLong(category.deletedAt),
        "card_bg_hex" to category.cardBgHex.toJsonValue(),
        "book_id" to category.bookId.toJsonValue(),
        "book_uuid" to nullableString(bookUuid),
    ))

    private fun encodeTransaction(tx: LedgerTransaction, bookUuid: String?): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "id" to tx.id.toJsonValue(),
        "uuid" to tx.uuid.toJsonValue(),
        "tx_type" to tx.txType.name.toJsonValue(),
        "account_id" to tx.accountId.toJsonValue(),
        "to_account_id" to nullableLong(tx.toAccountId),
        "category_id" to nullableLong(tx.categoryId),
        "amount" to tx.amount.toJsonValue(),
        "currency" to tx.currency.toJsonValue(),
        "to_amount" to nullableDouble(tx.toAmount),
        "to_currency" to nullableString(tx.toCurrency),
        "date" to tx.date.toJsonValue(),
        "timestamp_millis" to tx.timestampMillis.toJsonValue(),
        "note" to tx.note.toJsonValue(),
        "tags" to JsonValue.JsonArray(tx.tags.map { it.toJsonValue() }),
        "linked_asset_key" to nullableString(tx.linkedAssetKey),
        "updated_at" to tx.updatedAt.toJsonValue(),
        "deleted_at" to nullableLong(tx.deletedAt),
        "subcategory" to nullableString(tx.subcategory),
        "book_id" to nullableLong(tx.bookId),
        "book_uuid" to nullableString(bookUuid),
        "account_amount" to nullableDouble(tx.accountAmount),
    ))

    // ---- decoding ----

    private fun rows(root: JsonValue.JsonObject, key: String): List<JsonValue.JsonObject> {
        val node = root.entries[key] ?: return emptyList()
        val array = node as? JsonValue.JsonArray
            ?: throw IllegalArgumentException("Backup field '$key' must be an array")
        return array.items.mapIndexed { index, item ->
            item as? JsonValue.JsonObject
                ?: throw IllegalArgumentException("Backup field '$key'[$index] must be an object")
        }
    }

    private fun requiredString(row: JsonValue.JsonObject, key: String, context: String): String =
        row.str(key) ?: throw IllegalArgumentException("$context: missing string field '$key'")

    private fun requiredLong(row: JsonValue.JsonObject, key: String, context: String): Long =
        row.lng(key) ?: throw IllegalArgumentException("$context: missing integer field '$key'")

    private fun decodeAsset(row: JsonValue.JsonObject, index: Int): Asset {
        val context = "assets[$index]"
        val key = requiredString(row, "key", context)
        val name = requiredString(row, "name", context)
        val ticker = row.str("ticker")
        val currency = row.str("currency") ?: "CNY"
        val marketRaw = row.str("market")
        val identity = AssetIdentity(key = key, ticker = ticker, marketRaw = marketRaw, currency = currency)
        return Asset(
            id = null,
            key = key,
            name = name,
            ticker = ticker,
            market = identity.market,
            assetClass = row.str("asset_class"),
            pool = identity.pool,
            currency = currency,
            source = row.str("source"),
            feeRate = row.dbl("fee_rate"),
            sortOrder = row.dbl("sort_order"),
            strategyGroupId = row.str("strategy_group_id")?.trim()?.takeIf { it.isNotEmpty() }
                ?: StrategyGroup.DEFAULT_ID,
        )
    }

    private fun decodeStrategyGroup(row: JsonValue.JsonObject, index: Int): StrategyGroup? {
        val id = row.str("id")?.trim().orEmpty()
        val name = row.str("name")?.trim().orEmpty()
        if (id.isEmpty() || name.isEmpty()) return null
        return StrategyGroup(
            id = id,
            name = name,
            icon = row.str("icon")?.takeIf { it.isNotBlank() } ?: StrategyGroup.DEFAULT_ICON,
            sortOrder = row.dbl("sort_order") ?: 0.0,
            isDefault = id == StrategyGroup.DEFAULT_ID || row.bool("is_default") == true,
        )
    }

    private fun normalizeStrategyGroups(groups: List<StrategyGroup?>): List<StrategyGroup> {
        val out = LinkedHashMap<String, StrategyGroup>()
        for (group in groups) {
            if (group == null) continue
            val id = group.id.trim()
            if (id.isEmpty()) continue
            out[id] = if (id == StrategyGroup.DEFAULT_ID) {
                group.copy(id = id, name = group.name.ifBlank { StrategyGroup.DEFAULT_NAME }, isDefault = true)
            } else {
                group.copy(id = id, name = group.name.ifBlank { id }, isDefault = false)
            }
        }
        if (StrategyGroup.DEFAULT_ID !in out) out[StrategyGroup.DEFAULT_ID] = StrategyGroup.defaultGroup()
        return out.values.toList()
    }

    private fun decodeHolding(row: JsonValue.JsonObject, index: Int): Holding = Holding(
        id = null,
        assetKey = requiredString(row, "asset_key", "holdings[$index]"),
        quantity = row.dbl("quantity") ?: 0.0,
        costBasis = row.dbl("cost_basis") ?: 0.0,
        currency = row.str("currency") ?: "CNY",
        asOfDate = row.str("as_of_date") ?: "",
)

    private fun decodeSnapshot(row: JsonValue.JsonObject, index: Int): Snapshot = Snapshot(
        id = null,
        date = requiredString(row, "date", "snapshots[$index]"),
        totalValue = row.dbl("total_value") ?: 0.0,
        domesticValue = row.dbl("domestic_value") ?: 0.0,
        overseasValue = row.dbl("overseas_value") ?: 0.0,
)

    private fun decodeIncomePeriod(row: JsonValue.JsonObject, index: Int): IncomePeriod {
        val context = "income_periods[$index]"
        val rawPeriod = requiredString(row, "period", context)
        val period = FinancialPeriod.entries.firstOrNull { it.wireValue == rawPeriod }
            ?: throw IllegalArgumentException("$context: unknown period '$rawPeriod'")
        return IncomePeriod(
            id = row.lng("id"),
            period = period,
            periodEnd = row.str("period_end") ?: "",
            dividends = row.dbl("dividends") ?: 0.0,
            realizedPnl = row.dbl("realized_pnl") ?: 0.0,
            source = row.str("source"),
        )
    }

    private fun decodeQuarterlyReport(row: JsonValue.JsonObject, index: Int): QuarterlyReport = QuarterlyReport(
        id = row.lng("id"),
        periodEnd = requiredString(row, "period_end", "quarterly_reports[$index]"),
        marketValue = row.dbl("market_value"),
        totalCost = row.dbl("total_cost"),
        interestDomestic = row.dbl("interest_domestic"),
        interestOverseas = row.dbl("interest_overseas"),
        dividendDomestic = row.dbl("dividend_domestic"),
        dividendOverseas = row.dbl("dividend_overseas"),
        capitalGainDomestic = row.dbl("capital_gain_domestic"),
        capitalGainOverseas = row.dbl("capital_gain_overseas"),
        taxes = row.dbl("taxes"),
        source = row.str("source"),
    )

    private fun decodeFxRate(row: JsonValue.JsonObject, index: Int): FxRate = FxRate(
        currency = requiredString(row, "currency", "fx_rates[$index]"),
        rateToCny = row.dbl("rate_to_cny") ?: 0.0,
        asOfDate = row.str("as_of_date") ?: "",
        source = row.str("source"),
    )

    private fun decodeQuote(row: JsonValue.JsonObject, index: Int): Quote = Quote(
        symbol = requiredString(row, "asset_key", "quotes[$index]"),
        price = row.dbl("price") ?: 0.0,
        currency = row.str("currency"),
        date = row.str("date") ?: "",
        source = row.str("source") ?: "",
)

    private fun decodeDividend(row: JsonValue.JsonObject, index: Int): DividendRecord {
        val context = "dividends[$index]"
        return DividendRecord(
            assetKey = requiredString(row, "asset_key", context),
            exDate = requiredString(row, "ex_date", context),
            amount = row.dbl("amount") ?: 0.0,
            currency = row.str("currency") ?: "CNY",
            source = row.str("source") ?: "backup",
        )
    }

    private fun decodeDividendMeta(row: JsonValue.JsonObject, index: Int): DividendFetchMeta {
        val rawStatus = row.str("status") ?: DividendFetchStatus.OK.wireValue
        val status = DividendFetchStatus.entries.firstOrNull { it.wireValue == rawStatus }
            ?: DividendFetchStatus.OK
        return DividendFetchMeta(
            assetKey = requiredString(row, "asset_key", "dividend_fetch_meta[$index]"),
            status = status,
            source = row.str("source"),
            fetchedAt = row.str("fetched_at") ?: "",
        )
    }

    private fun decodeDailyNavSnapshot(row: JsonValue.JsonObject, index: Int): DailyNavSnapshot? {
        val date = row.str("date")?.trim().orEmpty()
        if (date.isEmpty()) return null
        return DailyNavSnapshot(
            date = date,
            investMarketValue = optionalNumber(row, "invest_market_value", "investMarketValue") ?: 0.0,
            investCost = optionalNumber(row, "invest_cost", "investCost") ?: 0.0,
            investUnrealizedGain = optionalNumber(
                row, "invest_unrealized_gain", "investUnrealizedGain",
            ) ?: 0.0,
            domesticValue = optionalNumber(row, "domestic_value", "domesticValue") ?: 0.0,
            overseasValue = optionalNumber(row, "overseas_value", "overseasValue") ?: 0.0,
            strategies = DailyNavSnapshotJson.strategiesFromValue(
                row.entries["strategy_breakdown_json"]
                    ?: row.entries["strategies"]
                    ?: row.entries["strategyBreakdown"],
            ),
            holdingsBaseline = DailyNavSnapshotJson.baselinesFromValue(
                row.entries["holdings_baseline_json"]
                    ?: row.entries["holdings_baseline"]
                    ?: row.entries["holdingsBaseline"],
            ),
            netWorth = optionalNumber(row, "net_worth", "netWorth"),
            totalAssets = optionalNumber(row, "total_assets", "totalAssets"),
            totalLiabilities = optionalNumber(row, "total_liabilities", "totalLiabilities"),
            cashValue = optionalNumber(row, "cash_value", "cashValue"),
            creditDebt = optionalNumber(row, "credit_debt", "creditDebt"),
            receivableValue = optionalNumber(row, "receivable_value", "receivableValue"),
            payableDebt = optionalNumber(row, "payable_debt", "payableDebt"),
        )
    }

    private fun optionalNumber(row: JsonValue.JsonObject, vararg keys: String): Double? {
        for (key in keys) {
            row.dbl(key)?.let { return it }
            row.str(key)?.toDoubleOrNull()?.let { return it }
        }
        return null
    }

    private fun decodeLedgerExtension(node: JsonValue): LedgerExtension {
        val obj = node as? JsonValue.JsonObject
            ?: throw IllegalArgumentException("Backup field 'ledger_extension' must be an object")
        val ledgerVersion = obj.lng("ledger_schema_version")?.toInt() ?: 1
        val syncNode = obj.entries["sync_meta"]?.let {
            it as? JsonValue.JsonObject
                ?: throw IllegalArgumentException("Backup field 'ledger_extension.sync_meta' must be an object")
        }
        val syncMeta = if (syncNode == null) SyncMeta(deviceId = "", schemaVersion = ledgerVersion) else SyncMeta(
            deviceId = syncNode.str("device_id") ?: "",
            lastSyncAt = syncNode.lng("last_sync_at"),
            schemaVersion = syncNode.lng("schema_version")?.toInt() ?: ledgerVersion,
            themeId = syncNode.str("theme_id")?.takeIf { it.isNotBlank() } ?: "classic_yellow",
            uiDensity = syncNode.str("ui_density")?.takeIf { it.isNotBlank() } ?: "compact",
            activeBookId = syncNode.lng("active_book_id"),
        )
        val books = rows(obj, "books").mapIndexed { index, row -> decodeBook(row, index) }
        val bookIdByUuid = books.associate { it.uuid to it.id }
        val bookIds = books.mapTo(HashSet()) { it.id }
        val fallbackBookId = books.firstOrNull { it.uuid == LedgerBook.DEFAULT_UUID && it.deletedAt == null }?.id
            ?: books.firstOrNull { it.deletedAt == null }?.id
            ?: books.firstOrNull { it.uuid == LedgerBook.DEFAULT_UUID }?.id
            ?: books.firstOrNull()?.id
            ?: 1L
        val subcategories = rows(obj, "subcategories").mapIndexed { index, row ->
            decodeSubcategory(row, index)
        }
        val categories = rows(obj, "categories").mapIndexed { index, row ->
            decodeCategory(row, index, bookIdByUuid, bookIds, fallbackBookId)
        }
        val transactions = rows(obj, "transactions").mapIndexed { index, row ->
            decodeTransaction(row, index, bookIdByUuid, bookIds, fallbackBookId)
        }
        val extension = LedgerExtension(
            ledgerSchemaVersion = ledgerVersion,
            syncMeta = syncMeta,
            accounts = rows(obj, "accounts").mapIndexed { index, row -> decodeAccount(row, index) },
            categories = categories,
            transactions = transactions,
            books = books,
            subcategories = subcategories,
        )
        return if (ledgerVersion < 2 || books.isEmpty()) normalizeLegacyExtension(extension) else extension
    }

    private fun decodeBook(row: JsonValue.JsonObject, index: Int): LedgerBook {
        val context = "ledger_extension.books[$index]"
        return LedgerBook(
            id = requiredLong(row, "id", context),
            uuid = requiredString(row, "uuid", context),
            name = row.str("name") ?: LedgerBook.DEFAULT_NAME,
            currency = (row.str("currency") ?: LedgerBook.DEFAULT_CURRENCY).uppercase(Locale.ROOT),
            sortOrder = row.lng("sort_order")?.toInt() ?: 0,
            updatedAt = row.lng("updated_at") ?: 0L,
            deletedAt = row.lng("deleted_at"),
        )
    }

    private fun decodeSubcategory(row: JsonValue.JsonObject, index: Int): Subcategory {
        val context = "ledger_extension.subcategories[$index]"
        return Subcategory(
            id = requiredLong(row, "id", context),
            uuid = requiredString(row, "uuid", context),
            categoryId = requiredLong(row, "category_id", context),
            name = requiredString(row, "name", context),
            sortOrder = row.lng("sort_order")?.toInt() ?: 0,
            updatedAt = row.lng("updated_at") ?: 0L,
            deletedAt = row.lng("deleted_at"),
        )
    }

    /** 旧版 v1 备份兼容：按 v5->v6 同一口径补全默认账本、按币种分本、映射分类与二级分类种子。 */
    private fun normalizeLegacyExtension(extension: LedgerExtension): LedgerExtension {
        val books = extension.books.toMutableList()
        val defaultBook = books.firstOrNull { it.uuid == LedgerBook.DEFAULT_UUID } ?: LedgerBook(
            id = (books.maxOfOrNull { it.id } ?: 0L) + 1L,
            uuid = LedgerBook.DEFAULT_UUID,
            name = LedgerBook.DEFAULT_NAME,
            currency = LedgerBook.DEFAULT_CURRENCY,
            sortOrder = 0,
        ).also { books += it }
        val defaultBookId = defaultBook.id

        var nextCategoryId = (extension.categories.maxOfOrNull { it.id } ?: 0L) + 1L
        val categories = extension.categories.map { it.copy(bookId = defaultBookId) }.toMutableList()
        val sourceCategories = categories.toList()
        val originCategoryId = HashMap<Long, Long>()
        for (source in sourceCategories) originCategoryId[source.id] = source.id
        val historicalSubNames = HashMap<Long, LinkedHashSet<String>>()
        for (tx in extension.transactions) {
            val categoryId = tx.categoryId ?: continue
            val sub = tx.subcategory?.trim().orEmpty()
            if (sub.isEmpty()) continue
            historicalSubNames.getOrPut(categoryId) { LinkedHashSet() } += sub
        }

        val currencyCodes = LinkedHashSet<String>()
        for (tx in extension.transactions) {
            if (tx.deletedAt != null) continue
            if (tx.txType == TxType.TRANSFER) continue
            val code = tx.currency.trim().uppercase(Locale.ROOT)
            if (code.isNotEmpty() && code != LedgerBook.DEFAULT_CURRENCY) currencyCodes += code
        }
        val categoryMapsByCurrency = HashMap<String, Map<Long, Long>>()
        val bookIdByCurrency = HashMap<String, Long>()
        for (code in currencyCodes) {
            val existing = books.firstOrNull { it.uuid == "book-migrated-$code" }
            val book = existing ?: LedgerBook(
                id = (books.maxOfOrNull { it.id } ?: 0L) + 1L,
                uuid = "book-migrated-$code",
                name = currencyBookName(code),
                currency = code,
                sortOrder = books.size,
            ).also { books += it }
            bookIdByCurrency[code] = book.id
            val map = LinkedHashMap<Long, Long>()
            if (existing == null) {
                for (source in sourceCategories) {
                    val copy = source.copy(
                        id = nextCategoryId++,
                        uuid = UUID.randomUUID().toString(),
                        bookId = book.id,
                    )
                    categories += copy
                    originCategoryId[copy.id] = source.id
                    map[source.id] = copy.id
                }
            } else {
                for (source in sourceCategories) {
                    val match = categories.firstOrNull {
                        it.bookId == book.id && it.name == source.name && it.txType == source.txType &&
                            (it.deletedAt != null) == (source.deletedAt != null)
                    } ?: source.copy(
                        id = nextCategoryId++,
                        uuid = UUID.randomUUID().toString(),
                        bookId = book.id,
                    ).also { categories += it }
                    originCategoryId[match.id] = source.id
                    map[source.id] = match.id
                }
            }
            categoryMapsByCurrency[code] = map
        }

        val bookIds = books.mapTo(HashSet()) { it.id }
        val transactions = extension.transactions.map { tx ->
            if (tx.txType == TxType.TRANSFER) {
                tx.copy(bookId = null, accountAmount = null)
            } else {
                val code = tx.currency.trim().uppercase(Locale.ROOT)
                val mappedBookId = bookIdByCurrency[code]
                val mappedCategoryId = tx.categoryId?.let { categoryMapsByCurrency[code]?.get(it) }
                tx.copy(
                    bookId = mappedBookId ?: tx.bookId?.takeIf { it in bookIds } ?: defaultBookId,
                    categoryId = mappedCategoryId ?: tx.categoryId,
                )
            }
        }

        val subcategories = extension.subcategories.toMutableList()
        var nextSubcategoryId = (subcategories.maxOfOrNull { it.id } ?: 0L) + 1L
        val existingSubNames = HashMap<Long, MutableSet<String>>()
        for (sub in subcategories) {
            existingSubNames.getOrPut(sub.categoryId) { HashSet() } += sub.name.trim()
        }
        for (category in categories) {
            val desired = LinkedHashSet<String>()
            desired += DefaultCatalog.subcategoriesFor(category.name)
            originCategoryId[category.id]?.let { origin ->
                historicalSubNames[origin]?.let { desired += it }
            }
            for (tx in transactions) {
                if (tx.categoryId != category.id) continue
                val sub = tx.subcategory?.trim().orEmpty()
                if (sub.isNotEmpty()) desired += sub
            }
            val existing = existingSubNames.getOrPut(category.id) { HashSet() }
            var sortOrder = subcategories.count { it.categoryId == category.id }
            for (name in desired) {
                if (name in existing) continue
                subcategories += Subcategory(
                    id = nextSubcategoryId++,
                    uuid = UUID.randomUUID().toString(),
                    categoryId = category.id,
                    name = name,
                    sortOrder = sortOrder++,
                )
                existing += name
            }
        }

        val activeBookId = extension.syncMeta.activeBookId?.takeIf { it in bookIds } ?: defaultBookId
        return extension.copy(
            ledgerSchemaVersion = 2,
            syncMeta = extension.syncMeta.copy(activeBookId = activeBookId),
            categories = categories,
            transactions = transactions,
            books = books,
            subcategories = subcategories,
        )
    }

    private fun currencyBookName(code: String): String {
        val display = DefaultCatalog.currencies.firstOrNull { it.code == code }?.displayName
        return if (display != null) "${display}账本" else "${code}账本"
    }

    private fun decodeAccount(row: JsonValue.JsonObject, index: Int): Account {
        val context = "ledger_extension.accounts[$index]"
        val rawType = requiredString(row, "type", context)
        val type = AccountType.entries.firstOrNull { it.name.equals(rawType, ignoreCase = true) }
            ?: throw IllegalArgumentException("$context: unknown account type '$rawType'")
        return Account(
            id = requiredLong(row, "id", context),
            uuid = requiredString(row, "uuid", context),
            name = requiredString(row, "name", context),
            type = type,
            currency = row.str("currency") ?: "CNY",
            initialBalance = row.dbl("initial_balance") ?: 0.0,
            creditLimit = row.dbl("credit_limit"),
            colorHex = row.str("color_hex") ?: "#607D8B",
            sortOrder = row.lng("sort_order")?.toInt() ?: 0,
            archived = row.bool("archived") ?: false,
            updatedAt = row.lng("updated_at") ?: 0L,
            deletedAt = row.lng("deleted_at"),
            cardTail = row.str("card_tail") ?: "",
            includeInAssets = row.bool("include_in_assets") ?: true,
            note = row.str("note") ?: "",
            dueDate = row.str("due_date") ?: "",
        )
    }

    private fun decodeCategory(
        row: JsonValue.JsonObject,
        index: Int,
        bookIdByUuid: Map<String, Long>,
        bookIds: Set<Long>,
        fallbackBookId: Long,
    ): Category {
        val context = "ledger_extension.categories[$index]"
        val rawType = requiredString(row, "tx_type", context)
        val txType = parseTxType(rawType, context)
        val bookId = row.str("book_uuid")?.let { bookIdByUuid[it] }
            ?: row.lng("book_id")?.takeIf { it in bookIds }
            ?: fallbackBookId
        return Category(
            id = requiredLong(row, "id", context),
            uuid = requiredString(row, "uuid", context),
            name = requiredString(row, "name", context),
            txType = txType,
            iconKey = row.str("icon_key") ?: "more_horiz",
            colorHex = row.str("color_hex") ?: "#90A4AE",
            sortOrder = row.lng("sort_order")?.toInt() ?: 0,
            isPreset = row.bool("is_preset") ?: false,
            updatedAt = row.lng("updated_at") ?: 0L,
            deletedAt = row.lng("deleted_at"),
            cardBgHex = row.str("card_bg_hex")?.takeIf { it.isNotBlank() } ?: "#FFF9EB",
            bookId = bookId,
        )
    }

    private fun decodeTransaction(
        row: JsonValue.JsonObject,
        index: Int,
        bookIdByUuid: Map<String, Long>,
        bookIds: Set<Long>,
        fallbackBookId: Long,
    ): LedgerTransaction {
        val context = "ledger_extension.transactions[$index]"
        val rawType = requiredString(row, "tx_type", context)
        val txType = parseTxType(rawType, context)
        val bookId = row.str("book_uuid")?.let { bookIdByUuid[it] }
            ?: row.lng("book_id")?.takeIf { it in bookIds }
            ?: if (txType == TxType.TRANSFER) null else fallbackBookId
        return LedgerTransaction(
            id = requiredLong(row, "id", context),
            uuid = requiredString(row, "uuid", context),
            txType = txType,
            accountId = requiredLong(row, "account_id", context),
            toAccountId = row.lng("to_account_id"),
            categoryId = row.lng("category_id"),
            amount = row.dbl("amount") ?: 0.0,
            currency = row.str("currency") ?: "CNY",
            toAmount = row.dbl("to_amount"),
            toCurrency = row.str("to_currency"),
            date = row.str("date") ?: "",
            timestampMillis = row.lng("timestamp_millis") ?: 0L,
            note = row.str("note") ?: "",
            tags = decodeTags(row),
            linkedAssetKey = row.str("linked_asset_key"),
            updatedAt = row.lng("updated_at") ?: 0L,
            deletedAt = row.lng("deleted_at"),
            subcategory = row.str("subcategory")?.takeIf { it.isNotBlank() },
            bookId = if (txType == TxType.TRANSFER) null else bookId,
            accountAmount = if (txType == TxType.TRANSFER) null else row.dbl("account_amount")?.takeIf {
                it.isFinite() && it > 0.0
            },
        )
    }

    private fun decodeTags(row: JsonValue.JsonObject): List<String> = when (val tags = row.entries["tags"]) {
        null, JsonValue.JsonNull -> emptyList()
        is JsonValue.JsonArray -> tags.items.mapNotNull { it.str() }
        is JsonValue.JsonString -> tags.value.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        else -> throw IllegalArgumentException("ledger transaction 'tags' must be an array")
    }

    private fun parseTxType(raw: String, context: String): TxType =
        TxType.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            ?: throw IllegalArgumentException("$context: unknown transaction type '$raw'")

    private fun nullableString(value: String?): JsonValue = value?.toJsonValue() ?: JsonValue.JsonNull
    private fun nullableDouble(value: Double?): JsonValue = value?.toJsonValue() ?: JsonValue.JsonNull
    private fun nullableLong(value: Long?): JsonValue = value?.toJsonValue() ?: JsonValue.JsonNull

    private val ASSET_ONLY_TABLES = listOf(
        "strategy_groups", "assets", "holdings", "quotes", "fx_rates", "dividends", "dividend_fetch_meta",
        "daily_nav_snapshots",
    )
}
