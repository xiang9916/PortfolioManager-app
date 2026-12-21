package io.portfoliomanager.android.data

import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.AssetMarket
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.Pool
import io.portfoliomanager.android.domain.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset
import java.time.LocalDateTime
import java.time.ZoneId

class CsvCodecTest {
    private val accounts = mapOf(
        1L to Account(1, "account-uuid-1", "现金", AccountType.CASH, "CNY", 0.0),
        2L to Account(2, "account-uuid-2", "虚构卡", AccountType.DEBIT, "CNY", 0.0),
    )
    private val categories = mapOf(
        1L to Category(1, "category-uuid-1", "虚构餐饮", TxType.EXPENSE, "restaurant", "#E57373", 0, true, 1L),
        2L to Category(2, "category-uuid-2", "虚构工资", TxType.INCOME, "payments", "#66BB6A", 1, true, 1L),
    )

    private fun sampleTransactions(): List<LedgerTransaction> = listOf(
        LedgerTransaction(
            id = 1, uuid = "tx-uuid-1", txType = TxType.EXPENSE, accountId = 1, toAccountId = null,
            categoryId = 1, amount = 12.5, currency = "CNY", toAmount = null, toCurrency = null,
            date = "2026-03-01", timestampMillis = 1772323200000L,
            note = "虚构, \"带引号\"\n第二行", tags = listOf("虚构标签", "alpha"),
            linkedAssetKey = "MOCKUS", updatedAt = 1000L, deletedAt = null,
            subcategory = "午餐",
        ),
        LedgerTransaction(
            id = 2, uuid = "tx-uuid-2", txType = TxType.TRANSFER, accountId = 1, toAccountId = 2,
            categoryId = null, amount = 20.0, currency = "CNY", toAmount = 3.5, toCurrency = "USD",
            date = "2026-03-02", timestampMillis = 1772409600000L, note = "虚构转账",
            tags = emptyList(), linkedAssetKey = null, updatedAt = 2000L, deletedAt = null,
        ),
    )

    @Test
    fun exportTransactionsAddsBomEscapesRfc4180AndRoundTrips() {
        val csv = exportTransactionsCsv(sampleTransactions(), accounts, categories)
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(
            csv.startsWith(
                "\uFEFF日期,类型,分类,账户,转入账户,金额,币种,转入金额,转入币种,关联证券,标签,备注,UUID,二级子分类\r\n",
            ),
        )
        assertFalse(csv.contains("不计预算"))
        assertTrue(csv.contains("\"虚构, \"\"带引号\"\"\n第二行\""))
        assertTrue(csv.contains(",虚构餐饮,现金,,12.5,CNY,,,MOCKUS,虚构标签;alpha,"))

        val preview = parseTransactionsCsv(csv)
        assertEquals(CsvFormat.CARD_LEDGER, preview.format)
        assertEquals(0, preview.skippedCount)
        assertTrue(preview.warnings.isEmpty())
        assertEquals(2, preview.rows.size)
        val first = preview.rows[0]
        assertEquals("2026-03-01", first.date)
        assertEquals(TxType.EXPENSE, first.txType)
        assertEquals("虚构餐饮", first.categoryName)
        assertEquals("现金", first.accountName)
        assertNull(first.toAccountName)
        assertEquals(12.5, first.amount, 0.0)
        assertEquals("CNY", first.currency)
        assertNull(first.toAmount)
        assertNull(first.toCurrency)
        assertEquals("MOCKUS", first.linkedAssetKey)
        assertEquals(listOf("虚构标签", "alpha"), first.tags)
        assertEquals("虚构, \"带引号\"\n第二行", first.note)
        assertEquals("tx-uuid-1", first.uuid)
        assertEquals("午餐", first.subcategory)
        val expectedMidnight = LocalDateTime.of(2026, 3, 1, 0, 0)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(expectedMidnight, first.timestampMillis)

        val second = preview.rows[1]
        assertEquals(TxType.TRANSFER, second.txType)
        assertEquals("虚构卡", second.toAccountName)
        assertEquals(3.5, second.toAmount!!, 0.0)
        assertEquals("USD", second.toCurrency)
        assertEquals("tx-uuid-2", second.uuid)
        assertEquals("虚构转账", second.note)
        assertEquals(emptyList<String>(), second.tags)
        assertNull(second.subcategory)
    }

