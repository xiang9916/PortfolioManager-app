package io.portfoliomanager.android.data

import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.AssetIdentity
import io.portfoliomanager.android.domain.AssetMarket
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.Pool
import io.portfoliomanager.android.domain.TxType
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

enum class CsvFormat { CARD_LEDGER, WECHAT_PAY, ALIPAY, GENERIC }

data class ParsedCsvTransaction(
    val date: String,
    val timestampMillis: Long,
    val txType: TxType,
    val categoryName: String,
    val accountName: String,
    val toAccountName: String?,
    val amount: Double,
    val currency: String,
    val toAmount: Double?,
    val toCurrency: String?,
    val linkedAssetKey: String?,
    val tags: List<String>,
    val note: String,
    val uuid: String?,
    val subcategory: String? = null,
)

data class CsvImportPreview(
    val format: CsvFormat,
    val rows: List<ParsedCsvTransaction>,
    val skippedCount: Int,
    val warnings: List<String>,
)

/**
 * A holding row ready for CSV display. It accepts both quotePrice/quoteDate
 * (the domain PositionValuation spelling) and latestPrice/latestPriceDate.
 */
data class HoldingValuation(
    val assetKey: String,
    val quantity: Double = 0.0,
    val costBasis: Double = 0.0,
    val currency: String = "CNY",
    val latestPrice: Double? = null,
    val latestPriceDate: String? = null,
    val marketValueLocal: Double = 0.0,
    val marketValueCny: Double = 0.0,
    val unrealizedPnlCny: Double = 0.0,
    val quotePrice: Double? = latestPrice,
    val quoteDate: String? = latestPriceDate,
    val asOfDate: String = "",
    val updatedDate: String? = null,
    val price: Double? = null,
    val priceDate: String? = null,
    val marketValueOriginal: Double? = null,
    val costCny: Double = 0.0,
    val name: String? = null,
    val market: AssetMarket? = null,
    val pool: Pool? = null,
)

private val TRANSACTION_HEADER = listOf(
    "日期", "类型", "分类", "账户", "转入账户", "金额", "币种",
    "转入金额", "转入币种", "关联证券", "标签", "备注", "UUID",
    "二级子分类",
)

private val HOLDINGS_HEADER = listOf(
    "代码", "名称", "市场", "资金池", "币种", "持仓数量", "总成本",
    "最新价", "市值(原币)", "市值(折CNY)", "未实现利得(折CNY)", "更新日期",
)

fun exportTransactionsCsv(
    transactions: List<LedgerTransaction>,
    accountsById: Map<Long, Account>,
    categoriesById: Map<Long, Category>,
): String {
    val rows = transactions.map { tx ->
        listOf(
            tx.date,
            txTypeLabel(tx.txType),
            tx.categoryId?.let { categoriesById[it]?.name } ?: "",
            accountsById[tx.accountId]?.name ?: "",
            tx.toAccountId?.let { accountsById[it]?.name } ?: "",
            formatCsvNumber(tx.amount),
            tx.currency,
            tx.toAmount?.let(::formatCsvNumber) ?: "",
            tx.toCurrency ?: "",
            tx.linkedAssetKey ?: "",
            tx.tags.joinToString(";"),
            tx.note,
            tx.uuid,
            tx.subcategory ?: "",
        )
    }
    return buildCsv(TRANSACTION_HEADER, rows)
}

