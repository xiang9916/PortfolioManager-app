package io.portfoliomanager.android.data

import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.AssetIdentity
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.DividendFetchMeta
import io.portfoliomanager.android.domain.DividendFetchStatus
import io.portfoliomanager.android.domain.DividendRecord
import io.portfoliomanager.android.domain.FinancialPeriod
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.IncomePeriod
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.QuarterlyReport
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.domain.Snapshot
import io.portfoliomanager.android.domain.SyncMeta
import io.portfoliomanager.android.domain.TxType
import java.util.Locale

data class LedgerExtension(
    val ledgerSchemaVersion: Int = 1,
    val syncMeta: SyncMeta = SyncMeta(deviceId = ""),
    val accounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val transactions: List<LedgerTransaction> = emptyList(),
)

data class PortfolioBackupBundle(
    val schemaVersion: Int = 10,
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
)

/**
 * Schema v10 backup codec. The nine portfolio tables mirror macOS BackupManager.exportJSON
 * column-for-column; the Android-only ledger tables live under ledger_extension.
 */
object PortfolioBackupCodec {
    const val SCHEMA_VERSION: Int = 10

    fun encode(bundle: PortfolioBackupBundle): String {
        val root = LinkedHashMap<String, JsonValue>()
        root["schema_version"] = bundle.schemaVersion.toJsonValue()
        root["assets"] = JsonValue.JsonArray(bundle.assets.map(::encodeAsset))
        root["holdings"] = JsonValue.JsonArray(bundle.holdings.map(::encodeHolding))
        root["snapshots"] = JsonValue.JsonArray(bundle.snapshots.map(::encodeSnapshot))
        root["income_periods"] = JsonValue.JsonArray(bundle.incomePeriods.map(::encodeIncomePeriod))
        root["quarterly_reports"] = JsonValue.JsonArray(bundle.quarterlyReports.map(::encodeQuarterlyReport))
        root["fx_rates"] = JsonValue.JsonArray(bundle.fxRates.map(::encodeFxRate))
        root["quotes"] = JsonValue.JsonArray(bundle.quotes.map(::encodeQuote))
        root["dividends"] = JsonValue.JsonArray(bundle.dividends.map(::encodeDividend))
        root["dividend_fetch_meta"] = JsonValue.JsonArray(bundle.dividendFetchMeta.map(::encodeDividendMeta))
        bundle.ledgerExtension?.let { root["ledger_extension"] = encodeLedgerExtension(it) }
        return SimpleJson.stringify(JsonValue.JsonObject(root))
    }

    fun decode(jsonText: String): PortfolioBackupBundle {
        val root = SimpleJson.parse(jsonText) as? JsonValue.JsonObject
            ?: throw IllegalArgumentException("Backup JSON root must be an object")
        val schemaVersion = root.lng("schema_version")?.toInt() ?: SCHEMA_VERSION
        val assets = rows(root, "assets").mapIndexed { index, row -> decodeAsset(row, index) }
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
        )
    }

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

    private fun encodeLedgerExtension(extension: LedgerExtension): JsonValue = JsonValue.JsonObject(linkedMapOf(
        "ledger_schema_version" to extension.ledgerSchemaVersion.toJsonValue(),
        "sync_meta" to JsonValue.JsonObject(linkedMapOf(
            "device_id" to extension.syncMeta.deviceId.toJsonValue(),
            "last_sync_at" to nullableLong(extension.syncMeta.lastSyncAt),
            "schema_version" to extension.syncMeta.schemaVersion.toJsonValue(),
            "theme_id" to extension.syncMeta.themeId.toJsonValue(),
        )),
        "accounts" to JsonValue.JsonArray(extension.accounts.map(::encodeAccount)),
        "categories" to JsonValue.JsonArray(extension.categories.map(::encodeCategory)),
        "transactions" to JsonValue.JsonArray(extension.transactions.map(::encodeTransaction)),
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
    ))

    private fun encodeCategory(category: Category): JsonValue = JsonValue.JsonObject(linkedMapOf(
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
    ))

    private fun encodeTransaction(tx: LedgerTransaction): JsonValue = JsonValue.JsonObject(linkedMapOf(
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
        )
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
        )
        return LedgerExtension(
            ledgerSchemaVersion = ledgerVersion,
            syncMeta = syncMeta,
            accounts = rows(obj, "accounts").mapIndexed { index, row -> decodeAccount(row, index) },
            categories = rows(obj, "categories").mapIndexed { index, row -> decodeCategory(row, index) },
            transactions = rows(obj, "transactions").mapIndexed { index, row -> decodeTransaction(row, index) },
        )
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
        )
    }

    private fun decodeCategory(row: JsonValue.JsonObject, index: Int): Category {
        val context = "ledger_extension.categories[$index]"
        val rawType = requiredString(row, "tx_type", context)
        val txType = parseTxType(rawType, context)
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
        )
    }

    private fun decodeTransaction(row: JsonValue.JsonObject, index: Int): LedgerTransaction {
        val context = "ledger_extension.transactions[$index]"
        val rawType = requiredString(row, "tx_type", context)
        return LedgerTransaction(
            id = requiredLong(row, "id", context),
            uuid = requiredString(row, "uuid", context),
            txType = parseTxType(rawType, context),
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
}
