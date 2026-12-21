package io.portfoliomanager.android.data

import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.domain.ValuationEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * BudgetXlsxCodec 的纯 JVM 单测。
 * 所有 .xlsx 都在内存中程序化生成，账户名、分类名、金额与日期均为 100% 虚构 fixture。
 */
class BudgetXlsxCodecTest {
    private val now = 1_780_000_000_000L

    // ---- programmatic fictional .xlsx builder ----

    private data class FormulaText(val text: String)
    private data class RichText(val parts: List<String>)

    private data class XlsxSheet(val name: String, val rows: List<Map<Int, Any?>>)

    private fun sheet(name: String, header: List<String>, rows: List<Map<String, Any?>>): XlsxSheet {
        val headerRow = header.mapIndexed { index, title -> index to title }.toMap()
        val dataRows = rows.map { row ->
            row.entries.associate { (key, value) ->
                val col = header.indexOf(key)
                require(col >= 0) { "测试 fixture 列 ${key} 不在 ${name} 表头中" }
                col to value
            }
        }
        return XlsxSheet(name, listOf(headerRow) + dataRows)
    }

    private fun manifestSheet(): XlsxSheet = XlsxSheet(
        "_Manifest",
        listOf(
            mapOf(0 to "key", 1 to "value"),
            mapOf(0 to "format_id", 1 to "com.budget.portable-xlsx"),
            mapOf(0 to "base_currency", 1 to "CNY"),
        ),
    )