fun exportHoldingsCsv(
    holdingValuations: List<HoldingValuation>,
    assetsByKey: Map<String, Asset>,
): String {
    val rows = holdingValuations.map { holding ->
        val asset = assetsByKey[holding.assetKey]
        val identity = asset?.let(AssetIdentity::from)
        val code = identity?.canonicalTicker?.takeIf { it.isNotEmpty() }
            ?: asset?.ticker?.trim()?.takeIf { it.isNotEmpty() }
            ?: asset?.key
            ?: holding.assetKey
        val name = asset?.name ?: holding.name ?: holding.assetKey
        val market = asset?.market ?: holding.market ?: identity?.market
        val pool = asset?.pool ?: holding.pool ?: identity?.pool
        val currency = holding.currency.ifBlank { asset?.currency ?: "" }
        val price = holding.quotePrice ?: holding.latestPrice ?: holding.price
        val updated = holding.quoteDate?.takeIf { it.isNotBlank() }
            ?: holding.latestPriceDate?.takeIf { it.isNotBlank() }
            ?: holding.updatedDate?.takeIf { it.isNotBlank() }
            ?: holding.priceDate?.takeIf { it.isNotBlank() }
            ?: holding.asOfDate
        val localValue = holding.marketValueOriginal ?: holding.marketValueLocal
        listOf(
            code,
            name,
            market?.name ?: "",
            pool?.wireValue ?: "",
            currency,
            formatCsvNumber(holding.quantity),
            formatCsvNumber(holding.costBasis),
            price?.let(::formatCsvNumber) ?: "",
            formatCsvNumber(localValue),
            formatCsvNumber(holding.marketValueCny),
            formatCsvNumber(holding.unrealizedPnlCny),
            updated,
        )
    }
    return buildCsv(HOLDINGS_HEADER, rows)
}

private fun buildCsv(header: List<String>, rows: List<List<String>>): String {
    val allRows = ArrayList<List<String>>(rows.size + 1)
    allRows += header
    allRows += rows
    return "\uFEFF" + allRows.joinToString("\r\n") { row ->
        row.joinToString(",") { csvEscape(it) }
    }
}

private fun csvEscape(value: String): String {
    val needsQuote = value.any { it == ',' || it == '"' || it == '\r' || it == '\n' }
    if (!needsQuote) return value
    return "\"" + value.replace("\"", "\"\"") + "\""
}

private fun txTypeLabel(type: TxType): String = when (type) {
    TxType.EXPENSE -> "支出"
    TxType.INCOME -> "收入"
    TxType.TRANSFER -> "转账"
}

private fun formatCsvNumber(value: Double): String {
    if (!value.isFinite()) return value.toString()
    if (value == 0.0) return "0"
    return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
}

/** Decode UTF-8 when valid; otherwise fall back to GB18030/GBK for legacy bills. */
fun decodeCsvBytes(bytes: ByteArray): String {
    if (bytes.isEmpty()) return ""
    val utf8 = decodeStrict(bytes, Charsets.UTF_8)
    if (utf8 != null && '\uFFFD' !in utf8) return utf8.removePrefix("\uFEFF")
    for (name in listOf("GB18030", "GBK")) {
        val charset = try { Charset.forName(name) } catch (_: Exception) { null } ?: continue
        val decoded = decodeStrict(bytes, charset)
        if (decoded != null && '\uFFFD' !in decoded) return decoded.removePrefix("\uFEFF")
    }
    return String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
}

private fun decodeStrict(bytes: ByteArray, charset: Charset): String? = try {
    val decoder = charset.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    decoder.decode(ByteBuffer.wrap(bytes)).toString()
} catch (_: CharacterCodingException) {
    null
} catch (_: IllegalArgumentException) {
    null
}

fun parseTransactionsCsv(rawCsv: String): CsvImportPreview {
    val rows = parseCsvRows(rawCsv)
    val header = detectHeader(rows)
        ?: return CsvImportPreview(
            CsvFormat.GENERIC, emptyList(), 0,
            listOf("未识别到支持的表头，未导入任何交易"),
        )
    val dataRows = rows.drop(header.index + 1)
    return when (header.format) {
        CsvFormat.CARD_LEDGER -> parseCardLedger(header, dataRows)
        CsvFormat.WECHAT_PAY, CsvFormat.ALIPAY -> parseWalletBill(header, dataRows)
        CsvFormat.GENERIC -> parseGeneric(header, dataRows)
    }
}