    @Test
    fun legacyCsvWithExcludedBudgetColumnStillImportsAndIgnoresThatColumn() {
        val csv = listOf(
            "日期,类型,分类,账户,金额,币种,标签,备注,UUID,二级子分类,不计预算",
            "2026-03-09,支出,虚构餐饮,现金,18.5,CNY,虚构标签,虚构旧列,legacy-csv-1,午餐,1",
            "2026-03-10,收入,虚构工资,现金,200.0,CNY,,虚构旧列二,legacy-csv-2,,0",
        ).joinToString("\r\n")
        val preview = parseTransactionsCsv(csv)
        assertEquals(CsvFormat.CARD_LEDGER, preview.format)
        assertEquals(2, preview.rows.size)
        assertEquals(0, preview.skippedCount)
        val first = preview.rows[0]
        assertEquals("2026-03-09", first.date)
        assertEquals(TxType.EXPENSE, first.txType)
        assertEquals(18.5, first.amount, 0.0)
        assertEquals("虚构旧列", first.note)
        assertEquals("legacy-csv-1", first.uuid)
        assertEquals("午餐", first.subcategory)
        val second = preview.rows[1]
        assertEquals(TxType.INCOME, second.txType)
        assertEquals(200.0, second.amount, 0.0)
    }

    @Test
    fun wechatPayCsvSkipsMetadataNonCountedRowsAndStripsCurrencySymbols() {
        val csv = listOf(
            "微信支付账单明细",
            "微信昵称：虚构用户",
            "----------------------微信支付账单明细列表--------------------",
            "交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注",
            "2026-03-01 09:30:00,商户消费,虚构商户,\"虚构商品, 大份\",支出,¥12.50,零钱,支付成功,WX-TX-001,WX-M-001,/",
            "2026-03-02 10:00:00,转账,虚构好友,/,收入,￥88.00,零钱,已收款,WX-TX-002,/,/",
            "2026-03-03 11:00:00,零钱提现,虚构银行,/,不计收支,¥50.00,零钱,已到账,WX-TX-003,/,/",
            "2026-03-04 12:00:00,商户消费,虚构退款商户,虚构退款商品,支出,¥20.00,零钱,已全额退款,WX-TX-004,/,/",
        ).joinToString("\r\n")
        val preview = parseTransactionsCsv(csv)
        assertEquals(CsvFormat.WECHAT_PAY, preview.format)
        assertEquals(2, preview.rows.size)
        assertEquals(2, preview.skippedCount)
        assertEquals(2, preview.warnings.size)
        val first = preview.rows[0]
        assertEquals("2026-03-01", first.date)
        val expectedMillis = LocalDateTime.of(2026, 3, 1, 9, 30)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(expectedMillis, first.timestampMillis)
        assertEquals(TxType.EXPENSE, first.txType)
        assertEquals("商户消费", first.categoryName)
        assertEquals("", first.accountName)
        assertEquals(12.5, first.amount, 0.0)
        assertEquals("CNY", first.currency)
        assertEquals("虚构商户 虚构商品, 大份", first.note)
        assertEquals("WX-TX-001", first.uuid)
        val second = preview.rows[1]
        assertEquals(TxType.INCOME, second.txType)
        assertEquals(88.0, second.amount, 0.0)
        assertEquals("虚构好友", second.note)
    }

    @Test
    fun alipayCsvDecodesGbkBytesAndSkipsNonCountedOrClosedRows() {
        val original = listOf(
            "支付宝交易记录明细查询",
            "账号：[虚构账号]",
            "起始日期：[2026-03-01] 终止日期：[2026-03-31]",
            "---------------------------------交易记录明细列表------------------------------------",
            "交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注",
            "2026-03-05 08:15:00,虚构分类,虚构商家,虚构账号,虚构商品说明,支出,￥23.40,虚构付款方式,交易成功,ALI-TX-001,ALI-M-001,/",
            "2026-03-06 09:15:00,虚构分类,虚构商家二,虚构账号二,虚构商品二,收入,￥66.00,余额,交易成功,ALI-TX-002,/,/",
            "2026-03-07 10:15:00,虚构分类,虚构商家三,虚构账号三,虚构商品三,不计收支,￥10.00,余额,交易成功,ALI-TX-003,/,/",
            "2026-03-08 11:15:00,虚构分类,虚构商家四,虚构账号四,虚构商品四,支出,￥15.00,余额,交易关闭,ALI-TX-004,/,/",
        ).joinToString("\r\n")
        val gbkBytes = original.toByteArray(Charset.forName("GBK"))
        val decoded = decodeCsvBytes(gbkBytes)
        assertEquals(original, decoded)
        val preview = parseTransactionsCsv(decoded)
        assertEquals(CsvFormat.ALIPAY, preview.format)
        assertEquals(2, preview.rows.size)
        assertEquals(2, preview.skippedCount)
        assertEquals(2, preview.warnings.size)
        val first = preview.rows[0]
        assertEquals("2026-03-05", first.date)
        assertEquals(TxType.EXPENSE, first.txType)
        assertEquals("虚构分类", first.categoryName)
        assertEquals("虚构商家 虚构商品说明", first.note)
        assertEquals(23.4, first.amount, 0.0)
        assertEquals("CNY", first.currency)
        assertEquals("ALI-TX-001", first.uuid)
        assertEquals(TxType.INCOME, preview.rows[1].txType)
        assertEquals(66.0, preview.rows[1].amount, 0.0)
        assertEquals("虚构商家二 虚构商品二", preview.rows[1].note)
    }

