package io.portfoliomanager.android.data

import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.AssetMarket
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.DividendFetchMeta
import io.portfoliomanager.android.domain.DividendFetchStatus
import io.portfoliomanager.android.domain.DividendRecord
import io.portfoliomanager.android.domain.FinancialPeriod
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.IncomePeriod
import io.portfoliomanager.android.domain.LedgerBook
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.Pool
import io.portfoliomanager.android.domain.QuarterlyReport
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.domain.Snapshot
import io.portfoliomanager.android.domain.StrategyGroup
import io.portfoliomanager.android.domain.Subcategory
import io.portfoliomanager.android.domain.SyncMeta
import io.portfoliomanager.android.domain.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortfolioBackupCodecTest {
    private fun sampleAccounts() = listOf(
        Account(
            id = 1, uuid = "account-uuid-1", name = "现金", type = AccountType.CASH,
            currency = "CNY", initialBalance = 100.0, creditLimit = null, colorHex = "#607D8B",
            sortOrder = 0, archived = false, updatedAt = 1000L, deletedAt = null,
            cardTail = "0421",
            note = "虚构账户备注",
            dueDate = "2031-01-01",
        ),
        Account(
            id = 2, uuid = "account-uuid-2", name = "虚构卡", type = AccountType.CREDIT,
            currency = "USD", initialBalance = -5.0, creditLimit = 500.0, colorHex = "#E57373",
            sortOrder = 1, archived = true, updatedAt = 2000L, deletedAt = 3000L,
            cardTail = "8800",
            includeInAssets = false,
        ),
    )

    private fun sampleCategories() = listOf(
        Category(
            id = 1, uuid = "category-uuid-1", name = "虚构餐饮", txType = TxType.EXPENSE,
            iconKey = "restaurant", colorHex = "#E57373", sortOrder = 0, isPreset = true,
            updatedAt = 1000L, deletedAt = null,
            cardBgHex = "#FFF9EB",
        ),
        Category(
            id = 2, uuid = "category-uuid-2", name = "虚构工资", txType = TxType.INCOME,
            iconKey = "payments", colorHex = "#66BB6A", sortOrder = 1, isPreset = false,
            updatedAt = 2000L, deletedAt = 4000L,
            cardBgHex = "#ECFCF6",
        ),
    )

    private fun sampleTransactions() = listOf(
        LedgerTransaction(
            id = 1, uuid = "tx-uuid-1", txType = TxType.EXPENSE, accountId = 1, toAccountId = null,
            categoryId = 1, amount = 12.5, currency = "CNY", toAmount = null, toCurrency = null,
            date = "2026-03-01", timestampMillis = 1772323200000L, note = "虚构, \"备注\"\n换行",
            tags = listOf("虚构标签", "alpha"), linkedAssetKey = "MOCKUS", updatedAt = 1000L, deletedAt = null,
            subcategory = "午餐", bookId = 1L, accountAmount = 12.5,
        ),
        LedgerTransaction(
            id = 2, uuid = "tx-uuid-2", txType = TxType.TRANSFER, accountId = 1, toAccountId = 2,
            categoryId = null, amount = 20.0, currency = "CNY", toAmount = 3.5, toCurrency = "USD",
            date = "2026-03-02", timestampMillis = 1772409600000L, note = "虚构转账",
            tags = emptyList(), linkedAssetKey = null, updatedAt = 2000L, deletedAt = 5000L,
            subcategory = null,
        ),
    )

    private fun fullBundle(): PortfolioBackupBundle = PortfolioBackupBundle(
        strategyGroups = listOf(
            StrategyGroup.defaultGroup(),
            StrategyGroup(id = "growth", name = "虚构成长分组", icon = "chart", sortOrder = 1.0),
        ),
        assets = listOf(
            Asset(
                key = "MOCKUS", name = "虚构美股", ticker = "MOCKUS", market = AssetMarket.US,
                assetClass = "equity", pool = Pool.OVERSEAS, currency = "USD", source = "test",
                feeRate = 0.1, sortOrder = 2.0,
                strategyGroupId = "growth",
            ),
            Asset(
                key = "999001", name = "虚构境内基金", ticker = "999001.CN_FUND", market = AssetMarket.CN,
                assetClass = "fund", pool = Pool.DOMESTIC, currency = "CNY", source = "test",
                feeRate = null, sortOrder = null,
            ),
        ),
        holdings = listOf(
            Holding(assetKey = "MOCKUS", quantity = 3.0, costBasis = 180.0, currency = "USD", asOfDate = "2026-03-31"),
            Holding(assetKey = "999001", quantity = 10.0, costBasis = 100.0, currency = "CNY", asOfDate = "2026-03-31"),
        ),
        snapshots = listOf(
            Snapshot(date = "2026-03-01", totalValue = 300.0, domesticValue = 100.0, overseasValue = 200.0),
        ),
        incomePeriods = listOf(
            IncomePeriod(id = 7, period = FinancialPeriod.QUARTER, periodEnd = "2026-03-31", dividends = 2.5, realizedPnl = 4.0, source = "manual"),
            IncomePeriod(id = null, period = FinancialPeriod.HALF_YEAR, periodEnd = "2026-06-30", dividends = 0.0, realizedPnl = -1.0, source = null),
        ),
        quarterlyReports = listOf(
            QuarterlyReport(
                id = 9, periodEnd = "2026-03-31", marketValue = 310.0, totalCost = 280.0,
                interestDomestic = 1.0, interestOverseas = 2.0, dividendDomestic = 0.5, dividendOverseas = 0.0,
                capitalGainDomestic = 3.0, capitalGainOverseas = null, taxes = 0.25, source = "manual",
            ),
            QuarterlyReport(id = null, periodEnd = "2026-06-30"),
        ),
        fxRates = listOf(
            FxRate(currency = "USD", rateToCny = 7.2, asOfDate = "2026-03-31", source = "offline"),
            FxRate(currency = "HKD", rateToCny = 0.92, asOfDate = "2026-03-31", source = null),
        ),
        quotes = listOf(
            Quote(symbol = "MOCKUS", price = 70.0, currency = "USD", date = "2026-03-31", source = "test"),
            Quote(symbol = "999001", price = 11.5, currency = null, date = "2026-03-31", source = "test"),
        ),
        dividends = listOf(
            DividendRecord(assetKey = "MOCKUS", exDate = "2026-02-10", amount = 0.3, currency = "USD", source = "test"),
        ),
        dividendFetchMeta = listOf(
            DividendFetchMeta(assetKey = "MOCKUS", status = DividendFetchStatus.OK, source = "test", fetchedAt = "2026-03-31 10:00:00"),
            DividendFetchMeta(assetKey = "999001", status = DividendFetchStatus.UNAVAILABLE, source = null, fetchedAt = "2026-03-31 10:00:00"),
        ),
        ledgerExtension = LedgerExtension(
            ledgerSchemaVersion = 2,
            syncMeta = SyncMeta(
                deviceId = "device-uuid-fictional", lastSyncAt = 5000L, schemaVersion = 2,
                themeId = "sakura_teal", activeBookId = 1L,
            ),
            accounts = sampleAccounts(),
            categories = sampleCategories(),
            transactions = sampleTransactions(),
            books = listOf(
                LedgerBook(
                    id = 1L, uuid = LedgerBook.DEFAULT_UUID, name = LedgerBook.DEFAULT_NAME,
                    currency = "CNY", sortOrder = 0, updatedAt = 1000L,
                ),
            ),
            subcategories = listOf(
                Subcategory(
                    id = 1L, uuid = "subcategory-uuid-1", categoryId = 1L, name = "午餐",
                    sortOrder = 0, updatedAt = 1000L,
                ),
            ),
        ),
    )

    @Test
    fun fullRoundTripKeepsAllTablesAndLedgerExtension() {
        val original = fullBundle()
        val encoded = PortfolioBackupCodec.encode(original)
        val decoded = PortfolioBackupCodec.decode(encoded)
        assertEquals(original, decoded)
        assertEquals(12, decoded.schemaVersion)
        assertEquals(2, decoded.accountsSize())
        assertEquals(2, decoded.categoriesSize())
        assertEquals(2, decoded.transactionsSize())
        assertEquals(original.assets, decoded.assets)
        assertEquals(original.holdings, decoded.holdings)
        assertTrue(decoded.ledgerExtension!!.accounts[0].includeInAssets)
        assertEquals(false, decoded.ledgerExtension!!.accounts[1].includeInAssets)
        assertEquals("虚构账户备注", decoded.ledgerExtension!!.accounts[0].note)
        assertEquals("2031-01-01", decoded.ledgerExtension!!.accounts[0].dueDate)
        assertEquals("growth", decoded.assets[0].strategyGroupId)
        assertEquals(StrategyGroup.DEFAULT_ID, decoded.assets[1].strategyGroupId)
    }

    private fun PortfolioBackupBundle.accountsSize() = ledgerExtension!!.accounts.size
    private fun PortfolioBackupBundle.categoriesSize() = ledgerExtension!!.categories.size
    private fun PortfolioBackupBundle.transactionsSize() = ledgerExtension!!.transactions.size

    @Test
    fun encodeExportsElevenMacSchemaTablesAndTopLevelKeys() {
        val bundle = fullBundle().copy(ledgerExtension = null)
        val root = SimpleJson.parse(PortfolioBackupCodec.encode(bundle)).obj()!!
        assertEquals(
            setOf(
                "schema_version", "strategy_groups", "assets", "holdings", "snapshots", "income_periods",
                "quarterly_reports", "fx_rates", "quotes", "dividends", "dividend_fetch_meta",
                "daily_nav_snapshots",
            ),
            root.entries.keys,
        )
        assertEquals(12L, root.lng("schema_version"))
        assertNull(root.entries["ledger_extension"])
        assertEquals(
            setOf("key", "name", "ticker", "market", "asset_class", "pool", "currency", "source", "fee_rate", "sort_order", "strategy_group_id"),
            root.arr("assets")!!.items[0].obj()!!.entries.keys,
        )
        assertEquals(
            setOf("asset_key", "quantity", "cost_basis", "currency", "as_of_date"),
            root.arr("holdings")!!.items[0].obj()!!.entries.keys,
        )
        assertEquals(
            setOf("date", "total_value", "domestic_value", "overseas_value"),
            root.arr("snapshots")!!.items[0].obj()!!.entries.keys,
        )
        assertEquals(
            setOf("id", "period", "period_end", "dividends", "realized_pnl", "source"),
            root.arr("income_periods")!!.items[0].obj()!!.entries.keys,
        )
        assertEquals(
            setOf(
                "id", "period_end", "market_value", "total_cost", "interest_domestic",
                "interest_overseas", "dividend_domestic", "dividend_overseas",
                "capital_gain_domestic", "capital_gain_overseas", "taxes", "source",
            ),
            root.arr("quarterly_reports")!!.items[0].obj()!!.entries.keys,
        )
        assertEquals(
            setOf("currency", "rate_to_cny", "as_of_date", "source"),
            root.arr("fx_rates")!!.items[0].obj()!!.entries.keys,
        )
        assertEquals(
            setOf("asset_key", "price", "date", "currency", "source"),
            root.arr("quotes")!!.items[0].obj()!!.entries.keys,
        )
        assertEquals(
            setOf("asset_key", "ex_date", "amount", "currency", "source"),
            root.arr("dividends")!!.items[0].obj()!!.entries.keys,
        )
        assertEquals(
            setOf("asset_key", "status", "source", "fetched_at"),
            root.arr("dividend_fetch_meta")!!.items[0].obj()!!.entries.keys,
        )
    }

    @Test
    fun ledgerExtensionUsesSnakeCaseAndOnlyAppearsWhenPresent() {
        val root = SimpleJson.parse(PortfolioBackupCodec.encode(fullBundle())).obj()!!
        val extension = root.obj("ledger_extension")!!
        assertEquals(
            setOf(
                "ledger_schema_version", "sync_meta", "books", "subcategories",
                "accounts", "categories", "transactions",
            ),
            extension.entries.keys,
        )
        assertEquals(
            setOf("device_id", "last_sync_at", "schema_version", "theme_id", "ui_density", "active_book_id"),
            extension.obj("sync_meta")!!.entries.keys,
        )
        assertEquals("sakura_teal", extension.obj("sync_meta")!!.str("theme_id"))
        assertEquals(
            setOf(
                "id", "uuid", "name", "type", "currency", "initial_balance", "credit_limit",
                "color_hex", "sort_order", "archived", "updated_at", "deleted_at", "card_tail",
                "include_in_assets", "note", "due_date",
            ),
            extension.arr("accounts")!!.items[0].obj()!!.entries.keys,
        )
        assertEquals(
            setOf(
                "id", "uuid", "name", "tx_type", "icon_key", "color_hex", "sort_order",
                "is_preset", "updated_at", "deleted_at", "card_bg_hex", "book_id", "book_uuid",
            ),
            extension.arr("categories")!!.items[0].obj()!!.entries.keys,
        )
        assertEquals(
            setOf(
                "id", "uuid", "tx_type", "account_id", "to_account_id", "category_id",
                "amount", "currency", "to_amount", "to_currency", "date", "timestamp_millis",
                "note", "tags", "linked_asset_key", "updated_at", "deleted_at",
                "subcategory", "book_id", "book_uuid", "account_amount",
            ),
            extension.arr("transactions")!!.items[0].obj()!!.entries.keys,
        )
    }

    @Test
    fun decodesPureMacBackupWithoutLedgerAndNormalizesMarketAndPool() {
        val macJson = """
            {
              "schema_version": 10,
              "assets": [
                {"key":"TESTHK.HK","name":"虚构港股","ticker":"TESTHK.HK","market":"HKEX","asset_class":"equity","pool":"cross","currency":"HKD","source":"legacy","fee_rate":0.1,"sort_order":1.5},
                {"key":"FUNDKEY","name":"虚构基金","ticker":"999001.CN_FUND","market":null,"asset_class":null,"pool":"overseas","currency":"USD","source":null,"fee_rate":null,"sort_order":null},
                {"key":"UNKNOWNKEY","name":"虚构未知","ticker":"???","market":"UNRECOGNIZED","asset_class":null,"pool":"domestic","currency":"cny","source":null,"fee_rate":null,"sort_order":null},
                {"key":"OLDUS","name":"虚构旧美股","ticker":"MOCKUS","market":"NASDAQ","asset_class":null,"pool":"domestic","currency":"USD","source":null,"fee_rate":null,"sort_order":null}
              ],
              "holdings": [{"asset_key":"TESTHK.HK","quantity":2.0,"cost_basis":30.0,"currency":"HKD","as_of_date":"2026-03-31"}],
              "dividends": [{"asset_key":"TESTHK.HK","ex_date":"2026-02-01","amount":0.2,"currency":"HKD","source":"mac"}]
            }
        """.trimIndent()
        val bundle = PortfolioBackupCodec.decode(macJson)
        assertEquals(10, bundle.schemaVersion)
        assertNull(bundle.ledgerExtension)
        assertEquals(1, bundle.holdings.size)
        assertEquals(1, bundle.dividends.size)
        assertTrue(bundle.snapshots.isEmpty())
        assertTrue(bundle.incomePeriods.isEmpty())
        assertTrue(bundle.quarterlyReports.isEmpty())
        assertTrue(bundle.fxRates.isEmpty())
        assertTrue(bundle.quotes.isEmpty())
        assertTrue(bundle.dividendFetchMeta.isEmpty() == false)
        assertEquals(DividendFetchStatus.OK, bundle.dividendFetchMeta.single().status)
        assertEquals("", bundle.dividendFetchMeta.single().fetchedAt)

        val hk = bundle.assets[0]
        assertEquals(AssetMarket.HK, hk.market)
        assertEquals(Pool.OVERSEAS, hk.pool)
        val fund = bundle.assets[1]
        assertEquals(AssetMarket.CN, fund.market)
        assertEquals(Pool.DOMESTIC, fund.pool)
        val unknown = bundle.assets[2]
        assertNull(unknown.market)
        assertEquals(Pool.DOMESTIC, unknown.pool)
        val oldUs = bundle.assets[3]
        assertEquals(AssetMarket.US, oldUs.market)
        assertEquals(Pool.OVERSEAS, oldUs.pool)
    }

    @Test
    fun missingStandardArraysDefaultToEmptyAndMalformedRootsThrow() {
        val minimal = PortfolioBackupCodec.decode("{\"schema_version\":10}")
        assertEquals(10, minimal.schemaVersion)
        assertTrue(minimal.assets.isEmpty())
        assertTrue(minimal.holdings.isEmpty())
        assertTrue(minimal.snapshots.isEmpty())
        assertTrue(minimal.incomePeriods.isEmpty())
        assertTrue(minimal.quarterlyReports.isEmpty())
        assertTrue(minimal.fxRates.isEmpty())
        assertTrue(minimal.quotes.isEmpty())
        assertTrue(minimal.dividends.isEmpty())
        assertTrue(minimal.dividendFetchMeta.isEmpty())
        assertNull(minimal.ledgerExtension)

        assertIllegalArgument { PortfolioBackupCodec.decode("[]") }
        assertIllegalArgument { PortfolioBackupCodec.decode("not json") }
        assertIllegalArgument { PortfolioBackupCodec.decode("{\"assets\":123}") }
        assertIllegalArgument { PortfolioBackupCodec.decode("{\"assets\":[1]}") }
        assertIllegalArgument { PortfolioBackupCodec.decode("{\"ledger_extension\":[]}") }
        assertIllegalArgument { PortfolioBackupCodec.decode("{\"assets\":[{\"name\":\"missing key\"}]}") }
    }

    @Test
    fun legacyLedgerJsonWithoutNewFieldsDecodesWithSafeDefaults() {
        val legacyJson = """
            {
              "schema_version": 10,
              "ledger_extension": {
                "ledger_schema_version": 1,
                "sync_meta": {"device_id":"虚构旧设备","last_sync_at":null,"schema_version":1,"total_monthly_budget":2500.0},
                "accounts": [
                  {"id":1,"uuid":"legacy-account","name":"虚构旧账户","type":"CASH","currency":"CNY","initial_balance":10.0,"credit_limit":null,"color_hex":"#607D8B","sort_order":0,"archived":false,"updated_at":1,"deleted_at":null}
                ],
                "categories": [
                  {"id":2,"uuid":"legacy-category","name":"虚构旧分类","tx_type":"EXPENSE","icon_key":"label","color_hex":"#E57373","sort_order":0,"is_preset":true,"updated_at":1,"deleted_at":null,"monthly_budget":600.0}
                ],
                "transactions": [
                  {"id":3,"uuid":"legacy-tx","tx_type":"EXPENSE","account_id":1,"to_account_id":null,"category_id":2,"amount":12.5,"currency":"CNY","to_amount":null,"to_currency":null,"date":"2026-03-01","timestamp_millis":1,"note":"旧版","tags":[],"linked_asset_key":null,"updated_at":1,"deleted_at":null,"exclude_from_budget":true}
                ]
              }
            }
        """.trimIndent()
        val extension = PortfolioBackupCodec.decode(legacyJson).ledgerExtension!!
        assertEquals("", extension.accounts.single().cardTail)
        assertTrue(extension.accounts.single().includeInAssets)
        assertEquals("", extension.accounts.single().note)
        assertEquals("", extension.accounts.single().dueDate)
        val category = extension.categories.single()
        assertEquals("#FFF9EB", category.cardBgHex)
        val tx = extension.transactions.single()
        assertNull(tx.subcategory)
        assertEquals(12.5, tx.amount, 1e-9)
        assertEquals("classic_yellow", extension.syncMeta.themeId)
        // v1 旧备份自动补全默认账本、归属与二级分类种子。
        assertEquals(2, extension.ledgerSchemaVersion)
        val defaultBook = extension.books.single()
        assertEquals(LedgerBook.DEFAULT_UUID, defaultBook.uuid)
        assertEquals("CNY", defaultBook.currency)
        assertEquals(defaultBook.id, extension.syncMeta.activeBookId)
        assertEquals(defaultBook.id, category.bookId)
        assertEquals(defaultBook.id, tx.bookId)
    }

    @Test
    fun v2BooksSubcategoriesAccountAmountAndActiveBookRoundTrip() {
        val original = fullBundle()
        val decoded = PortfolioBackupCodec.decode(PortfolioBackupCodec.encode(original))
        val extension = decoded.ledgerExtension!!
        assertEquals(original.ledgerExtension!!.books, extension.books)
        assertEquals(original.ledgerExtension!!.subcategories, extension.subcategories)
        assertEquals(1L, extension.syncMeta.activeBookId)
        val expense = extension.transactions.first { it.txType == TxType.EXPENSE }
        assertEquals(1L, expense.bookId)
        assertEquals(12.5, expense.accountAmount!!, 1e-9)
        assertNull(extension.transactions.first { it.txType == TxType.TRANSFER }.bookId)
        assertEquals(1L, extension.categories.first().bookId)
    }

    @Test
    fun legacyV1BackupSplitsForeignCurrencyIntoOwnBookAndPreservesSubcategory() {
        val legacy = LedgerExtension(
            ledgerSchemaVersion = 1,
            syncMeta = SyncMeta(deviceId = "legacy-device", schemaVersion = 1),
            accounts = listOf(
                Account(id = 1, uuid = "legacy-acc", name = "虚构账户", type = AccountType.CASH, currency = "CNY"),
            ),
            categories = listOf(
                Category(
                    id = 10, uuid = "legacy-cat", name = "餐饮", txType = TxType.EXPENSE,
                    iconKey = "restaurant", colorHex = "#FECC5A", sortOrder = 0,
                    isPreset = true, updatedAt = 10L,
                ),
            ),
            transactions = listOf(
                LedgerTransaction(
                    id = 20, uuid = "legacy-cny", txType = TxType.EXPENSE, accountId = 1,
                    categoryId = 10, amount = 20.0, currency = "CNY", date = "2026-03-01",
                    timestampMillis = 100L, subcategory = "早餐",
                ),
                LedgerTransaction(
                    id = 21, uuid = "legacy-hkd", txType = TxType.EXPENSE, accountId = 1,
                    categoryId = 10, amount = 30.0, currency = "HKD", date = "2026-03-02",
                    timestampMillis = 200L, subcategory = "境外餐",
                ),
                LedgerTransaction(
                    id = 22, uuid = "legacy-transfer", txType = TxType.TRANSFER, accountId = 1,
                    toAccountId = null, amount = 5.0, currency = "CNY", date = "2026-03-03",
                    timestampMillis = 300L,
                ),
            ),
        )
        val encoded = PortfolioBackupCodec.encode(
            PortfolioBackupBundle(ledgerExtension = legacy),
        )
        val decoded = PortfolioBackupCodec.decode(encoded).ledgerExtension!!
        assertEquals(2, decoded.ledgerSchemaVersion)
        val defaultBook = decoded.books.single { it.uuid == LedgerBook.DEFAULT_UUID }
        val hkdBook = decoded.books.single { it.uuid == "book-migrated-HKD" }
        assertEquals("港币账本", hkdBook.name)
        assertEquals("HKD", hkdBook.currency)
        assertEquals(defaultBook.id, decoded.syncMeta.activeBookId)
        assertEquals(defaultBook.id, decoded.categories.first { it.uuid == "legacy-cat" }.bookId)
        val hkdCategory = decoded.categories.single { it.bookId == hkdBook.id && it.name == "餐饮" }
        assertTrue(hkdCategory.id != 10L)
        val cnyTx = decoded.transactions.single { it.uuid == "legacy-cny" }
        val hkdTx = decoded.transactions.single { it.uuid == "legacy-hkd" }
        assertEquals(defaultBook.id, cnyTx.bookId)
        assertEquals(hkdBook.id, hkdTx.bookId)
        assertEquals(hkdCategory.id, hkdTx.categoryId)
        assertNull(decoded.transactions.single { it.uuid == "legacy-transfer" }.bookId)
        val defaultSubs = decoded.subcategories.filter { it.categoryId == 10L }.map { it.name }
        assertTrue("早餐" in defaultSubs)
        assertTrue("境外餐" in defaultSubs)
        assertTrue("午餐" in defaultSubs)
        val hkdSubs = decoded.subcategories.filter { it.categoryId == hkdCategory.id }.map { it.name }
        assertTrue("境外餐" in hkdSubs)
    }

    @Test
    fun invalidAccountAmountInBackupDecodesToNull() {
        val json = """
            {
              "schema_version": 12,
              "ledger_extension": {
                "ledger_schema_version": 2,
                "sync_meta": {"device_id":"虚构设备","schema_version":2,"active_book_id":1},
                "books": [
                  {"id":1,"uuid":"book-default-cny","name":"日常账本","currency":"CNY","sort_order":0,"updated_at":1,"deleted_at":null}
                ],
                "categories": [],
                "transactions": [
                  {"id":1,"uuid":"tx-zero","tx_type":"EXPENSE","account_id":1,"amount":10.0,"currency":"CNY","date":"2026-03-01","account_amount":0.0},
                  {"id":2,"uuid":"tx-negative","tx_type":"EXPENSE","account_id":1,"amount":10.0,"currency":"CNY","date":"2026-03-02","account_amount":-5.5},
                  {"id":3,"uuid":"tx-valid","tx_type":"EXPENSE","account_id":1,"amount":10.0,"currency":"CNY","date":"2026-03-03","account_amount":7.25}
                ]
              }
            }
        """.trimIndent()
        val extension = PortfolioBackupCodec.decode(json).ledgerExtension!!
        assertNull(extension.transactions.single { it.uuid == "tx-zero" }.accountAmount)
        assertNull(extension.transactions.single { it.uuid == "tx-negative" }.accountAmount)
        assertEquals(7.25, extension.transactions.single { it.uuid == "tx-valid" }.accountAmount!!, 1e-9)
    }

    private fun assertIllegalArgument(block: () -> Unit) {
        try {
            block()
            throw AssertionError("expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.isNotBlank())
        }
    }
}