private data class DetectedHeader(
    val index: Int,
    val format: CsvFormat,
    val cells: List<String>,
)

private fun detectHeader(rows: List<List<String>>): DetectedHeader? {
    val limit = minOf(rows.size, 200)
    for (index in 0 until limit) {
        val cells = rows[index].map(::normalizeHeader)
        val hasAmount = cells.any { it.startsWith("金额") }
        val isCard = "日期" in cells && "类型" in cells && "分类" in cells &&
            "金额" in cells && "账户" in cells && "币种" in cells
        if (isCard) return DetectedHeader(index, CsvFormat.CARD_LEDGER, cells)
        val hasTradeTime = cells.any { it == "交易时间" }
        val hasFlow = cells.any { it == "收/支" || it == "收支" }
        if (hasTradeTime && hasFlow && hasAmount) {
            val wechatSignal = cells.any {
                it == "交易类型" || it == "当前状态" || it == "支付方式" ||
                    it == "交易单号" || it == "商户单号" ||
                    (it == "交易对方" || it == "商品")
            } && !cells.any { it == "交易分类" || it == "商品说明" || it == "交易状态" || it == "收/付款方式" }
            val alipaySignal = cells.any {
                it == "交易分类" || it == "商品说明" || it == "交易状态" ||
                    it == "交易订单号" || it == "交易号" || it == "收/付款方式" || it == "商家订单号"
            }
            val prefix = rows.take(index).joinToString(" ") { it.joinToString(" ") }
            val format = when {
                wechatSignal -> CsvFormat.WECHAT_PAY
                alipaySignal -> CsvFormat.ALIPAY
                prefix.contains("支付宝") -> CsvFormat.ALIPAY
                prefix.contains("微信") -> CsvFormat.WECHAT_PAY
                cells.any { it == "金额(元)" } -> CsvFormat.WECHAT_PAY
                else -> CsvFormat.ALIPAY
            }
            return DetectedHeader(index, format, cells)
        }
        val hasDate = cells.any {
            it == "日期" || it == "时间" || it == "日期/时间" || it == "日期时间" ||
                it == "交易日期" || it == "交易时间"
        }
        val hasType = cells.any {
            it == "类型" || it == "收支" || it == "收/支" || it == "类型/收支" ||
                it == "交易类型" || it == "收支类型"
        }
        if (hasDate && hasType && hasAmount) return DetectedHeader(index, CsvFormat.GENERIC, cells)
    }
    return null
}

private fun normalizeHeader(raw: String): String {
    val out = StringBuilder()
    for (ch in raw.replace("\uFEFF", "")) {
        if (ch.isWhitespace()) continue
        out.append(
            when (ch) {
                '（' -> '('
                '）' -> ')'
                '／' -> '/'
                else -> ch
            },
        )
    }
    return out.toString().lowercase(Locale.ROOT)
}

private fun firstIndex(header: List<String>, vararg names: String): Int? {
    for (name in names) {
        val target = normalizeHeader(name)
        val index = header.indexOfFirst { it == target }
        if (index >= 0) return index
    }
    return null
}

private fun amountIndex(header: List<String>): Int? {
    val exact = header.indexOfFirst { it == "金额" || it == "金额(元)" }
    if (exact >= 0) return exact
    return header.indexOfFirst { it.startsWith("金额") && !it.startsWith("转入金额") }
}

private fun cell(row: List<String>, index: Int?): String {
    if (index == null || index >= row.size) return ""
    return row[index]
}