    @Test
    fun genericCsvSupportsHeaderAliasesDefaultCurrencyAndInvalidRowSkip() {
        val csv = listOf(
            "日期,类型,分类,金额,币种,备注",
            "2026-04-01,支出,虚构分类,45.6,,虚构备注",
            "2026/04/02,收入,虚构工资,1234.5,CNY,虚构收入",
            "2026-04-03,支出,虚构分类,坏金额,CNY,虚构坏行",
        ).joinToString("\n")
        val preview = parseTransactionsCsv(csv)
        assertEquals(CsvFormat.GENERIC, preview.format)
        assertEquals(2, preview.rows.size)
        assertEquals(1, preview.skippedCount)
        assertEquals(1, preview.warnings.size)
        val first = preview.rows[0]
        assertEquals("2026-04-01", first.date)
        assertEquals(TxType.EXPENSE, first.txType)
        assertEquals("虚构分类", first.categoryName)
        assertEquals(45.6, first.amount, 0.0)
        assertEquals("CNY", first.currency)
        assertEquals("虚构备注", first.note)
        assertEquals("", first.accountName)
        val second = preview.rows[1]
        assertEquals("2026-04-02", second.date)
        assertEquals(TxType.INCOME, second.txType)
        assertEquals(1234.5, second.amount, 0.0)
        assertEquals("虚构收入", second.note)
    }

    @Test
    fun utf8BomDecodeAndGenericDateTimeColumnVariants() {
        val original = "\uFEFF日期/时间,类型/收支,分类,金额,币种,备注\r\n2026-05-01 13:45:00,EXPENSE,虚构分类,9.9,CNY,虚构说明\r\n"
        val decoded = decodeCsvBytes(original.toByteArray(Charsets.UTF_8))
        assertFalse(decoded.startsWith("\uFEFF"))
        assertEquals(original.removePrefix("\uFEFF"), decoded)
        val preview = parseTransactionsCsv(decoded)
        assertEquals(CsvFormat.GENERIC, preview.format)
        assertEquals(1, preview.rows.size)
        assertEquals("2026-05-01", preview.rows[0].date)
        assertEquals(TxType.EXPENSE, preview.rows[0].txType)
        assertEquals(9.9, preview.rows[0].amount, 0.0)
        val expected = LocalDateTime.of(2026, 5, 1, 13, 45)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(expected, preview.rows[0].timestampMillis)
    }

    @Test
    fun exportHoldingsCsvAddsBomQuotesNamesAndPrintsAllValuationColumns() {
        val asset = Asset(
            key = "MOCKUS", name = "虚构, \"美股\"", ticker = "MOCKUS", market = AssetMarket.US,
            assetClass = "equity", pool = Pool.OVERSEAS, currency = "USD", source = "test",
        )
        val valuation = HoldingValuation(
            assetKey = "MOCKUS", quantity = 3.0, costBasis = 180.0, currency = "USD",
            latestPrice = 70.0, latestPriceDate = "2026-03-31", marketValueLocal = 210.0,
            marketValueCny = 1512.0, unrealizedPnlCny = 216.0,
        )
        val csv = exportHoldingsCsv(listOf(valuation), mapOf("MOCKUS" to asset))
        assertTrue(csv.startsWith("\uFEFF"))
        val lines = csv.removePrefix("\uFEFF").split("\r\n")
        assertEquals(2, lines.size)
        assertEquals(
            "代码,名称,市场,资金池,币种,持仓数量,总成本,最新价,市值(原币),市值(折CNY),未实现利得(折CNY),更新日期",
            lines[0],
        )
        val expectedFields = listOf(
            "MOCKUS", "\"虚构, \"\"美股\"\"\"", "US", "overseas", "USD",
            "3", "180", "70", "210", "1512", "216", "2026-03-31",
        )
        assertEquals(expectedFields.joinToString(","), lines[1])
        val unknown = HoldingValuation(
            assetKey = "UNKNOWNKEY", quantity = 1.0, costBasis = 5.0, currency = "CNY",
            marketValueLocal = 0.0, marketValueCny = 0.0, unrealizedPnlCny = -5.0, asOfDate = "2026-04-01",
        )
        val unknownCsv = exportHoldingsCsv(listOf(unknown), emptyMap())
        assertTrue(unknownCsv.endsWith("UNKNOWNKEY,UNKNOWNKEY,,,CNY,1,5,,0,0,-5,2026-04-01"))
    }
}