    private fun columnLetters(index: Int): String {
        var n = index + 1
        val chars = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            chars.insert(0, 'A' + rem)
            n = (n - 1) / 26
        }
        return chars.toString()
    }

    private fun xmlEscape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun cellXml(
        ref: String,
        value: Any,
        useSharedStrings: Boolean,
        sharedIndex: (String) -> Int,
    ): String = when (value) {
        is Boolean -> "<c r=\"$ref\" t=\"b\"><v>${if (value) 1 else 0}</v></c>"
        is Number -> "<c r=\"$ref\" t=\"n\"><v>$value</v></c>"
        is FormulaText -> "<c r=\"$ref\" t=\"str\"><f>\"虚构公式\"</f><v>${xmlEscape(value.text)}</v></c>"
        is RichText -> {
            val inner = value.parts.joinToString("") { "<r><t>${xmlEscape(it)}</t></r>" }
            if (useSharedStrings) {
                "<c r=\"$ref\" t=\"s\"><v>${sharedIndex(inner)}</v></c>"
            } else {
                "<c r=\"$ref\" t=\"inlineStr\"><is>$inner</is></c>"
            }
        }
        is String -> {
            if (useSharedStrings) {
                "<c r=\"$ref\" t=\"s\"><v>${sharedIndex("<t>${xmlEscape(value)}</t>")}</v></c>"
            } else {
                "<c r=\"$ref\" t=\"inlineStr\"><is><t>${xmlEscape(value)}</t></is></c>"
            }
        }
        else -> error("不支持的测试单元格：${value::class.java.name}")
    }

    private fun buildXlsx(sheets: List<XlsxSheet>, useSharedStrings: Boolean = false): ByteArray {
        val sharedEntries = ArrayList<String>()
        val sharedIndexByEntry = LinkedHashMap<String, Int>()
        fun sharedIndex(entry: String): Int = sharedIndexByEntry.getOrPut(entry) {
            val index = sharedEntries.size
            sharedEntries += entry
            index
        }
        val worksheetXml = sheets.map { sheet ->
            val body = StringBuilder()
            sheet.rows.forEachIndexed { rowIndex, cells ->
                body.append("<row r=\"${rowIndex + 1}\">")
                for ((colIndex, value) in cells.toSortedMap()) {
                    if (value == null) continue
                    val ref = columnLetters(colIndex) + (rowIndex + 1).toString()
                    body.append(cellXml(ref, value, useSharedStrings, ::sharedIndex))
                }
                body.append("</row>")
            }
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
                "<sheetData>$body</sheetData></worksheet>"
        }
        val workbook = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            append("<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" ")
            append("xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>")
            sheets.forEachIndexed { index, sheet ->
                append("<sheet name=\"${xmlEscape(sheet.name)}\" sheetId=\"${index + 1}\" r:id=\"rId${index + 1}\"/>")
            }
            append("</sheets></workbook>")
        }
        val rels = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
            sheets.forEachIndexed { index, _ ->
                append("<Relationship Id=\"rId${index + 1}\" ")
                append("Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" ")
                append("Target=\"worksheets/sheet${index + 1}.xml\"/>")
            }
            if (useSharedStrings) {
                append("<Relationship Id=\"rId${sheets.size + 1}\" ")
                append("Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings\" ")
                append("Target=\"sharedStrings.xml\"/>")
            }
            append("</Relationships>")
        }
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("xl/workbook.xml", workbook)
            put("xl/_rels/workbook.xml.rels", rels)
            if (useSharedStrings) {
                val sst = StringBuilder()
                sst.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                sst.append("<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" ")
                sst.append("count=\"${sharedEntries.size}\" uniqueCount=\"${sharedEntries.size}\">")
                sharedEntries.forEach { sst.append("<si>$it</si>") }
                sst.append("</sst>")
                put("xl/sharedStrings.xml", sst.toString())
            }
            worksheetXml.forEachIndexed { index, xml ->
                put("xl/worksheets/sheet${index + 1}.xml", xml)
            }
        }
        return output.toByteArray()
    }

    // ---- main comprehensive fictional workbook (inlineStr only, no sharedStrings.xml) ----

    private fun mainWorkbookSheets(): List<XlsxSheet> {
        val accountHeader = listOf(
            "source_uid", "name", "bank_name", "currency", "account_type", "credit_limit",
            "liability", "in_assets", "card_id", "color_hex", "sort_order",
            "modified_at_utc", "created_at_utc", "status",
        )
        val accountRows = listOf(
            mapOf(
                "source_uid" to "acc-cash", "name" to "虚构现金", "currency" to "cny",
                "account_type" to "1", "credit_limit" to "500.00", "in_assets" to true,
                "color_hex" to "#5aa2f8", "sort_order" to "0",
                "modified_at_utc" to "2026-01-01T00:00:00Z",
                "created_at_utc" to "2025-12-01T00:00:00Z", "status" to "0",
            ),
            mapOf(
                "source_uid" to "acc-bankonly", "name" to "", "bank_name" to "虚构银行",
                "currency" to "", "account_type" to "1", "credit_limit" to "-20.5",
                "in_assets" to false, "card_id" to "1234567890123456",
                "color_hex" to "not-a-color",
                "created_at_utc" to "2026-01-01T12:00:00Z", "status" to "0",
            ),
            mapOf(
                "source_uid" to "acc-credit", "name" to "虚构信用卡", "bank_name" to "虚构银行",
                "currency" to "CNY", "account_type" to "0", "credit_limit" to "8000",
                "liability" to "1200.50", "in_assets" to true, "card_id" to "6222000011112222",
                "color_hex" to "#e57373", "sort_order" to "2",
                "modified_at_utc" to "2026-01-02T00:00:00Z", "status" to "0",
            ),
            mapOf(
                "source_uid" to "acc-wallet", "name" to "虚构电子钱包", "bank_name" to "虚构支付宝钱包",
                "currency" to "CNY", "account_type" to "1", "credit_limit" to "100",
                "in_assets" to true, "card_id" to "short", "color_hex" to "#38bdf8", "sort_order" to "3",
                "created_at_utc" to "2026-01-02T12:00:00Z", "status" to "0",
            ),
            mapOf(
                "source_uid" to "acc-broker", "name" to "虚构证券账户", "bank_name" to "虚构券商",
                "currency" to "USD", "account_type" to "1", "credit_limit" to "300",
                "in_assets" to true, "color_hex" to "#2cc990", "sort_order" to "4",
                "modified_at_utc" to "2026-01-04T00:00:00Z", "status" to "0",
            ),
            mapOf(
                "source_uid" to "acc-deleted", "name" to "虚构已删账户", "currency" to "CNY",
                "account_type" to "1", "credit_limit" to "999", "in_assets" to true,
                "card_id" to "oldcard", "color_hex" to "#94a3b8", "sort_order" to "5",
                "modified_at_utc" to "2026-01-03T00:00:00Z", "status" to "1",
            ),
        )

        val categoryHeader = listOf(
            "source_uid", "name", "is_income", "color_hex", "icon_name", "sort_order", "updated_at_utc", "status",
        )
        val categoryRows = listOf(
            mapOf(
                "source_uid" to "cat-food-a", "name" to "虚构餐饮", "is_income" to false,
                "color_hex" to "#f8c94d", "icon_name" to "fork.knife", "sort_order" to "0",
                "updated_at_utc" to "2026-01-01T00:00:00Z", "status" to "0",
            ),
            mapOf(
                "source_uid" to "cat-food-b", "name" to " 虚构餐饮 ", "is_income" to false,
                "color_hex" to "#e57373", "icon_name" to "restaurant", "sort_order" to "1",
                "updated_at_utc" to "2026-01-01T01:00:00Z", "status" to "0",
            ),
            mapOf(
                "source_uid" to "cat-salary", "name" to "虚构工资", "is_income" to true,
                "color_hex" to "#3bc9a7", "icon_name" to "banknote", "sort_order" to "2",
                "updated_at_utc" to "2026-01-01T02:00:00Z", "status" to "0",
            ),
            mapOf(
                "source_uid" to "cat-old-a", "name" to "虚构旧分类", "is_income" to false,
                "color_hex" to "#999999", "icon_name" to "doc.text", "sort_order" to "3",
                "updated_at_utc" to "2026-02-01T00:00:00Z", "status" to "1",
            ),
            mapOf(
                "source_uid" to "cat-old-b", "name" to "虚构旧分类", "is_income" to false,
                "color_hex" to "#888888", "icon_name" to "doc.text", "sort_order" to "4",
                "updated_at_utc" to "2026-02-02T00:00:00Z", "status" to "1",
            ),
            mapOf(
                "source_uid" to "cat-transport-old", "name" to "虚构交通", "is_income" to false,
                "color_hex" to "#111111", "icon_name" to "car.fill", "sort_order" to "5",
                "updated_at_utc" to "2026-01-05T00:00:00Z", "status" to "1",
            ),
            mapOf(
                "source_uid" to "cat-transport-new", "name" to "虚构交通", "is_income" to false,
                "color_hex" to "#5aa2f8", "icon_name" to "car.fill", "sort_order" to "6",
                "updated_at_utc" to "2026-01-06T00:00:00Z", "status" to "0",
            ),
        )

        val ledgersSheet = XlsxSheet(
            "Ledgers",
            listOf(
                mapOf(0 to "ledger_name"),
                mapOf(0 to "虚构账本甲"),
                mapOf(0 to "虚构账本乙"),
            ),
        )

        val recordHeader = listOf(
            "source_uid", "日期", "时间", "occurred_at_utc", "original_amount", "金额",
            "original_currency", "货币", "record_type", "收支", "account_id", "account_name", "账户",
            "category_id", "category_name", "分类", "subcategory_name", "子分类", "标签", "note", "备注",
            "ledger_name", "status", "dependency_only", "modified_at_utc",
        )
        val recordRows = listOf(
            mapOf(
                "source_uid" to "rec-expense-1", "日期" to "2026-03-01",
                "occurred_at_utc" to "2026-03-01T02:00:00Z", "original_amount" to "50.00",
                "货币" to "cny", "record_type" to "", "收支" to "支出",
                "account_id" to "acc-cash", "category_id" to "cat-food-b",
                "subcategory_name" to "晚餐", "标签" to "虚构标签；聚餐", "note" to "虚构晚餐",
                "ledger_name" to "虚构账本甲", "status" to "0", "dependency_only" to false,
                "modified_at_utc" to "2026-03-01T02:00:00Z",
            ),
            mapOf(
                "source_uid" to "rec-income-1", "日期" to "2026-03-02",
                "occurred_at_utc" to "2026-03-02T03:00:00Z", "original_amount" to "500.00",
                "货币" to "CNY", "收支" to "收入", "account_id" to "acc-cash",
                "category_id" to "cat-salary", "note" to "虚构工资",
                "ledger_name" to "虚构账本甲", "status" to "0", "dependency_only" to false,
            ),
            mapOf(
                "source_uid" to "rec-neg-income", "日期" to "2026-03-03",
                "occurred_at_utc" to "2026-03-03T04:00:00Z", "original_amount" to "-20.00",
                "货币" to "CNY", "record_type" to "income", "account_id" to "acc-cash",
                "category_id" to "cat-salary", "note" to "虚构收入冲正",
                "ledger_name" to "虚构账本甲", "status" to "0",
            ),
            mapOf(
                "source_uid" to "rec-neg-expense", "日期" to "2026-03-04",
                "occurred_at_utc" to "2026-03-04T05:00:00Z", "original_amount" to "-15.00",
                "货币" to "CNY", "record_type" to "expense", "account_id" to "acc-cash",
                "category_id" to "cat-food-a", "note" to "虚构负数支出",
                "ledger_name" to "虚构账本甲", "status" to "0",
            ),
            mapOf(
                "source_uid" to "rec-refund", "日期" to "2026-03-05",
                "occurred_at_utc" to "2026-03-05T06:00:00Z", "original_amount" to "30.00",
                "货币" to "CNY", "收支" to "退款", "account_id" to "acc-credit",
                "category_id" to "cat-food-a", "标签" to "网购；虚构标签", "note" to "虚构退款",
                "ledger_name" to "虚构账本甲", "status" to "0",
            ),
            mapOf(
                "source_uid" to "rec-reimb", "日期" to "2026-03-06",
                "occurred_at_utc" to "2026-03-06T07:00:00Z", "original_amount" to "25.00",
                "货币" to "CNY", "record_type" to "reimbursement", "account_id" to "acc-cash",
                "category_id" to "cat-transport-new", "note" to "虚构报销",
                "ledger_name" to "虚构账本甲", "status" to "0",
            ),
            mapOf(
                "source_uid" to "rec-comma", "日期" to "2026-03-07", "时间" to "9:05",
                "金额" to "1,234.50", "收支" to "支出", "account_id" to "acc-wallet",
                "category_id" to "cat-transport-new", "note" to "虚构千分位金额",
                "ledger_name" to "虚构账本甲", "status" to "0",
            ),
            mapOf(
                "source_uid" to "rec-oldcat", "日期" to "2026-03-08",
                "occurred_at_utc" to "2026-03-08T08:00:00Z", "original_amount" to "15.00",
                "货币" to "CNY", "record_type" to "expense", "account_id" to "acc-credit",
                "category_id" to "cat-old-b", "note" to "虚构历史分类",
                "ledger_name" to "虚构账本甲", "status" to "0",
            ),
            mapOf(
                "source_uid" to "rec-orphan", "日期" to "2026-03-09",
                "occurred_at_utc" to "2026-03-09T09:00:00Z", "original_amount" to "7.50",
                "货币" to "CNY", "record_type" to "expense", "account_id" to "",
                "账户" to "不存在的虚构账户", "category_id" to "", "分类" to "虚构餐饮",
                "note" to "虚构孤儿账户", "ledger_name" to "虚构账本甲", "status" to "0",
            ),
            mapOf(
                "source_uid" to "rec-byname", "日期" to "2026-03-10",
                "occurred_at_utc" to "2026-03-10T10:00:00Z", "original_amount" to "12.00",
                "货币" to "CNY", "record_type" to "expense", "account_id" to "",
                "账户" to "虚构电子钱包", "category_id" to "", "分类" to "虚构餐饮",
                "note" to "虚构按账户名匹配", "ledger_name" to "虚构账本甲", "status" to "0",
            ),
            mapOf(
                "source_uid" to "rec-deleted", "日期" to "2026-03-11",
                "occurred_at_utc" to "2026-03-11T11:00:00Z", "original_amount" to "999.00",
                "货币" to "CNY", "record_type" to "expense", "account_id" to "acc-cash",
                "category_id" to "cat-food-a", "note" to "虚构已删记录", "status" to "1",
            ),
            mapOf(
                "source_uid" to "rec-dep", "日期" to "2026-03-11",
                "occurred_at_utc" to "2026-03-11T12:00:00Z", "original_amount" to "888.00",
                "货币" to "CNY", "record_type" to "expense", "account_id" to "acc-cash",
                "category_id" to "cat-food-a", "note" to "虚构依赖记录",
                "status" to "0", "dependency_only" to true,
            ),
        )

        val atxHeader = listOf(
            "source_uid", "occurred_at_utc", "date", "original_amount", "original_currency",
            "entry_type", "is_income", "is_repayment", "account_id", "account_name",
            "counterpart_entry_id", "note", "out_account_name", "in_account_name",
            "status", "dependency_only", "modified_at_utc",
        )
        val atxRows = listOf(
            mapOf(
                "source_uid" to "atx-xfer-in-1", "occurred_at_utc" to "2026-03-12T01:00:01Z",
                "original_amount" to "200.00", "original_currency" to "CNY", "entry_type" to "transfer",
                "is_income" to true, "is_repayment" to false, "account_id" to "acc-wallet",
                "counterpart_entry_id" to "atx-xfer-out-1", "status" to "0", "dependency_only" to false,
            ),
            mapOf(
                "source_uid" to "atx-xfer-out-1", "occurred_at_utc" to "2026-03-12T01:00:00Z",
                "original_amount" to "200.00", "original_currency" to "CNY", "entry_type" to "transfer",
                "is_income" to false, "is_repayment" to false, "account_id" to "acc-cash",
                "counterpart_entry_id" to "atx-xfer-in-1", "note" to "虚构同币种转账", "status" to "0",
            ),
            mapOf(
                "source_uid" to "atx-xfer-out-2", "occurred_at_utc" to "2026-03-13T02:00:00Z",
                "original_amount" to "100.00", "original_currency" to "CNY", "entry_type" to "transfer",
                "is_income" to false, "is_repayment" to true, "account_id" to "acc-cash",
                "counterpart_entry_id" to "atx-xfer-in-2", "note" to "虚构跨币种还款", "status" to "0",
            ),
            mapOf(
                "source_uid" to "atx-xfer-in-2", "occurred_at_utc" to "2026-03-13T02:00:05Z",
                "original_amount" to "14.00", "original_currency" to "USD", "entry_type" to "transfer",
                "is_income" to true, "is_repayment" to false, "account_id" to "acc-broker",
                "counterpart_entry_id" to "atx-xfer-out-2", "status" to "0",
            ),
            mapOf(
                "source_uid" to "atx-single-out", "occurred_at_utc" to "2026-03-14T03:00:00Z",
                "original_amount" to "40.00", "original_currency" to "CNY", "entry_type" to "transfer",
                "is_income" to false, "is_repayment" to false, "account_id" to "acc-cash",
                "in_account_name" to "虚构去向账户", "status" to "0",
            ),
            mapOf(
                "source_uid" to "atx-single-in", "occurred_at_utc" to "2026-03-15T04:00:00Z",
                "original_amount" to "60.00", "original_currency" to "CNY", "entry_type" to "transfer",
                "is_income" to true, "is_repayment" to true, "account_id" to "acc-wallet",
                "out_account_name" to "虚构来源账户", "status" to "0",
            ),
            mapOf(
                "source_uid" to "atx-single-note", "occurred_at_utc" to "2026-03-15T05:00:00Z",
                "original_amount" to "10.00", "original_currency" to "CNY", "entry_type" to "transfer",
                "is_income" to false, "is_repayment" to false, "account_id" to "acc-cash",
                "note" to "虚构原始转账备注", "status" to "0",
            ),
            mapOf(
                "source_uid" to "atx-single-missing", "occurred_at_utc" to "2026-03-16T01:00:00Z",
                "original_amount" to "50.00", "original_currency" to "CNY", "entry_type" to "transfer",
                "is_income" to false, "is_repayment" to false, "account_id" to "", "status" to "0",
            ),
            mapOf(
                "source_uid" to "atx-adj-in", "occurred_at_utc" to "2026-03-17T01:00:00Z",
                "original_amount" to "5.00", "original_currency" to "CNY",
                "entry_type" to "balance_adjustment", "is_income" to true,
                "account_id" to "acc-cash", "status" to "0",
            ),
            mapOf(
                "source_uid" to "atx-adj-out", "occurred_at_utc" to "2026-03-17T02:00:00Z",
                "original_amount" to "3.00", "original_currency" to "CNY",
                "entry_type" to "balance_adjustment", "is_income" to false,
                "account_id" to "acc-wallet", "note" to "虚构手动调整说明", "status" to "0",
            ),
            mapOf(
                "source_uid" to "atx-adj-missing", "occurred_at_utc" to "2026-03-17T03:00:00Z",
                "original_amount" to "1.00", "original_currency" to "CNY",
                "entry_type" to "balance_adjustment", "is_income" to false,
                "account_id" to "", "status" to "0",
            ),
            mapOf(
                "source_uid" to "atx-fee-pos", "occurred_at_utc" to "2026-03-18T01:00:00Z",
                "original_amount" to "2.50", "original_currency" to "CNY", "entry_type" to "fee",
                "is_income" to false, "account_id" to "acc-cash", "status" to "0",
            ),
            mapOf(
                "source_uid" to "atx-fee-neg", "occurred_at_utc" to "2026-03-18T02:00:00Z",
                "original_amount" to "-1.20", "original_currency" to "CNY", "entry_type" to "fee",
                "is_income" to false, "account_id" to "acc-cash", "note" to "虚构手续费冲正", "status" to "0",
            ),
            mapOf(
                "source_uid" to "atx-fee-missing", "occurred_at_utc" to "2026-03-18T03:00:00Z",
                "original_amount" to "0.50", "original_currency" to "CNY", "entry_type" to "fee",
                "is_income" to false, "account_id" to "", "status" to "0",
            ),
            mapOf(
                "source_uid" to "atx-deleted", "occurred_at_utc" to "2026-03-19T01:00:00Z",
                "original_amount" to "77.00", "original_currency" to "CNY", "entry_type" to "fee",
                "is_income" to false, "account_id" to "acc-cash", "status" to "1",
            ),
            mapOf(
                "source_uid" to "atx-dep", "occurred_at_utc" to "2026-03-19T02:00:00Z",
                "original_amount" to "66.00", "original_currency" to "CNY", "entry_type" to "fee",
                "is_income" to false, "account_id" to "acc-cash",
                "status" to "0", "dependency_only" to true,
            ),
        )

        val loansSheet = XlsxSheet(
            "Loans",
            listOf(
                mapOf(0 to "loan_id", 1 to "name", 2 to "principal"),
                mapOf(0 to "loan-fict-1", 1 to "虚构借贷一", 2 to "1000.00"),
                mapOf(0 to "loan-fict-2", 1 to "虚构借贷二", 2 to "2000.00"),
            ),
        )

        return listOf(
            manifestSheet(),
            sheet("Accounts", accountHeader, accountRows),
            sheet("Categories", categoryHeader, categoryRows),
            ledgersSheet,
            sheet("Records", recordHeader, recordRows),
            sheet("AccountTransactions", atxHeader, atxRows),
            loansSheet,
        )
    }

    @Test
    fun inlineStrWorkbookParsesAccountsCategoriesRecordsTransfersAndLoans() {
        val bytes = buildXlsx(mainWorkbookSheets(), useSharedStrings = false)
        // inlineStr-only: there must be no sharedStrings.xml entry in the ZIP.
        val zipNames = mutableSetOf<String>()
        java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                zipNames += entry.name
            }
        }
        assertFalse(zipNames.any { it.endsWith("sharedStrings.xml") })
        assertTrue(zipNames.contains("xl/worksheets/sheet1.xml"))

        val result = BudgetXlsxCodec.parse(bytes, now = now)

        // ---- Accounts ----
        assertEquals(6, result.accounts.size)
        val cash = result.accounts.single { it.uuid == "budget-acc:acc-cash" }
        assertEquals("虚构现金", cash.name)
        assertEquals(AccountType.CASH, cash.type)
        assertEquals("CNY", cash.currency)
        assertEquals(500.0, cash.initialBalance, 1e-9)
        assertNull(cash.creditLimit)
        assertTrue(cash.includeInAssets)
        assertEquals("#5AA2F8", cash.colorHex)
        assertEquals(0, cash.sortOrder)
        assertEquals(Instant.parse("2026-01-01T00:00:00Z").toEpochMilli(), cash.updatedAt)
        assertNull(cash.deletedAt)
        assertEquals("", cash.cardTail)

        val bankOnly = result.accounts.single { it.uuid == "budget-acc:acc-bankonly" }
        assertEquals("虚构银行", bankOnly.name)
        assertEquals(AccountType.DEBIT, bankOnly.type)
        assertEquals("CNY", bankOnly.currency)
        assertEquals(-20.5, bankOnly.initialBalance, 1e-9)
        assertNull(bankOnly.creditLimit)
        assertFalse(bankOnly.includeInAssets)
        assertEquals("3456", bankOnly.cardTail)
        assertEquals("#5553A6", bankOnly.colorHex)
        assertEquals(1, bankOnly.sortOrder)
        assertEquals(Instant.parse("2026-01-01T12:00:00Z").toEpochMilli(), bankOnly.updatedAt)
        assertNull(bankOnly.deletedAt)

        val credit = result.accounts.single { it.uuid == "budget-acc:acc-credit" }
        assertEquals("虚构信用卡", credit.name)
        assertEquals(AccountType.CREDIT, credit.type)
        assertEquals("CNY", credit.currency)
        assertEquals(-1200.5, credit.initialBalance, 1e-9)
        assertEquals(8000.0, credit.creditLimit!!, 1e-9)
        assertTrue(credit.includeInAssets)
        assertEquals("2222", credit.cardTail)
        assertEquals("#E57373", credit.colorHex)
        assertEquals(2, credit.sortOrder)
        assertNull(credit.deletedAt)

        val wallet = result.accounts.single { it.uuid == "budget-acc:acc-wallet" }
        assertEquals(AccountType.EWALLET, wallet.type)
        assertEquals(100.0, wallet.initialBalance, 1e-9)
        assertEquals("short", wallet.cardTail)
        assertEquals("#38BDF8", wallet.colorHex)
        assertEquals(Instant.parse("2026-01-02T12:00:00Z").toEpochMilli(), wallet.updatedAt)

        val broker = result.accounts.single { it.uuid == "budget-acc:acc-broker" }
        assertEquals(AccountType.BROKERAGE, broker.type)
        assertEquals("USD", broker.currency)
        assertEquals(300.0, broker.initialBalance, 1e-9)
        assertNull(broker.creditLimit)
        assertTrue(broker.includeInAssets)

        val deletedAccount = result.accounts.single { it.uuid == "budget-acc:acc-deleted" }
        assertEquals(Instant.parse("2026-01-03T00:00:00Z").toEpochMilli(), deletedAccount.deletedAt)
        assertEquals(deletedAccount.updatedAt, deletedAccount.deletedAt)

        // ---- Categories (dedupe across ledgers + soft-deleted kept) ----
        assertEquals(5, result.categories.size)
        assertNull(result.categories.firstOrNull { it.uuid == "budget-cat:cat-food-b" })
        val food = result.categories.single { it.uuid == "budget-cat:cat-food-a" }
        assertEquals("虚构餐饮", food.name)
        assertEquals(TxType.EXPENSE, food.txType)
        assertEquals("#F8C94D", food.colorHex)
        assertEquals(pastelFromHex("#F8C94D"), food.cardBgHex)
        assertEquals("restaurant", food.iconKey)
        assertNull(food.deletedAt)

        val salary = result.categories.single { it.uuid == "budget-cat:cat-salary" }
        assertEquals("虚构工资", salary.name)
        assertEquals(TxType.INCOME, salary.txType)
        assertEquals("#3BC9A7", salary.colorHex)
        assertEquals("payments", salary.iconKey)

        val oldCategory = result.categories.single { it.uuid == "budget-cat:cat-old-a" }
        assertEquals("虚构旧分类", oldCategory.name)
        assertEquals(TxType.EXPENSE, oldCategory.txType)
        assertEquals(Instant.parse("2026-02-01T00:00:00Z").toEpochMilli(), oldCategory.deletedAt)
        assertEquals("#999999", oldCategory.colorHex)
        assertEquals("receipt_long", oldCategory.iconKey)
        assertNull(result.categories.firstOrNull { it.uuid == "budget-cat:cat-old-b" })

        assertNull(result.categories.firstOrNull { it.uuid == "budget-cat:cat-transport-old" })
        val transport = result.categories.single { it.uuid == "budget-cat:cat-transport-new" }
        assertEquals("虚构交通", transport.name)
        assertEquals("#5AA2F8", transport.colorHex)
        assertEquals("directions_car", transport.iconKey)
        assertNull(transport.deletedAt)

        val feeCategory = result.categories.single { it.uuid == "budget-cat:fee" }
        assertEquals("手续费", feeCategory.name)
        assertEquals(TxType.EXPENSE, feeCategory.txType)
        assertEquals("label", feeCategory.iconKey)
        assertEquals("#5553A6", feeCategory.colorHex)
        assertEquals(pastelFromHex("#5553A6"), feeCategory.cardBgHex)
        assertNull(feeCategory.deletedAt)

        // ---- Records ----
        assertEquals(19, result.transactions.size)
        val byUuid = result.transactions.associateBy { it.uuid }
        assertEquals(19, byUuid.size)

        val expense = byUuid.getValue("budget-rec:rec-expense-1")
        assertEquals(BudgetXlsxTxKind.RECORD, expense.kind)
        assertEquals(TxType.EXPENSE, expense.txType)
        assertEquals(50.0, expense.amount, 1e-9)
        assertEquals("CNY", expense.currency)
        assertEquals("2026-03-01", expense.date)
        assertEquals(Instant.parse("2026-03-01T02:00:00Z").toEpochMilli(), expense.timestampMillis)
        assertEquals("budget-acc:acc-cash", expense.accountUuid)
        assertEquals("budget-cat:cat-food-a", expense.categoryUuid)
        assertEquals("晚餐", expense.subcategory)
        assertEquals(listOf("虚构标签", "聚餐", "虚构账本甲"), expense.tags)
        assertEquals("虚构晚餐", expense.note)

        val income = byUuid.getValue("budget-rec:rec-income-1")
        assertEquals(TxType.INCOME, income.txType)
        assertEquals(500.0, income.amount, 1e-9)
        assertEquals("budget-cat:cat-salary", income.categoryUuid)
        assertEquals(listOf("虚构账本甲"), income.tags)

        val negativeIncome = byUuid.getValue("budget-rec:rec-neg-income")
        assertEquals(TxType.INCOME, negativeIncome.txType)
        assertEquals(-20.0, negativeIncome.amount, 1e-9)

        val negativeExpense = byUuid.getValue("budget-rec:rec-neg-expense")
        assertEquals(TxType.EXPENSE, negativeExpense.txType)
        assertEquals(-15.0, negativeExpense.amount, 1e-9)

        val refund = byUuid.getValue("budget-rec:rec-refund")
        assertEquals(TxType.EXPENSE, refund.txType)
        assertEquals(-30.0, refund.amount, 1e-9)
        assertEquals(listOf("网购", "虚构标签", "虚构账本甲", "退款"), refund.tags)
        assertEquals("budget-acc:acc-credit", refund.accountUuid)

        val reimbursement = byUuid.getValue("budget-rec:rec-reimb")
        assertEquals(TxType.EXPENSE, reimbursement.txType)
        assertEquals(-25.0, reimbursement.amount, 1e-9)
        assertEquals(listOf("虚构账本甲", "报销"), reimbursement.tags)
        assertEquals("budget-cat:cat-transport-new", reimbursement.categoryUuid)

        val comma = byUuid.getValue("budget-rec:rec-comma")
        assertEquals(1234.5, comma.amount, 1e-9)
        assertEquals("CNY", comma.currency)
        assertEquals("2026-03-07", comma.date)
        assertEquals(
            LocalDateTime.of(2026, 3, 7, 9, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            comma.timestampMillis,
        )
        assertEquals("budget-acc:acc-wallet", comma.accountUuid)
        assertEquals("budget-cat:cat-transport-new", comma.categoryUuid)
        assertEquals(listOf("虚构账本甲"), comma.tags)
        assertEquals("虚构千分位金额", comma.note)

        val oldCategoryRecord = byUuid.getValue("budget-rec:rec-oldcat")
        assertEquals("budget-cat:cat-old-a", oldCategoryRecord.categoryUuid)
        assertEquals(15.0, oldCategoryRecord.amount, 1e-9)

        val orphan = byUuid.getValue("budget-rec:rec-orphan")
        assertNull(orphan.accountUuid)
        assertEquals("不存在的虚构账户", orphan.accountNameHint)
        assertEquals("budget-cat:cat-food-a", orphan.categoryUuid)
        assertEquals(7.5, orphan.amount, 1e-9)
        assertTrue(result.warnings.any { it.contains("rec-orphan") && it.contains("默认账户") })

        val byName = byUuid.getValue("budget-rec:rec-byname")
        assertEquals("budget-acc:acc-wallet", byName.accountUuid)
        assertEquals("budget-cat:cat-food-a", byName.categoryUuid)
        assertEquals(12.0, byName.amount, 1e-9)
        assertTrue(result.warnings.none { it.contains("rec-byname") })

        assertNull(byUuid["budget-rec:rec-deleted"])
        assertNull(byUuid["budget-rec:rec-dep"])

        // ---- AccountTransactions ----
        val sameCurrencyTransfer = byUuid.getValue("budget-xfer:atx-xfer-out-1")
        assertEquals(BudgetXlsxTxKind.TRANSFER, sameCurrencyTransfer.kind)
        assertEquals(TxType.TRANSFER, sameCurrencyTransfer.txType)
        assertEquals("budget-acc:acc-cash", sameCurrencyTransfer.accountUuid)
        assertEquals("budget-acc:acc-wallet", sameCurrencyTransfer.toAccountUuid)
        assertEquals(200.0, sameCurrencyTransfer.amount, 1e-9)
        assertEquals("CNY", sameCurrencyTransfer.currency)
        assertEquals(200.0, sameCurrencyTransfer.toAmount!!, 1e-9)
        assertEquals("CNY", sameCurrencyTransfer.toCurrency)
        assertEquals("2026-03-12", sameCurrencyTransfer.date)
        assertEquals(Instant.parse("2026-03-12T01:00:00Z").toEpochMilli(), sameCurrencyTransfer.timestampMillis)
        assertEquals("虚构同币种转账", sameCurrencyTransfer.note)
        assertTrue(sameCurrencyTransfer.tags.isEmpty())
        assertNull(byUuid["budget-atx:atx-xfer-in-1"])
        assertNull(byUuid["budget-atx:atx-xfer-out-1"])
        assertNull(byUuid["budget-xfer:atx-xfer-in-1"])
        assertEquals(1, result.transactions.count { it.uuid.contains("atx-xfer-out-1") || it.uuid.contains("atx-xfer-in-1") && it.uuid.startsWith("budget-xfer:") })

        val crossCurrencyTransfer = byUuid.getValue("budget-xfer:atx-xfer-out-2")
        assertEquals("budget-acc:acc-cash", crossCurrencyTransfer.accountUuid)
        assertEquals("budget-acc:acc-broker", crossCurrencyTransfer.toAccountUuid)
        assertEquals(100.0, crossCurrencyTransfer.amount, 1e-9)
        assertEquals("CNY", crossCurrencyTransfer.currency)
        assertEquals(14.0, crossCurrencyTransfer.toAmount!!, 1e-9)
        assertEquals("USD", crossCurrencyTransfer.toCurrency)
        assertEquals(listOf("还款"), crossCurrencyTransfer.tags)
        assertEquals("虚构跨币种还款", crossCurrencyTransfer.note)
        assertNull(byUuid["budget-atx:atx-xfer-in-2"])

        val singleOut = byUuid.getValue("budget-atx:atx-single-out")
        assertEquals(BudgetXlsxTxKind.TRANSFER, singleOut.kind)
        assertEquals(TxType.TRANSFER, singleOut.txType)
        assertEquals("budget-acc:acc-cash", singleOut.accountUuid)
        assertNull(singleOut.toAccountUuid)
        assertEquals(40.0, singleOut.amount, 1e-9)
        assertEquals("转出（去向：虚构去向账户）", singleOut.note)
        assertEquals(listOf("单边转账"), singleOut.tags)

        val singleIn = byUuid.getValue("budget-atx:atx-single-in")
        assertEquals(TxType.TRANSFER, singleIn.txType)
        assertEquals("budget-acc:acc-wallet", singleIn.accountUuid)
        assertNull(singleIn.toAccountUuid)
        assertEquals(-60.0, singleIn.amount, 1e-9)
        assertEquals("转入（来源：虚构来源账户）", singleIn.note)
        assertEquals(listOf("还款"), singleIn.tags)

        val singleNote = byUuid.getValue("budget-atx:atx-single-note")
        assertEquals(10.0, singleNote.amount, 1e-9)
        assertEquals("虚构原始转账备注", singleNote.note)
        assertEquals(listOf("单边转账"), singleNote.tags)

        val adjustmentIn = byUuid.getValue("budget-atx:atx-adj-in")
        assertEquals(BudgetXlsxTxKind.ADJUSTMENT, adjustmentIn.kind)
        assertEquals(TxType.TRANSFER, adjustmentIn.txType)
        assertEquals("budget-acc:acc-cash", adjustmentIn.accountUuid)
        assertNull(adjustmentIn.toAccountUuid)
        assertEquals(-5.0, adjustmentIn.amount, 1e-9)
        assertEquals("余额调整", adjustmentIn.note)
        assertEquals(listOf("余额调整"), adjustmentIn.tags)

        val adjustmentOut = byUuid.getValue("budget-atx:atx-adj-out")
        assertEquals(BudgetXlsxTxKind.ADJUSTMENT, adjustmentOut.kind)
        assertEquals(3.0, adjustmentOut.amount, 1e-9)
        assertEquals("虚构手动调整说明", adjustmentOut.note)
        assertEquals(listOf("余额调整"), adjustmentOut.tags)

        val feePositive = byUuid.getValue("budget-atx:atx-fee-pos")
        assertEquals(BudgetXlsxTxKind.FEE, feePositive.kind)
        assertEquals(TxType.EXPENSE, feePositive.txType)
        assertEquals("budget-acc:acc-cash", feePositive.accountUuid)
        assertEquals("budget-cat:fee", feePositive.categoryUuid)
        assertEquals(2.5, feePositive.amount, 1e-9)
        assertEquals("转账手续费", feePositive.note)
        assertEquals(listOf("手续费"), feePositive.tags)
        assertNull(feePositive.toAccountUuid)

        val feeNegative = byUuid.getValue("budget-atx:atx-fee-neg")
        assertEquals(TxType.EXPENSE, feeNegative.txType)
        assertEquals(-1.2, feeNegative.amount, 1e-9)
        assertEquals("虚构手续费冲正", feeNegative.note)
        assertEquals(listOf("手续费"), feeNegative.tags)

        assertNull(byUuid["budget-atx:atx-single-missing"])
        assertNull(byUuid["budget-atx:atx-adj-missing"])
        assertNull(byUuid["budget-atx:atx-fee-missing"])
        assertNull(byUuid["budget-atx:atx-deleted"])
        assertNull(byUuid["budget-atx:atx-dep"])

        // ---- Invalid rows / warnings ----
        assertEquals(3, result.invalidSkipped)
        val expectedWarnings = listOf(
            "记录 rec-orphan 缺少可匹配账户，将使用默认账户",
            "Records 中跳过 2 条已删除或依赖记录",
            "AccountTransactions 中跳过 2 条已删除或依赖记录",
            "跳过缺少主账户的单边转账（source_uid=atx-single-missing）",
            "跳过缺少主账户的余额调整（source_uid=atx-adj-missing）",
            "跳过缺少主账户的转账手续费（source_uid=atx-fee-missing）",
            "检测到 2 条借贷记录（安卓端暂未包含独立借贷模块，已跳过未写入流水）",
        )
        assertEquals(expectedWarnings, result.warnings)
        assertFalse(result.transactions.any { it.note.contains("999") || it.note.contains("888") })
        assertEquals(
            1,
            result.transactions.count { it.uuid == "budget-xfer:atx-xfer-out-1" } +
                result.transactions.count { it.uuid == "budget-atx:atx-xfer-in-1" },
        )
    }

    private fun toDomainLedger(result: BudgetXlsxParseResult): Pair<List<LedgerTransaction>, Map<String, Long>> {
        val accountIdByUuid = result.accounts.mapIndexed { index, account -> account.uuid to (index + 1L) }.toMap()
        val categoryIdByUuid = result.categories.mapIndexed { index, category -> category.uuid to (index + 1L) }.toMap()
        val fallbackAccountId = accountIdByUuid.getValue("budget-acc:acc-cash")
        val ledger = result.transactions.mapIndexed { index, tx ->
            LedgerTransaction(
                id = index + 1L,
                uuid = tx.uuid,
                txType = tx.txType,
                accountId = tx.accountUuid?.let { accountIdByUuid.getValue(it) } ?: fallbackAccountId,
                toAccountId = tx.toAccountUuid?.let { accountIdByUuid.getValue(it) },
                categoryId = tx.categoryUuid?.let { categoryIdByUuid.getValue(it) },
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
        }
        return ledger to accountIdByUuid
    }

    @Test
    fun endToEndValuationWithNegativeAmountsAndSingleLegTransfersCalculatesCleanly() {
        val result = BudgetXlsxCodec.parse(buildXlsx(mainWorkbookSheets(), useSharedStrings = false), now = now)
        val (ledger, accountIdByUuid) = toDomainLedger(result)
        val accounts = result.accounts.mapIndexed { index, account -> account.copy(id = index + 1L) }
        val categories = result.categories.mapIndexed { index, category -> category.copy(id = index + 1L) }
        val fxRates = mapOf("CNY" to 1.0, "USD" to 7.0)

        val balances = ValuationEngine.accountBalances(accounts, ledger, fxRates)
        assertEquals(5, balances.accounts.size)
        val cashId = accountIdByUuid.getValue("budget-acc:acc-cash")
        val bankOnlyId = accountIdByUuid.getValue("budget-acc:acc-bankonly")
        val creditId = accountIdByUuid.getValue("budget-acc:acc-credit")
        val walletId = accountIdByUuid.getValue("budget-acc:acc-wallet")
        val brokerId = accountIdByUuid.getValue("budget-acc:acc-broker")
        assertEquals(616.2, balances.byAccountId(cashId)!!.balance, 1e-6)
        assertEquals(-20.5, balances.byAccountId(bankOnlyId)!!.balance, 1e-6)
        assertEquals(-1185.5, balances.byAccountId(creditId)!!.balance, 1e-6)
        assertEquals(1185.5, balances.byAccountId(creditId)!!.outstandingDebt!!, 1e-6)
        assertEquals(6814.5, balances.byAccountId(creditId)!!.availableCredit!!, 1e-6)
        assertEquals(-889.5, balances.byAccountId(walletId)!!.balance, 1e-6)
        assertEquals(314.0, balances.byAccountId(brokerId)!!.balance, 1e-6)
        assertEquals(2198.0, balances.byAccountId(brokerId)!!.balanceCny, 1e-6)
        assertNull(balances.byAccountId(accountIdByUuid.getValue("budget-acc:acc-deleted")))

        val netWorth = ValuationEngine.netWorth(
            accounts = accounts,
            transactions = ledger,
            holdings = emptyList(),
            assets = emptyList(),
            quotes = emptyMap(),
            fxRates = fxRates,
        )
        assertEquals(616.2, netWorth.cashCny, 1e-6)
        assertEquals(0.0, netWorth.savingsCny, 1e-6)
        assertEquals(-889.5, netWorth.eWalletCny, 1e-6)
        assertEquals(2198.0, netWorth.brokerageCashCny, 1e-6)
        assertEquals(0.0, netWorth.securitiesCny, 1e-6)
        assertEquals(1185.5, netWorth.creditCardDebtCny, 1e-6)
        assertEquals(1924.7, netWorth.totalAssetsCny, 1e-6)
        assertEquals(739.2, netWorth.netWorthCny, 1e-6)
        // Account excluded from assets is still computed individually.
        assertEquals(5, netWorth.accountBalances.accounts.size)
        assertEquals(-20.5, netWorth.accountBalances.byAccountId(bankOnlyId)!!.balance, 1e-6)

        val monthly = ValuationEngine.monthlySummary(ledger, categories, 2026, 3, fxRates)
        assertEquals(480.0, monthly.incomeCny, 1e-6)
        assertEquals(2, monthly.incomeCount)
        assertEquals(1250.3, monthly.expenseCny, 1e-6)
        assertEquals(10, monthly.expenseCount)
        assertEquals(-770.3, monthly.balanceCny, 1e-6)

        val day = monthly.daily.getValue("2026-03-12")
        assertEquals(0.0, day.incomeCny, 1e-6)
        assertEquals(0.0, day.expenseCny, 1e-6)
        assertEquals(0, day.transactionCount)
    }

    // ---- sharedStrings.xml workbook + manifest header style + base currency fallback ----

    @Test
    fun sharedStringsWorkbookParsesRichTextFormulaCellsAndBaseCurrencyFallback() {
        val sheets = listOf(
            XlsxSheet(
                "_Manifest",
                listOf(
                    mapOf(0 to "format_id", 1 to "base_currency"),
                    mapOf(0 to "com.budget.portable-xlsx", 1 to "USD"),
                ),
            ),
            sheet(
                "Accounts",
                listOf("source_uid", "name", "currency", "account_type", "credit_limit", "in_assets"),
                listOf(
                    mapOf(
                        "source_uid" to "acc-ss-1",
                        "name" to RichText(listOf("共享", "账户")),
                        "currency" to "",
                        "account_type" to "1",
                        "credit_limit" to 12.5,
                        "in_assets" to true,
                    ),
                ),
            ),
            sheet(
                "Categories",
                listOf("source_uid", "name", "is_income", "color_hex", "icon_name"),
                listOf(
                    mapOf(
                        "source_uid" to "cat-ss-1",
                        "name" to RichText(listOf("虚构", "餐饮")),
                        "is_income" to false,
                        "color_hex" to "#abcdef",
                        "icon_name" to "fork.knife",
                    ),
                ),
            ),
            sheet(
                "Records",
                listOf("source_uid", "日期", "金额", "收支", "account_id", "category_id", "备注"),
                listOf(
                    mapOf(
                        "source_uid" to "rec-ss-1",
                        "日期" to "2026-04-01",
                        "金额" to "1,000.25",
                        "收支" to "支出",
                        "account_id" to "acc-ss-1",
                        "category_id" to "cat-ss-1",
                        "备注" to FormulaText("虚构公式备注"),
                    ),
                ),
            ),
        )
        val bytes = buildXlsx(sheets, useSharedStrings = true)
        val zipNames = mutableSetOf<String>()
        java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                zipNames += entry.name
            }
        }
        assertTrue(zipNames.contains("xl/sharedStrings.xml"))

        val result = BudgetXlsxCodec.parse(bytes, now = now)
        assertEquals(1, result.accounts.size)
        val account = result.accounts.single()
        assertEquals("共享账户", account.name)
        assertEquals("budget-acc:acc-ss-1", account.uuid)
        assertEquals("USD", account.currency)
        assertEquals(AccountType.DEBIT, account.type)
        assertEquals(12.5, account.initialBalance, 1e-9)
        assertNull(account.creditLimit)
        assertTrue(account.includeInAssets)

        assertEquals(1, result.categories.size)
        val category = result.categories.single()
        assertEquals("虚构餐饮", category.name)
        assertEquals("#ABCDEF", category.colorHex)
        assertEquals("restaurant", category.iconKey)
        assertEquals(TxType.EXPENSE, category.txType)
        assertEquals(pastelFromHex("#ABCDEF"), category.cardBgHex)

        assertEquals(1, result.transactions.size)
        val tx = result.transactions.single()
        assertEquals("budget-rec:rec-ss-1", tx.uuid)
        assertEquals(TxType.EXPENSE, tx.txType)
        assertEquals(1000.25, tx.amount, 1e-9)
        assertEquals("USD", tx.currency)
        assertEquals("2026-04-01", tx.date)
        assertEquals(
            LocalDate.of(2026, 4, 1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            tx.timestampMillis,
        )
        assertEquals("虚构公式备注", tx.note)
        assertEquals("budget-acc:acc-ss-1", tx.accountUuid)
        assertEquals("budget-cat:cat-ss-1", tx.categoryUuid)
        assertTrue(tx.tags.isEmpty())
        assertTrue(result.warnings.isEmpty())
    }

    // ---- sparse column references A, C, AE, AF, AZ ----

    @Test
    fun sparseColumnsResolveExactCellReferencesWithoutShiftingColumns() {
        assertEquals("A", columnLetters(0))
        assertEquals("C", columnLetters(2))
        assertEquals("AE", columnLetters(30))
        assertEquals("AF", columnLetters(31))
        assertEquals("AZ", columnLetters(51))

        val sheets = listOf(
            manifestSheet(),
            XlsxSheet(
                "Accounts",
                listOf(
                    mapOf(0 to "source_uid", 2 to "name", 30 to "currency", 31 to "account_type", 51 to "in_assets"),
                    mapOf(0 to "sparse-acc", 2 to "稀疏列账户", 30 to "usd", 31 to "1", 51 to false),
                ),
            ),
            XlsxSheet(
                "Records",
                listOf(
                    mapOf(0 to "source_uid", 2 to "日期", 30 to "金额", 31 to "收支", 51 to "备注"),
                    mapOf(0 to "sparse-rec", 2 to "2026-02-02", 30 to "1,234.50", 31 to "支出", 51 to "虚构稀疏行"),
                ),
            ),
        )
        val result = BudgetXlsxCodec.parse(buildXlsx(sheets, useSharedStrings = false), now = now)
        assertEquals(1, result.accounts.size)
        val account = result.accounts.single()
        assertEquals("budget-acc:sparse-acc", account.uuid)
        assertEquals("稀疏列账户", account.name)
        assertEquals("USD", account.currency)
        assertEquals(AccountType.DEBIT, account.type)
        assertEquals(0.0, account.initialBalance, 1e-9)
        assertFalse(account.includeInAssets)
        assertEquals("#5553A6", account.colorHex)
        assertEquals(now, account.updatedAt)

        assertEquals(1, result.transactions.size)
        val tx = result.transactions.single()
        assertEquals("budget-rec:sparse-rec", tx.uuid)
        assertEquals("2026-02-02", tx.date)
        assertEquals(1234.5, tx.amount, 1e-9)
        assertEquals("CNY", tx.currency)
        assertEquals(TxType.EXPENSE, tx.txType)
        assertEquals("虚构稀疏行", tx.note)
        assertNull(tx.accountUuid)
        assertNull(tx.categoryUuid)
        assertEquals(
            LocalDate.of(2026, 2, 2).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            tx.timestampMillis,
        )
        assertTrue(result.warnings.any { it.contains("默认账户") })
    }

    // ---- workbook validation ----

    @Test
    fun validationAcceptsRecordsHeadersWithOrWithoutManifest() {
        val sourceUidHeaders = listOf(
            sheet(
                "Records",
                listOf("source_uid", "record_type", "日期", "金额"),
                listOf(mapOf("source_uid" to "rec-v-1", "record_type" to "expense", "日期" to "2026-01-01", "金额" to "1.00")),
            ),
        )
        val resultA = BudgetXlsxCodec.parse(buildXlsx(sourceUidHeaders, useSharedStrings = false), now = now)
        assertEquals(1, resultA.transactions.size)

        val chineseHeaders = listOf(
            sheet(
                "Records",
                listOf("日期", "收支", "金额"),
                listOf(mapOf("日期" to "2026-01-02", "收支" to "收入", "金额" to "2.00")),
            ),
        )
        val resultB = BudgetXlsxCodec.parse(buildXlsx(chineseHeaders, useSharedStrings = false), now = now)
        assertEquals(1, resultB.transactions.size)
        assertEquals(TxType.INCOME, resultB.transactions.single().txType)
        assertEquals(2.0, resultB.transactions.single().amount, 1e-9)

        val verticalManifestOnly = listOf(
            XlsxSheet(
                "_Manifest",
                listOf(
                    mapOf(0 to "format_id", 1 to "com.budget.portable-xlsx"),
                    mapOf(0 to "base_currency", 1 to "USD"),
                ),
            ),
        )
        val resultC = BudgetXlsxCodec.parse(buildXlsx(verticalManifestOnly, useSharedStrings = false), now = now)
        assertTrue(resultC.accounts.isEmpty())
        assertTrue(resultC.transactions.isEmpty())
    }

    @Test
    fun validationRejectsUnrecognizedOrEmptyWorkbooksWithClearMessage() {
        val wrongWorkbook = listOf(
            XlsxSheet(
                "_Manifest",
                listOf(
                    mapOf(0 to "format_id"),
                    mapOf(0 to "com.other.unrelated"),
                ),
            ),
            sheet("Records", listOf("日期", "备注"), listOf(mapOf("日期" to "2026-01-01", "备注" to "虚构"))),
        )
        val wrongError = assertIllegalArgument {
            BudgetXlsxCodec.parse(buildXlsx(wrongWorkbook, useSharedStrings = false), now = now)
        }
        assertTrue(wrongError.message!!.contains("Budget.xlsx"))

        assertIllegalArgument { BudgetXlsxCodec.parse(ByteArray(0), now = now) }
        assertIllegalArgument { BudgetXlsxCodec.parse("not a zip file".toByteArray(), now = now) }
        val wrongManifestOnly = listOf(
            XlsxSheet("_Manifest", listOf(mapOf(0 to "format_id"), mapOf(0 to "com.other.unrelated"))),
        )
        assertIllegalArgument { BudgetXlsxCodec.parse(buildXlsx(wrongManifestOnly, useSharedStrings = false), now = now) }
    }

    // ---- value parser helpers ----

    @Test
    fun helperParsersHandleCommasCurrencySymbolsIsoTimesAndPastelColors() {
        assertEquals(1234.5, parseMoneyString(" 1,234.50 ")!!, 1e-9)
        assertEquals(-12.5, parseMoneyString("-¥12.5")!!, 1e-9)
        assertEquals(-30.0, parseMoneyString("(30.00)")!!, 1e-9)
        assertNull(parseMoneyString(""))
        assertNull(parseMoneyString("not-money"))

        val instant = Instant.parse("2026-01-02T03:04:05Z").toEpochMilli()
        assertEquals(instant, parseIsoUtcMillis("2026-01-02T03:04:05Z"))
        assertEquals(instant, parseIsoUtcMillis("2026-01-02T11:04:05+08:00"))
        assertEquals(instant, parseIsoUtcMillis("2026-01-02T03:04:05"))
        assertEquals(instant, parseIsoUtcMillis("2026-01-02 03:04:05"))
        assertNull(parseIsoUtcMillis(""))

        val local = LocalDateTime.of(2026, 1, 2, 9, 5)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(local, parseLocalDateTime("2026-01-02", "9:05"))
        assertEquals(local, parseLocalDateTime("2026-01-02", "09:05:00"))
        assertNull(parseLocalDateTime("bad-date", "9:05"))

        assertEquals("#E7E7F3", pastelFromHex("#5553A6"))
        assertEquals("#FEF7E6", pastelFromHex("#F8C94D"))
        assertEquals("#E7E7F3", pastelFromHex("invalid-color"))
    }

    private fun assertIllegalArgument(block: () -> Unit): IllegalArgumentException {
        try {
            block()
            fail("expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertNotNull(e.message)
            assertTrue(e.message!!.isNotBlank())
            return e
        }
        throw AssertionError("unreachable")
    }
}