private fun parseCardLedger(header: DetectedHeader, dataRows: List<List<String>>): CsvImportPreview {
    val h = header.cells
    val dateIndex = firstIndex(h, "日期", "交易日期", "时间", "交易时间")
    val typeIndex = firstIndex(h, "类型", "收支", "收/支")
    val categoryIndex = firstIndex(h, "分类")
    val accountIndex = firstIndex(h, "账户")
    val toAccountIndex = firstIndex(h, "转入账户")
    val amountIdx = firstIndex(h, "金额") ?: amountIndex(h)
    val currencyIndex = firstIndex(h, "币种")
    val toAmountIndex = firstIndex(h, "转入金额")
    val toCurrencyIndex = firstIndex(h, "转入币种")
    val linkedIndex = firstIndex(h, "关联证券")
    val tagsIndex = firstIndex(h, "标签")
    val noteIndex = firstIndex(h, "备注")
    val uuidIndex = firstIndex(h, "uuid")
    val subcategoryIndex = firstIndex(h, "二级子分类", "子分类")
    val rows = ArrayList<ParsedCsvTransaction>()
    val warnings = ArrayList<String>()
    var skipped = 0
    dataRows.forEachIndexed { offset, row ->
        if (isNoiseRow(row)) return@forEachIndexed
        val line = header.index + offset + 2
        val parsedTime = parseTimestamp(cell(row, dateIndex))
        if (parsedTime == null) {
            skipped++; warnings += "第 $line 行：日期无法解析，已跳过"; return@forEachIndexed
        }
        val type = parseFlowType(cell(row, typeIndex))
        if (type == null) {
            skipped++; warnings += "第 $line 行：类型无法识别，已跳过"; return@forEachIndexed
        }
        val amount = parseMoney(cell(row, amountIdx))
        if (amount == null) {
            skipped++; warnings += "第 $line 行：金额无法解析，已跳过"; return@forEachIndexed
        }
        val toAmountRaw = cell(row, toAmountIndex).trim()
        val toAmount = if (toAmountRaw.isEmpty()) null else parseMoney(toAmountRaw)
        if (toAmountRaw.isNotEmpty() && toAmount == null) {
            warnings += "第 $line 行：转入金额无法解析，已留空"
        }
        rows += ParsedCsvTransaction(
            date = parsedTime.date,
            timestampMillis = parsedTime.millis,
            txType = type,
            categoryName = cell(row, categoryIndex).trim(),
            accountName = cell(row, accountIndex).trim(),
            toAccountName = cell(row, toAccountIndex).trim().ifEmpty { null },
            amount = amount,
            currency = cell(row, currencyIndex).trim().ifEmpty { "CNY" },
            toAmount = toAmount,
            toCurrency = cell(row, toCurrencyIndex).trim().ifEmpty { null },
            linkedAssetKey = cell(row, linkedIndex).trim().ifEmpty { null },
            tags = parseTags(cell(row, tagsIndex)),
            note = cell(row, noteIndex),
            uuid = cell(row, uuidIndex).trim().ifEmpty { null },
            subcategory = cell(row, subcategoryIndex).trim().ifEmpty { null },
        )
    }
    return CsvImportPreview(CsvFormat.CARD_LEDGER, rows, skipped, warnings)
}

private fun parseWalletBill(header: DetectedHeader, dataRows: List<List<String>>): CsvImportPreview {
    val h = header.cells
    val isWechat = header.format == CsvFormat.WECHAT_PAY
    val timeIndex = firstIndex(h, "交易时间", "交易创建时间", "付款时间")
    val flowIndex = firstIndex(h, "收/支", "收支")
    val amountIdx = amountIndex(h)
    val categoryIndex = if (isWechat) {
        firstIndex(h, "交易类型", "类型")
    } else {
        firstIndex(h, "交易分类", "分类")
    }
    val counterpartyIndex = firstIndex(h, "交易对方", "对方")
    val productIndex = firstIndex(h, "商品", "商品说明", "商品名称")
    val statusIndex = firstIndex(h, "当前状态", "交易状态", "状态")
    val orderIndex = firstIndex(h, "交易单号", "交易订单号", "交易号", "商家订单号")
    val currencyIndex = firstIndex(h, "币种")
    val rows = ArrayList<ParsedCsvTransaction>()
    val warnings = ArrayList<String>()
    var skipped = 0
    dataRows.forEachIndexed { offset, row ->
        if (isNoiseRow(row)) return@forEachIndexed
        val line = header.index + offset + 2
        val allText = row.joinToString("|")
        val excluded = if (isWechat) {
            allText.contains("不计收支") || allText.contains("已全额退款")
        } else {
            allText.contains("不计收支") || allText.contains("交易关闭")
        }
        if (excluded) {
            skipped++
            warnings += "第 $line 行：" + (if (isWechat) "不计收支或已全额退款" else "不计收支或交易关闭") + "，已跳过"
            return@forEachIndexed
        }
        val parsedTime = parseTimestamp(cell(row, timeIndex))
        if (parsedTime == null) {
            skipped++; warnings += "第 $line 行：交易时间无法解析，已跳过"; return@forEachIndexed
        }
        val type = parseFlowType(cell(row, flowIndex))
        if (type == null) {
            skipped++; warnings += "第 $line 行：收支类型无法识别，已跳过"; return@forEachIndexed
        }
        val amount = parseMoney(cell(row, amountIdx))
        if (amount == null) {
            skipped++; warnings += "第 $line 行：金额无法解析，已跳过"; return@forEachIndexed
        }
        val note = combineNote(cell(row, counterpartyIndex), cell(row, productIndex))
        val orderNo = cell(row, orderIndex).trim().takeUnless { it.isEmpty() || it == "/" || it == "-" }
        rows += ParsedCsvTransaction(
            date = parsedTime.date,
            timestampMillis = parsedTime.millis,
            txType = type,
            categoryName = cell(row, categoryIndex).trim(),
            accountName = "",
            toAccountName = null,
            amount = amount,
            currency = cell(row, currencyIndex).trim().ifEmpty { "CNY" },
            toAmount = null,
            toCurrency = null,
            linkedAssetKey = null,
            tags = emptyList(),
            note = note,
            uuid = orderNo,
        )
        // Status is informational; only the explicit exclusion tokens above skip a row.
        if (cell(row, statusIndex).isBlank()) Unit
    }
    return CsvImportPreview(header.format, rows, skipped, warnings)
}

private fun parseGeneric(header: DetectedHeader, dataRows: List<List<String>>): CsvImportPreview {
    val h = header.cells
    val dateOnlyIndex = firstIndex(h, "日期", "交易日期")
    val timeOnlyIndex = firstIndex(h, "时间", "交易时间")
    val combinedIndex = firstIndex(h, "日期/时间", "日期时间")
    val typeIndex = firstIndex(h, "类型/收支", "类型", "收支", "收/支", "交易类型", "收支类型")
    val categoryIndex = firstIndex(h, "分类", "类别", "交易分类")
    val amountIdx = amountIndex(h)
    val currencyIndex = firstIndex(h, "币种", "货币", "币种代码")
    val noteIndex = firstIndex(h, "备注", "备注说明", "说明", "摘要", "描述")
    val accountIndex = firstIndex(h, "账户", "账号", "支付方式", "收/付款方式", "付款方式")
    val toAccountIndex = firstIndex(h, "转入账户", "对方账户")
    val toAmountIndex = firstIndex(h, "转入金额")
    val toCurrencyIndex = firstIndex(h, "转入币种")
    val linkedIndex = firstIndex(h, "关联证券")
    val tagsIndex = firstIndex(h, "标签")
    val uuidIndex = firstIndex(h, "uuid", "交易单号", "交易订单号", "订单号")
    val counterpartyIndex = firstIndex(h, "交易对方", "对方", "商户", "交易对象")
    val productIndex = firstIndex(h, "商品说明", "商品", "商品名称")
    val subcategoryIndex = firstIndex(h, "二级子分类", "子分类")
    val rows = ArrayList<ParsedCsvTransaction>()
    val warnings = ArrayList<String>()
    var skipped = 0
    dataRows.forEachIndexed { offset, row ->
        if (isNoiseRow(row)) return@forEachIndexed
        val line = header.index + offset + 2
        val allText = row.joinToString("|")
        if (allText.contains("不计收支") || allText.contains("交易关闭")) {
            skipped++; warnings += "第 $line 行：不计收支或交易关闭，已跳过"; return@forEachIndexed
        }
        val rawDate = when {
            combinedIndex != null -> cell(row, combinedIndex)
            dateOnlyIndex != null && timeOnlyIndex != null && dateOnlyIndex != timeOnlyIndex ->
                (cell(row, dateOnlyIndex).trim() + " " + cell(row, timeOnlyIndex).trim()).trim()
            dateOnlyIndex != null -> cell(row, dateOnlyIndex)
            timeOnlyIndex != null -> cell(row, timeOnlyIndex)
            else -> ""
        }
        val parsedTime = parseTimestamp(rawDate)
        if (parsedTime == null) {
            skipped++; warnings += "第 $line 行：日期无法解析，已跳过"; return@forEachIndexed
        }
        var amount = parseMoney(cell(row, amountIdx))
        if (amount == null) {
            skipped++; warnings += "第 $line 行：金额无法解析，已跳过"; return@forEachIndexed
        }
        val rawType = cell(row, typeIndex)
        var type = parseFlowType(rawType)
        if (type == null && rawType.isBlank()) {
            type = if (amount < 0.0) TxType.EXPENSE else TxType.INCOME
            amount = kotlin.math.abs(amount)
        }
        if (type == null) {
            skipped++; warnings += "第 $line 行：类型无法识别，已跳过"; return@forEachIndexed
        }
        val toAmountRaw = cell(row, toAmountIndex).trim()
        val toAmount = if (toAmountRaw.isEmpty()) null else parseMoney(toAmountRaw)
        val baseNote = cell(row, noteIndex)
        val note = baseNote.ifBlank { combineNote(cell(row, counterpartyIndex), cell(row, productIndex)) }
        val uuidRaw = cell(row, uuidIndex).trim()
        rows += ParsedCsvTransaction(
            date = parsedTime.date,
            timestampMillis = parsedTime.millis,
            txType = type,
            categoryName = cell(row, categoryIndex).trim(),
            accountName = cell(row, accountIndex).trim(),
            toAccountName = cell(row, toAccountIndex).trim().ifEmpty { null },
            amount = amount,
            currency = cell(row, currencyIndex).trim().ifEmpty { "CNY" },
            toAmount = toAmount,
            toCurrency = cell(row, toCurrencyIndex).trim().ifEmpty { null },
            linkedAssetKey = cell(row, linkedIndex).trim().ifEmpty { null },
            tags = parseTags(cell(row, tagsIndex)),
            note = note,
            uuid = uuidRaw.takeUnless { it.isEmpty() || it == "/" || it == "-" },
            subcategory = cell(row, subcategoryIndex).trim().ifEmpty { null },
        )
    }
    return CsvImportPreview(CsvFormat.GENERIC, rows, skipped, warnings)
}

private fun parseFlowType(raw: String): TxType? {
    val s = raw.trim().replace(" ", "").lowercase(Locale.ROOT)
    if (s.isEmpty() || s == "/" || s == "-" || s == "--") return null
    return when {
        s == "支出" || s == "消费" || s == "付款" || s == "转出" ||
            s == "expense" || s == "debit" || s == "out" -> TxType.EXPENSE
        s == "收入" || s == "收款" || s == "转入" || s == "退款" ||
            s == "income" || s == "credit" || s == "in" -> TxType.INCOME
        s == "转账" || s == "transfer" -> TxType.TRANSFER
        s.contains("支出") && !s.contains("不计") -> TxType.EXPENSE
        s.contains("收入") && !s.contains("不计") -> TxType.INCOME
        s.contains("转账") -> TxType.TRANSFER
        else -> null
    }
}

private data class ParsedTimestamp(val date: String, val millis: Long)

private val TIMESTAMP_PATTERN = Regex(
    "^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})(?:[ T](\\d{1,2}):(\\d{1,2})(?::(\\d{1,2}))?(?:\\.\\d+)?)?$",
)

private fun parseTimestamp(raw: String): ParsedTimestamp? {
    val text = raw.trim()
        .replace('年', '-').replace('月', '-').replace("日", "")
        .replace(Regex("\\s+"), " ")
    val match = TIMESTAMP_PATTERN.matchEntire(text) ?: return null
    val groups = match.groupValues
    return try {
        val date = LocalDate.of(groups[1].toInt(), groups[2].toInt(), groups[3].toInt())
        val hour = groups[4].takeIf { it.isNotEmpty() }?.toInt() ?: 0
        val minute = groups[5].takeIf { it.isNotEmpty() }?.toInt() ?: 0
        val second = groups[6].takeIf { it.isNotEmpty() }?.toInt() ?: 0
        val dateTime = LocalDateTime.of(date.year, date.monthValue, date.dayOfMonth, hour, minute, second)
        val millis = dateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        ParsedTimestamp(date.toString(), millis)
    } catch (_: Exception) {
        null
    }
}

private fun parseMoney(raw: String): Double? {
    var s = raw.trim()
    if (s.isEmpty()) return null
    s = s.replace("\u00A0", "").replace(" ", "")
        .replace(",", "").replace("，", "")
    for (prefix in listOf("人民币", "CNY", "RMB", "¥", "￥", "+", "?")) {
        if (s.startsWith(prefix, ignoreCase = true)) s = s.substring(prefix.length)
    }
    if (s.endsWith("元")) s = s.dropLast(1)
    if (s.isEmpty()) return null
    return s.toDoubleOrNull()?.takeIf { it.isFinite() }
}

private fun combineNote(vararg parts: String?): String {
    val kept = ArrayList<String>()
    for (part in parts) {
        val value = part?.trim() ?: continue
        if (value.isEmpty() || value == "/" || value == "-" || value == "--") continue
        if (kept.none { it == value }) kept += value
    }
    return kept.joinToString(" ")
}

private fun parseTags(raw: String): List<String> {
    if (raw.isBlank()) return emptyList()
    return raw.split(';', '；', '|', ',').map { it.trim() }.filter { it.isNotEmpty() }
}

private fun isNoiseRow(row: List<String>): Boolean {
    val cells = row.map { it.trim() }
    if (cells.all { it.isEmpty() }) return true
    if (cells.all { c -> c.isEmpty() || c.all { it == '-' || it == '=' || it == '_' || it == ' ' } }) return true
    val joined = cells.joinToString("")
    if (joined.isEmpty()) return true
    if (joined.startsWith("---") || joined.startsWith("===")) return true
    if (joined.contains("明细列表结束")) return true
    return false
}

private fun parseCsvRows(rawCsv: String): List<List<String>> {
    val text = rawCsv.removePrefix("\uFEFF")
    val rows = ArrayList<List<String>>()
    var row = ArrayList<String>()
    val field = StringBuilder()
    var inQuotes = false
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (inQuotes) {
            if (c == '"') {
                if (i + 1 < text.length && text[i + 1] == '"') {
                    field.append('"'); i += 2
                } else {
                    inQuotes = false; i++
                }
            } else {
                field.append(c); i++
            }
            continue
        }
        when (c) {
            '"' -> {
                if (field.isEmpty()) {
                    inQuotes = true
                } else {
                    field.append(c)
                }
                i++
            }
            ',' -> {
                row.add(field.toString()); field.setLength(0); i++
            }
            '\r', '\n' -> {
                if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                row.add(field.toString()); field.setLength(0)
                rows.add(row); row = ArrayList(); i++
            }
            else -> {
                field.append(c); i++
            }
        }
    }
    if (field.isNotEmpty() || row.isNotEmpty()) {
        row.add(field.toString())
        rows.add(row)
    }
    return rows.filter { row -> row.any { it.isNotBlank() } }
}
