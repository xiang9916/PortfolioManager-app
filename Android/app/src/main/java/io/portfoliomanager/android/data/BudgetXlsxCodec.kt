package io.portfoliomanager.android.data

import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.TxType
import org.xml.sax.Attributes
import org.xml.sax.EntityResolver
import org.xml.sax.InputSource
import org.xml.sax.XMLReader
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

/** 导入流水类别：普通收支、互相或单边转账、余额调整、转账手续费。 */
enum class BudgetXlsxTxKind { RECORD, TRANSFER, ADJUSTMENT, FEE }

/** 一条从 Budget.xlsx 解析出、尚未绑定本地数据库 id 的流水。 */
data class BudgetXlsxTransaction(
    val kind: BudgetXlsxTxKind,
    val uuid: String,
    val txType: TxType,
    /** 账户在 Accounts 表中的 uuid；null 表示需要仓库回退到默认账户。 */
    val accountUuid: String?,
    /** 原始账户名提示（Orphan 记录回退匹配用）。 */
    val accountNameHint: String? = null,
    val toAccountUuid: String? = null,
    val categoryUuid: String? = null,
    val amount: Double,
    val currency: String,
    val toAmount: Double? = null,
    val toCurrency: String? = null,
    val date: String,
    val timestampMillis: Long,
    val note: String = "",
    val tags: List<String> = emptyList(),
    val subcategory: String? = null,
    val updatedAt: Long = 0L,
)

/** 一次完整解析的结果；不包含任何 SQLite 写入副作用。 */
data class BudgetXlsxParseResult(
    val accounts: List<Account>,
    val categories: List<Category>,
    val transactions: List<BudgetXlsxTransaction>,
    val invalidSkipped: Int,
    val warnings: List<String>,
)

/**
 * 原生 iOS 记账本（Budget.xlsx，format_id=com.budget.portable-xlsx）解析器。
 * 仅依赖 JDK/Android stdlib：ZipInputStream + SAXParserFactory（JVM 单测与 Android API 26+ 同源）。
 */
object BudgetXlsxCodec {
    private const val MANIFEST_FORMAT_ID = "com.budget.portable-xlsx"
    private const val DEFAULT_ACCOUNT_COLOR = "#5553A6"
    private const val DEFAULT_CATEGORY_COLOR = "#5553A6"
    private const val MAX_ENTRY_BYTES = 64 * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 128 * 1024 * 1024
    private const val REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    fun parse(bytes: ByteArray, now: Long = System.currentTimeMillis()): BudgetXlsxParseResult {
        try {
            val entries = readNeededEntries(bytes)
            val workbookXml = entries["xl/workbook.xml"]
                ?: throw IllegalArgumentException("不是有效的 Budget.xlsx：缺少 xl/workbook.xml")
            val relsXml = entries["xl/_rels/workbook.xml.rels"]
            val sheetRelIds = parseWorkbookSheets(workbookXml)
            val relTargets = relsXml?.let(::parseRelationships) ?: emptyMap()
            val sheetTargets = LinkedHashMap<String, String>()
            for ((name, relId) in sheetRelIds) {
                val target = relTargets[relId] ?: continue
                sheetTargets[name] = target
            }
            val reader = WorkbookReader(entries, sheetTargets)

            val manifestRows = reader.rawSheet("_Manifest") ?: emptyList()
            val manifestFormat = manifestValue(manifestRows, "format_id")
            val recordsTable = reader.table("Records")
            val recordsLooksValid = recordsTable != null && (
                recordsTable.hasHeader("source_uid") ||
                    recordsTable.hasHeader("record_type") ||
                    (recordsTable.hasHeader("收支") && recordsTable.hasHeader("金额") && recordsTable.hasHeader("日期"))
                )
            if (!manifestFormat.equals(MANIFEST_FORMAT_ID, ignoreCase = true) && !recordsLooksValid) {
                throw IllegalArgumentException(
                    "不是受支持的 iOS 记账本（Budget.xlsx）工作簿：缺少 _Manifest.format_id=com.budget.portable-xlsx，且 Records 表头不符合 Budget.app 格式",
                )
            }

            val baseCurrency = (manifestValue(manifestRows, "base_currency")
                ?: manifestValue(manifestRows, "default_currency")
                ?: manifestValue(manifestRows, "currency")
                ?: "CNY").trim().uppercase(Locale.ROOT).ifEmpty { "CNY" }
            val warnings = ArrayList<String>()
            var invalidSkipped = 0

            // ---- Accounts ----
            val importedAccounts = ArrayList<Account>()
            val accountUuidBySourceUid = HashMap<String, String>()
            val accountUuidByName = HashMap<String, String>()
            val accountsTable = reader.table("Accounts")
            accountsTable?.rows?.forEachIndexed { index, row ->
                val sourceUid = accountsTable.cell(row, "source_uid").trim()
                    .ifBlank { "row-${index + 2}" }
                val bankName = accountsTable.cell(row, "bank_name").trim()
                val name = accountsTable.firstNonBlank(row, "name", "bank_name").ifBlank { "未命名账户" }
                val currency = accountsTable.cell(row, "currency").trim()
                    .uppercase(Locale.ROOT).ifEmpty { baseCurrency }
                val rawAccountType = parseInt(accountsTable.cell(row, "account_type"))
                val isCredit = rawAccountType == 0
                val type = if (isCredit) AccountType.CREDIT else inferAssetAccountType(name, bankName)
                val creditLimit: Double?
                val initialBalance: Double
                if (isCredit) {
                    creditLimit = parseDouble(accountsTable.cell(row, "credit_limit"))?.takeIf { it > 0.0 }
                    initialBalance = -(parseDouble(accountsTable.cell(row, "liability")) ?: 0.0)
                } else {
                    creditLimit = null
                    initialBalance = parseDouble(accountsTable.cell(row, "credit_limit")) ?: 0.0
                }
                val includeInAssets = parseBool(accountsTable.cell(row, "in_assets"), default = true)
                val cardId = accountsTable.cell(row, "card_id").trim()
                val cardTail = if (cardId.length > 8) cardId.takeLast(4) else cardId
                val colorHex = normalizeHexColor(accountsTable.cell(row, "color_hex"), DEFAULT_ACCOUNT_COLOR)
                val sortOrder = parseDouble(accountsTable.cell(row, "sort_order"))?.toInt() ?: index
                val updatedAt = parseIsoUtcMillis(accountsTable.cell(row, "modified_at_utc"))
                    ?: parseIsoUtcMillis(accountsTable.cell(row, "created_at_utc"))
                    ?: now
                val status = parseInt(accountsTable.cell(row, "status")) ?: 0
                val uuid = "budget-acc:$sourceUid"
                importedAccounts += Account(
                    id = 0L,
                    uuid = uuid,
                    name = name,
                    type = type,
                    currency = currency,
                    initialBalance = initialBalance,
                    creditLimit = creditLimit,
                    colorHex = colorHex,
                    sortOrder = sortOrder,
                    archived = parseBool(accountsTable.cell(row, "archived"), default = false),
                    updatedAt = updatedAt,
                    deletedAt = if (status != 0) updatedAt else null,
                    cardTail = cardTail,
                    includeInAssets = includeInAssets,
                )
                accountUuidBySourceUid[sourceUid] = uuid
                if (name.isNotEmpty()) {
                    accountUuidByName.putIfAbsent(name.trim().lowercase(Locale.ROOT), uuid)
                }
            }

            // ---- Categories ----
            val categoryRows = ArrayList<CategorySourceRow>()
            val categoriesTable = reader.table("Categories")
            categoriesTable?.rows?.forEachIndexed { index, row ->
                val sourceUid = categoriesTable.cell(row, "source_uid").trim()
                    .ifBlank { "row-${index + 2}" }
                val rawName = categoriesTable.firstNonBlank(row, "name", "category_name")
                if (rawName.isEmpty()) return@forEachIndexed
                val rawIncome = categoriesTable.firstNonBlank(row, "is_income", "income")
                val isIncome = if (rawIncome.isNotEmpty()) {
                    parseBool(rawIncome, default = false)
                } else {
                    val rawType = categoriesTable.firstNonBlank(row, "type", "kind", "收支").lowercase(Locale.ROOT)
                    rawType == "income" || rawType == "收入"
                }
                val colorHex = normalizeHexColor(categoriesTable.cell(row, "color_hex"), DEFAULT_CATEGORY_COLOR)
                val iconName = categoriesTable.firstNonBlank(row, "icon_name", "icon_key", "icon")
                val status = parseInt(categoriesTable.cell(row, "status")) ?: 0
                val updatedAt = parseIsoUtcMillis(categoriesTable.cell(row, "modified_at_utc"))
                    ?: parseIsoUtcMillis(categoriesTable.cell(row, "updated_at_utc"))
                    ?: parseIsoUtcMillis(categoriesTable.cell(row, "updated_at"))
                    ?: parseIsoUtcMillis(categoriesTable.cell(row, "created_at_utc"))
                    ?: now
                val sortOrder = parseDouble(categoriesTable.cell(row, "sort_order"))
                categoryRows += CategorySourceRow(
                    sourceUid = sourceUid,
                    name = rawName.trim(),
                    isIncome = isIncome,
                    colorHex = colorHex,
                    iconKey = mapCategoryIcon(iconName, rawName),
                    sortOrder = sortOrder,
                    updatedAt = updatedAt,
                    active = status == 0,
                    rowIndex = index,
                )
            }

            val categories = ArrayList<Category>()
            val categoryUuidBySourceUid = HashMap<String, String>()
            val canonicalCategoryByKey = HashMap<Pair<String, Boolean>, Category>()
            val groupedCategories = LinkedHashMap<Pair<String, Boolean>, MutableList<CategorySourceRow>>()
            for (row in categoryRows) {
                val key = row.name.trim().lowercase(Locale.ROOT) to row.isIncome
                groupedCategories.getOrPut(key) { ArrayList() }.add(row)
            }
            var canonicalIndex = 0
            for ((key, rows) in groupedCategories) {
                val activeRow = rows.firstOrNull { it.active }
                val canonicalRow = activeRow ?: rows.first()
                val deletedAt = if (activeRow == null) canonicalRow.updatedAt else null
                val category = Category(
                    id = 0L,
                    uuid = "budget-cat:${canonicalRow.sourceUid}",
                    name = canonicalRow.name,
                    txType = if (canonicalRow.isIncome) TxType.INCOME else TxType.EXPENSE,
                    iconKey = canonicalRow.iconKey,
                    colorHex = canonicalRow.colorHex,
                    sortOrder = canonicalRow.sortOrder?.toInt() ?: canonicalIndex,
                    isPreset = false,
                    updatedAt = canonicalRow.updatedAt,
                    deletedAt = deletedAt,
                    cardBgHex = pastelFromHex(canonicalRow.colorHex),
                )
                categories += category
                canonicalCategoryByKey[key] = category
                for (row in rows) {
                    categoryUuidBySourceUid[row.sourceUid] = category.uuid
                }
                canonicalIndex++
            }

            // ---- Ledgers count (used to attach ledger_name tags) ----
            val ledgerCount = reader.table("Ledgers")?.rows?.size ?: 0

            // ---- Records ----
            val importedTransactions = ArrayList<BudgetXlsxTransaction>()
            val transactionsTable = recordsTable
            var recordsSkippedInactive = 0
            if (transactionsTable != null) {
                transactionsTable.rows.forEachIndexed { rowIndex, row ->
                    val status = parseInt(transactionsTable.cell(row, "status")) ?: 0
                    val dependencyOnly = parseBool(transactionsTable.cell(row, "dependency_only"), default = false)
                    if (status != 0 || dependencyOnly) {
                        recordsSkippedInactive++
                        return@forEachIndexed
                    }
                    val sourceUid = transactionsTable.cell(row, "source_uid").trim()
                    val dateRaw = transactionsTable.firstNonBlank(row, "日期", "date")
                    val occurredRaw = transactionsTable.cell(row, "occurred_at_utc").trim()
                    val timeRaw = transactionsTable.firstNonBlank(row, "时间", "time")
                    val date = normalizeDate(dateRaw)
                        ?: dateRaw.takeIf { it.isNotBlank() }
                        ?: occurredRaw.take(10).takeIf { it.isNotBlank() }
                    if (date.isNullOrBlank()) {
                        invalidSkipped++
                        warnings += "跳过缺少日期的记录（source_uid=$sourceUid）"
                        return@forEachIndexed
                    }
                    val timestampMillis = parseIsoUtcMillis(occurredRaw)
                        ?: parseLocalDateTime(dateRaw.ifBlank { date }, timeRaw)
                        ?: 0L
                    val originalAmount = parseDouble(transactionsTable.cell(row, "original_amount"))
                        ?: parseMoneyString(transactionsTable.cell(row, "金额"))
                        ?: parseMoneyString(transactionsTable.cell(row, "amount"))
                    if (originalAmount == null || !originalAmount.isFinite()) {
                        invalidSkipped++
                        warnings += "跳过金额无法解析的记录（source_uid=$sourceUid）"
                        return@forEachIndexed
                    }
                    val currency = transactionsTable.firstNonBlank(row, "original_currency", "货币", "currency")
                        .trim().uppercase(Locale.ROOT).ifEmpty { baseCurrency }
                    val rawRecordType = transactionsTable.firstNonBlank(row, "record_type")
                        .trim().lowercase(Locale.ROOT)
                    val flowRaw = transactionsTable.cell(row, "收支").trim()
                    val recordType = when (rawRecordType) {
                        "expense", "income", "refund", "reimbursement" -> rawRecordType
                        else -> mapFlowToRecordType(rawRecordType).ifEmpty { mapFlowToRecordType(flowRaw) }
                    }
                    val txType: TxType
                    var amount = originalAmount
                    val tags = ArrayList<String>()
                    for (tag in splitTags(transactionsTable.cell(row, "标签"))) addTag(tags, tag)
                    val ledgerName = transactionsTable.cell(row, "ledger_name").trim()
                    if (ledgerCount > 1 && ledgerName.isNotEmpty()) addTag(tags, ledgerName)
                    when (recordType) {
                        "expense" -> txType = TxType.EXPENSE
                        "income" -> txType = TxType.INCOME
                        "refund" -> {
                            txType = TxType.EXPENSE
                            amount = -kotlin.math.abs(originalAmount)
                            addTag(tags, "退款")
                        }
                        "reimbursement" -> {
                            txType = TxType.EXPENSE
                            amount = -kotlin.math.abs(originalAmount)
                            addTag(tags, "报销")
                        }
                        else -> {
                            invalidSkipped++
                            warnings += "跳过无法识别的记录类型「${rawRecordType.ifEmpty { flowRaw }}」（source_uid=$sourceUid）"
                            return@forEachIndexed
                        }
                    }
                    val accountIdRaw = transactionsTable.cell(row, "account_id").trim()
                    val rawAccountName = transactionsTable.firstNonBlank(row, "account_name", "账户")
                    var accountUuid = accountUuidBySourceUid[accountIdRaw]
                    if (accountUuid == null && rawAccountName.isNotEmpty()) {
                        accountUuid = accountUuidByName[rawAccountName.trim().lowercase(Locale.ROOT)]
                    }
                    if (accountUuid == null) {
                        warnings += "记录 ${sourceUid.ifBlank { "row-${rowIndex + 2}" }} 缺少可匹配账户，将使用默认账户"
                    }
                    val categoryIdRaw = transactionsTable.cell(row, "category_id").trim()
                    var categoryUuid = categoryUuidBySourceUid[categoryIdRaw]
                    if (categoryUuid == null) {
                        val rawCategoryName = transactionsTable.firstNonBlank(row, "category_name", "分类")
                        if (rawCategoryName.isNotEmpty()) {
                            categoryUuid = canonicalCategoryByKey[
                                rawCategoryName.trim().lowercase(Locale.ROOT) to (txType == TxType.INCOME)
                            ]?.uuid
                        }
                    }
                    val subcategory = transactionsTable.firstNonBlank(row, "subcategory_name", "子分类")
                        .trim().ifEmpty { null }
                    val note = transactionsTable.firstNonBlank(row, "note", "备注").trim()
                    val uuid = if (sourceUid.isNotEmpty()) {
                        "budget-rec:$sourceUid"
                    } else {
                        "budget-rec:auto-${hashSuffix(
                            date,
                            originalAmount.toString(),
                            accountIdRaw,
                            rawAccountName,
                            categoryIdRaw,
                            note,
                            rowIndex.toString(),
                        )}"
                    }
                    val updatedAt = parseIsoUtcMillis(transactionsTable.cell(row, "modified_at_utc"))
                        ?: parseIsoUtcMillis(transactionsTable.cell(row, "created_at_utc"))
                        ?: timestampMillis
                    importedTransactions += BudgetXlsxTransaction(
                        kind = BudgetXlsxTxKind.RECORD,
                        uuid = uuid,
                        txType = txType,
                        accountUuid = accountUuid,
                        accountNameHint = rawAccountName.ifBlank { null },
                        categoryUuid = categoryUuid,
                        amount = amount,
                        currency = currency,
                        date = date,
                        timestampMillis = timestampMillis,
                        note = note,
                        tags = tags,
                        subcategory = subcategory,
                        updatedAt = updatedAt,
                    )
                }
            }
            if (recordsSkippedInactive > 0) {
                warnings += "Records 中跳过 $recordsSkippedInactive 条已删除或依赖记录"
            }

            // ---- AccountTransactions ----
            val accountTransactionsTable = reader.table("AccountTransactions")
            var atxSkippedInactive = 0
            if (accountTransactionsTable != null) {
                val atxRows = ArrayList<AtxSourceRow>()
                accountTransactionsTable.rows.forEachIndexed { rowIndex, row ->
                    val status = parseInt(accountTransactionsTable.cell(row, "status")) ?: 0
                    val dependencyOnly = parseBool(accountTransactionsTable.cell(row, "dependency_only"), default = false)
                    if (status != 0 || dependencyOnly) {
                        atxSkippedInactive++
                        return@forEachIndexed
                    }
                    val sourceUid = accountTransactionsTable.cell(row, "source_uid").trim()
                    val accountIdRaw = accountTransactionsTable.cell(row, "account_id").trim()
                    val accountNameRaw = accountTransactionsTable.firstNonBlank(row, "account_name", "账户")
                    val entryType = accountTransactionsTable.cell(row, "entry_type").trim().lowercase(Locale.ROOT)
                    val isIncome = parseBool(accountTransactionsTable.cell(row, "is_income"), default = false)
                    val isRepayment = parseBool(accountTransactionsTable.cell(row, "is_repayment"), default = false)
                    val originalAmount = parseDouble(accountTransactionsTable.cell(row, "original_amount"))
                        ?: parseMoneyString(accountTransactionsTable.cell(row, "金额"))
                        ?: parseMoneyString(accountTransactionsTable.cell(row, "amount"))
                    val currency = accountTransactionsTable.firstNonBlank(row, "original_currency", "currency", "货币")
                        .trim().uppercase(Locale.ROOT).ifEmpty { baseCurrency }
                    val dateRaw = accountTransactionsTable.firstNonBlank(row, "日期", "date")
                    val occurredRaw = accountTransactionsTable.cell(row, "occurred_at_utc").trim()
                    val date = normalizeDate(dateRaw)
                        ?: dateRaw.takeIf { it.isNotBlank() }
                        ?: occurredRaw.take(10).takeIf { it.isNotBlank() }
                    val timestampMillis = parseIsoUtcMillis(occurredRaw)
                        ?: parseLocalDateTime(dateRaw.ifBlank { date.orEmpty() }, accountTransactionsTable.firstNonBlank(row, "时间", "time"))
                        ?: 0L
                    atxRows += AtxSourceRow(
                        rowIndex = rowIndex,
                        sourceUid = sourceUid,
                        accountIdRaw = accountIdRaw,
                        accountNameRaw = accountNameRaw,
                        entryType = entryType,
                        isIncome = isIncome,
                        isRepayment = isRepayment,
                        originalAmount = originalAmount,
                        currency = currency,
                        date = date,
                        timestampMillis = timestampMillis,
                        note = accountTransactionsTable.firstNonBlank(row, "note", "备注").trim(),
                        counterpartEntryId = accountTransactionsTable.cell(row, "counterpart_entry_id").trim(),
                        outName = resolveCounterpartName(
                            accountTransactionsTable,
                            row,
                            accountUuidBySourceUid,
                            importedAccounts,
                            "out_account_name", "from_account_name", "source_account_name", "out_name", "from_name", "out_account", "转出账户", "对方账户", "counterpart_account_name",
                        ),
                        inName = resolveCounterpartName(
                            accountTransactionsTable,
                            row,
                            accountUuidBySourceUid,
                            importedAccounts,
                            "in_account_name", "to_account_name", "target_account_name", "in_name", "to_name", "in_account", "转入账户", "对方账户", "counterpart_account_name",
                        ),
                        updatedAt = parseIsoUtcMillis(accountTransactionsTable.cell(row, "modified_at_utc"))
                            ?: parseIsoUtcMillis(accountTransactionsTable.cell(row, "created_at_utc")),
                    )
                }
                if (atxSkippedInactive > 0) {
                    warnings += "AccountTransactions 中跳过 $atxSkippedInactive 条已删除或依赖记录"
                }

                val rowsBySourceUid = LinkedHashMap<String, AtxSourceRow>()
                for (row in atxRows) {
                    if (row.sourceUid.isNotEmpty() && !rowsBySourceUid.containsKey(row.sourceUid)) {
                        rowsBySourceUid[row.sourceUid] = row
                    }
                }
                val processedSourceUids = HashSet<String>()
                var feeCategoryUuid: String? = null
                fun feeCategoryUuid(): String {
                    feeCategoryUuid?.let { return it }
                    val existing = categories.firstOrNull {
                        it.txType == TxType.EXPENSE && it.name.trim() == "手续费" && it.deletedAt == null
                    } ?: categories.firstOrNull {
                        it.txType == TxType.EXPENSE && it.name.trim() == "手续费"
                    }
                    if (existing != null) {
                        feeCategoryUuid = existing.uuid
                        return existing.uuid
                    }
                    val created = Category(
                        id = 0L,
                        uuid = "budget-cat:fee",
                        name = "手续费",
                        txType = TxType.EXPENSE,
                        iconKey = mapCategoryIcon("", "手续费"),
                        colorHex = DEFAULT_CATEGORY_COLOR,
                        sortOrder = categories.size,
                        isPreset = false,
                        updatedAt = now,
                        deletedAt = null,
                        cardBgHex = pastelFromHex(DEFAULT_CATEGORY_COLOR),
                    )
                    categories += created
                    canonicalCategoryByKey["手续费" to false] = created
                    feeCategoryUuid = created.uuid
                    return created.uuid
                }

                for (row in atxRows) {
                    if (row.sourceUid.isNotEmpty() && row.sourceUid in processedSourceUids) continue
                    val amount = row.originalAmount
                    when (row.entryType) {
                        "transfer" -> {
                            val counterpart = row.counterpartEntryId.takeIf { it.isNotEmpty() }?.let { rowsBySourceUid[it] }
                            val isMutual = counterpart != null &&
                                counterpart.entryType == "transfer" &&
                                counterpart.counterpartEntryId == row.sourceUid &&
                                counterpart.sourceUid != row.sourceUid
                            if (counterpart != null && isMutual) {
                                processedSourceUids += row.sourceUid
                                processedSourceUids += counterpart.sourceUid
                                if (amount == null || !amount.isFinite()) {
                                    invalidSkipped++
                                    warnings += "跳过金额无法解析的互相转账（source_uid=${row.sourceUid}）"
                                    continue
                                }
                                val pair = listOf(row, counterpart)
                                val outLeg = pair.firstOrNull { !it.isIncome } ?: row
                                val inLeg = pair.firstOrNull { it.isIncome && it !== outLeg } ?: counterpart
                                val outAmount = outLeg.originalAmount
                                val inAmount = inLeg.originalAmount
                                if (outAmount == null || !outAmount.isFinite() || inAmount == null || !inAmount.isFinite()) {
                                    invalidSkipped++
                                    warnings += "跳过金额无法解析的互相转账（source_uid=${outLeg.sourceUid}）"
                                    continue
                                }
                                if (outLeg.accountIdRaw.isEmpty()) {
                                    invalidSkipped++
                                    warnings += "跳过缺少主账户的互相转账（source_uid=${outLeg.sourceUid}）"
                                    continue
                                }
                                val outAccountUuid = accountUuidBySourceUid[outLeg.accountIdRaw]
                                val inAccountUuid = accountUuidBySourceUid[inLeg.accountIdRaw]
                                if (outAccountUuid == null) {
                                    warnings += "互相转账 ${outLeg.sourceUid} 的账户未找到，将使用默认账户"
                                }
                                if (inAccountUuid == null) {
                                    warnings += "互相转账 ${inLeg.sourceUid} 的转入账户未找到，将使用默认账户"
                                }
                                val tags = if (outLeg.isRepayment || inLeg.isRepayment) listOf("还款") else emptyList()
                                importedTransactions += BudgetXlsxTransaction(
                                    kind = BudgetXlsxTxKind.TRANSFER,
                                    uuid = "budget-xfer:${outLeg.sourceUid}",
                                    txType = TxType.TRANSFER,
                                    accountUuid = outAccountUuid,
                                    accountNameHint = outLeg.accountNameRaw.ifBlank { null },
                                    toAccountUuid = inAccountUuid,
                                    amount = outAmount,
                                    currency = outLeg.currency,
                                    toAmount = inAmount,
                                    toCurrency = inLeg.currency,
                                    date = outLeg.date ?: inLeg.date ?: "",
                                    timestampMillis = outLeg.timestampMillis,
                                    note = outLeg.note.ifBlank { inLeg.note }.trim(),
                                    tags = tags,
                                    updatedAt = outLeg.updatedAt ?: inLeg.updatedAt ?: outLeg.timestampMillis,
                                )
                            } else {
                                if (row.sourceUid.isNotEmpty()) processedSourceUids += row.sourceUid
                                if (row.accountIdRaw.isEmpty()) {
                                    invalidSkipped++
                                    warnings += "跳过缺少主账户的单边转账（source_uid=${row.sourceUid}）"
                                    continue
                                }
                                if (amount == null || !amount.isFinite()) {
                                    invalidSkipped++
                                    warnings += "跳过金额无法解析的单边转账（source_uid=${row.sourceUid}）"
                                    continue
                                }
                                val accountUuid = accountUuidBySourceUid[row.accountIdRaw]
                                if (accountUuid == null) {
                                    warnings += "单边转账 ${row.sourceUid} 的账户未找到，将使用默认账户"
                                }
                                val signedAmount = if (row.isIncome) -amount else amount
                                val note = row.note.ifBlank {
                                    if (row.isIncome) {
                                        "转入（来源：${row.outName.ifBlank { "未知账户" }}）"
                                    } else {
                                        "转出（去向：${row.inName.ifBlank { "未知账户" }}）"
                                    }
                                }
                                val uid = row.sourceUid.ifBlank { "row-${row.rowIndex + 2}" }
                                importedTransactions += BudgetXlsxTransaction(
                                    kind = BudgetXlsxTxKind.TRANSFER,
                                    uuid = "budget-atx:$uid",
                                    txType = TxType.TRANSFER,
                                    accountUuid = accountUuid,
                                    accountNameHint = row.accountNameRaw.ifBlank { null },
                                    toAccountUuid = null,
                                    amount = signedAmount,
                                    currency = row.currency,
                                    date = row.date ?: "",
                                    timestampMillis = row.timestampMillis,
                                    note = note.trim(),
                                    tags = listOf(if (row.isRepayment) "还款" else "单边转账"),
                                    updatedAt = row.updatedAt ?: row.timestampMillis,
                                )
                            }
                        }
                        "balance_adjustment" -> {
                            if (row.sourceUid.isNotEmpty()) processedSourceUids += row.sourceUid
                            if (row.accountIdRaw.isEmpty()) {
                                invalidSkipped++
                                warnings += "跳过缺少主账户的余额调整（source_uid=${row.sourceUid}）"
                                continue
                            }
                            if (amount == null || !amount.isFinite()) {
                                invalidSkipped++
                                warnings += "跳过金额无法解析的余额调整（source_uid=${row.sourceUid}）"
                                continue
                            }
                            val accountUuid = accountUuidBySourceUid[row.accountIdRaw]
                            if (accountUuid == null) {
                                warnings += "余额调整 ${row.sourceUid} 的账户未找到，将使用默认账户"
                            }
                            val uid = row.sourceUid.ifBlank { "row-${row.rowIndex + 2}" }
                            importedTransactions += BudgetXlsxTransaction(
                                kind = BudgetXlsxTxKind.ADJUSTMENT,
                                uuid = "budget-atx:$uid",
                                txType = TxType.TRANSFER,
                                accountUuid = accountUuid,
                                accountNameHint = row.accountNameRaw.ifBlank { null },
                                toAccountUuid = null,
                                amount = if (row.isIncome) -amount else amount,
                                currency = row.currency,
                                date = row.date ?: "",
                                timestampMillis = row.timestampMillis,
                                note = row.note.ifBlank { "余额调整" }.trim(),
                                tags = listOf("余额调整"),
                                updatedAt = row.updatedAt ?: row.timestampMillis,
                            )
                        }
                        "fee" -> {
                            if (row.sourceUid.isNotEmpty()) processedSourceUids += row.sourceUid
                            if (row.accountIdRaw.isEmpty()) {
                                invalidSkipped++
                                warnings += "跳过缺少主账户的转账手续费（source_uid=${row.sourceUid}）"
                                continue
                            }
                            if (amount == null || !amount.isFinite()) {
                                invalidSkipped++
                                warnings += "跳过金额无法解析的转账手续费（source_uid=${row.sourceUid}）"
                                continue
                            }
                            val accountUuid = accountUuidBySourceUid[row.accountIdRaw]
                            if (accountUuid == null) {
                                warnings += "转账手续费 ${row.sourceUid} 的账户未找到，将使用默认账户"
                            }
                            val uid = row.sourceUid.ifBlank { "row-${row.rowIndex + 2}" }
                            importedTransactions += BudgetXlsxTransaction(
                                kind = BudgetXlsxTxKind.FEE,
                                uuid = "budget-atx:$uid",
                                txType = TxType.EXPENSE,
                                accountUuid = accountUuid,
                                accountNameHint = row.accountNameRaw.ifBlank { null },
                                categoryUuid = feeCategoryUuid(),
                                amount = amount,
                                currency = row.currency,
                                date = row.date ?: "",
                                timestampMillis = row.timestampMillis,
                                note = row.note.ifBlank { "转账手续费" }.trim(),
                                tags = listOf("手续费"),
                                updatedAt = row.updatedAt ?: row.timestampMillis,
                            )
                        }
                        else -> {
                            if (row.sourceUid.isNotEmpty()) processedSourceUids += row.sourceUid
                            invalidSkipped++
                            warnings += "跳过未知的账户流水类型「${row.entryType}」（source_uid=${row.sourceUid}）"
                        }
                    }
                }
            }

            // ---- Loans (informational warning only) ----
            val loanCount = reader.table("Loans")?.rows?.size ?: 0
            if (loanCount > 0) {
                warnings += "检测到 $loanCount 条借贷记录（安卓端暂未包含独立借贷模块，已跳过未写入流水）"
            }

            return BudgetXlsxParseResult(
                accounts = importedAccounts,
                categories = categories,
                transactions = importedTransactions,
                invalidSkipped = invalidSkipped,
                warnings = warnings,
            )
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            throw IllegalArgumentException("无法解析 Budget.xlsx：${e.message ?: e::class.java.simpleName}", e)
        }
    }

    // ---- ZIP / OOXML ----

    private fun readNeededEntries(bytes: ByteArray): Map<String, ByteArray> {
        if (bytes.isEmpty()) throw IllegalArgumentException("Budget.xlsx 文件为空")
        val entries = LinkedHashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = normalizeEntryName(entry.name)
                if (entry.isDirectory || !isNeededEntry(name)) continue
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                while (true) {
                    val read = zip.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_TOTAL_BYTES || out.size() + read > MAX_ENTRY_BYTES) {
                        throw IllegalArgumentException("Budget.xlsx 内容过大")
                    }
                    out.write(buffer, 0, read)
                }
                entries[name] = out.toByteArray()
            }
        }
        if (entries.isEmpty()) {
            throw IllegalArgumentException("不是有效的 .xlsx 文件：未找到 xl/workbook.xml")
        }
        return entries
    }

    private fun normalizeEntryName(raw: String): String {
        var name = raw.replace('\\', '/').trimStart('/')
        while (name.contains("//")) name = name.replace("//", "/")
        return name
    }

    private fun isNeededEntry(name: String): Boolean =
        name == "xl/workbook.xml" ||
            name == "xl/_rels/workbook.xml.rels" ||
            name == "xl/sharedStrings.xml" ||
            (name.startsWith("xl/worksheets/") && name.endsWith(".xml"))

    private fun parseWorkbookSheets(xml: ByteArray): List<Pair<String, String>> {
        val result = ArrayList<Pair<String, String>>()
        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                if (elementName(localName, qName) != "sheet") return
                val name = attribute(attributes, "name") ?: return
                val relId = attributeByLocalName(attributes, "id") ?: attribute(attributes, "r:id") ?: return
                result += name to relId
            }
        }
        parseXml(xml, handler)
        return result
    }

    private fun parseRelationships(xml: ByteArray): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                if (elementName(localName, qName) != "Relationship") return
                val id = attribute(attributes, "Id") ?: attribute(attributes, "id") ?: return
                val target = attribute(attributes, "Target") ?: attribute(attributes, "target") ?: return
                result[id] = normalizeSheetTarget(target)
            }
        }
        parseXml(xml, handler)
        return result
    }

    private fun normalizeSheetTarget(raw: String): String {
        val target = raw.trim().replace('\\', '/').trimStart('/')
        val normalized = if (target.startsWith("xl/")) target else "xl/$target"
        val builder = StringBuilder()
        for (part in normalized.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (builder.isNotEmpty()) {
                    val last = builder.lastIndexOf("/")
                    if (last >= 0) builder.setLength(last) else builder.setLength(0)
                }
                else -> {
                    if (builder.isNotEmpty()) builder.append('/')
                    builder.append(part)
                }
            }
        }
        return builder.toString()
    }

    private fun parseSharedStrings(xml: ByteArray): List<String> {
        val strings = ArrayList<String>()
        val handler = object : DefaultHandler() {
            private val current = StringBuilder()
            private var inSi = false
            private var inText = false
            private var phoneticDepth = 0

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                when (elementName(localName, qName)) {
                    "si" -> {
                        inSi = true
                        current.setLength(0)
                    }
                    "rPh" -> if (inSi) phoneticDepth++
                    "t" -> if (inSi && phoneticDepth == 0) inText = true
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inSi && inText && phoneticDepth == 0) current.append(ch, start, length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                when (elementName(localName, qName)) {
                    "t" -> inText = false
                    "rPh" -> if (phoneticDepth > 0) phoneticDepth--
                    "si" -> {
                        strings += current.toString()
                        current.setLength(0)
                        inSi = false
                        inText = false
                    }
                }
            }
        }
        parseXml(xml, handler)
        return strings
    }

    private fun parseWorksheet(xml: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rows = ArrayList<List<String>>()
        val handler = object : DefaultHandler() {
            private var currentCells: MutableList<String>? = null
            private var nextColumn = 0
            private var cellColumn = 0
            private var cellType = ""
            private var inCell = false
            private var inValue = false
            private var inInline = false
            private var inInlineText = false
            private val valueBuffer = StringBuilder()
            private val inlineBuffer = StringBuilder()

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                when (elementName(localName, qName)) {
                    "row" -> {
                        currentCells = ArrayList()
                        nextColumn = 0
                    }
                    "c" -> {
                        val cells = currentCells ?: ArrayList<String>().also { currentCells = it }
                        val reference = attribute(attributes, "r").orEmpty()
                        val column = columnIndexFromReference(reference) ?: nextColumn
                        cellColumn = column
                        nextColumn = column + 1
                        cellType = attribute(attributes, "t").orEmpty().trim()
                        valueBuffer.setLength(0)
                        inlineBuffer.setLength(0)
                        inCell = true
                        inValue = false
                        inInline = false
                        inInlineText = false
                        while (cells.size <= cellColumn) cells.add("")
                    }
                    "v" -> if (inCell) inValue = true
                    "is" -> if (inCell) inInline = true
                    "t" -> if (inInline) inInlineText = true
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inValue) valueBuffer.append(ch, start, length)
                else if (inInlineText) inlineBuffer.append(ch, start, length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                when (elementName(localName, qName)) {
                    "v" -> inValue = false
                    "t" -> if (inInline) inInlineText = false
                    "is" -> inInline = false
                    "c" -> {
                        if (inCell) {
                            val rawValue = valueBuffer.toString()
                            val value = when (cellType) {
                                "inlineStr" -> inlineBuffer.toString()
                                "s" -> rawValue.trim().toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: ""
                                "b" -> if (rawValue.trim().equals("1", ignoreCase = true) ||
                                    rawValue.trim().equals("true", ignoreCase = true)
                                ) "true" else "false"
                                else -> rawValue
                            }
                            val cells = currentCells ?: ArrayList<String>().also { currentCells = it }
                            while (cells.size <= cellColumn) cells.add("")
                            cells[cellColumn] = value
                        }
                        inCell = false
                        inValue = false
                        inInline = false
                        inInlineText = false
                    }
                    "row" -> {
                        val cells = currentCells
                        if (cells != null) rows += cells
                        currentCells = null
                        nextColumn = 0
                    }
                }
            }
        }
        parseXml(xml, handler)
        return rows
    }

    private fun parseXml(xml: ByteArray, handler: DefaultHandler) {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = true
        for ((feature, value) in listOf(
            "http://apache.org/xml/features/disallow-doctype-decl" to true,
            "http://xml.org/sax/features/external-general-entities" to false,
            "http://xml.org/sax/features/external-parameter-entities" to false,
            "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
            "http://javax.xml.XMLConstants/feature/secure-processing" to true,
        )) {
            runCatching { factory.setFeature(feature, value) }
        }
        val parser = factory.newSAXParser()
        val reader: XMLReader = parser.xmlReader
        runCatching { reader.setProperty("http://javax.xml.XMLConstants/property/accessExternalDTD", "") }
        runCatching { reader.setProperty("http://javax.xml.XMLConstants/property/accessExternalSchema", "") }
        reader.contentHandler = handler
        reader.errorHandler = handler
        reader.entityResolver = EntityResolver { _, _ -> InputSource(StringReader("")) }
        reader.parse(InputSource(ByteArrayInputStream(xml)))
    }

    private fun elementName(localName: String?, qName: String?): String =
        if (!localName.isNullOrEmpty()) localName else qName.orEmpty().substringAfter(':')

    private fun attribute(attributes: Attributes, name: String): String? {
        val direct = attributes.getValue(name)
        if (direct != null) return direct
        for (i in 0 until attributes.length) {
            if (attributes.getLocalName(i) == name || attributes.getQName(i) == name) {
                return attributes.getValue(i)
            }
        }
        return null
    }

    private fun attributeByLocalName(attributes: Attributes, name: String): String? {
        for (i in 0 until attributes.length) {
            if (attributes.getLocalName(i) == name) return attributes.getValue(i)
        }
        return null
    }

    private fun columnIndexFromReference(reference: String): Int? {
        if (reference.isEmpty()) return null
        var column = 0
        var sawLetter = false
        for (ch in reference) {
            val upper = ch.uppercaseChar()
            if (upper in 'A'..'Z') {
                column = column * 26 + (upper - 'A' + 1)
                sawLetter = true
            } else {
                break
            }
        }
        return if (sawLetter) column - 1 else null
    }

    private class WorkbookReader(
        private val entries: Map<String, ByteArray>,
        private val sheetTargets: Map<String, String>,
    ) {
        private val sheetCache = HashMap<String, List<List<String>>>()
        private val sharedStrings: List<String> by lazy {
            entries["xl/sharedStrings.xml"]?.let(::parseSharedStrings) ?: emptyList()
        }

        fun rawSheet(name: String): List<List<String>>? {
            val target = sheetTargets[name]
                ?: sheetTargets.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
                ?: return null
            return sheetCache.getOrPut(target) {
                val xml = entries[target] ?: return@getOrPut emptyList()
                parseWorksheet(xml, sharedStrings)
            }
        }

        fun table(name: String): SheetTable? = rawSheet(name)?.let(::toSheetTable)
    }

    private class SheetTable(
        val header: Map<String, Int>,
        val rows: List<List<String>>,
    ) {
        fun col(vararg names: String): Int? =
            names.asSequence().map(::normalizeHeader).firstNotNullOfOrNull { header[it] }

        fun cell(row: List<String>, vararg names: String): String {
            val index = col(*names) ?: return ""
            return cellAt(row, index)
        }

        fun firstNonBlank(row: List<String>, vararg names: String): String =
            names.asSequence().map { cell(row, it).trim() }.firstOrNull { it.isNotEmpty() } ?: ""

        fun hasHeader(vararg names: String): Boolean =
            names.any { header.containsKey(normalizeHeader(it)) }
    }

    private fun toSheetTable(rawRows: List<List<String>>): SheetTable? {
        if (rawRows.isEmpty()) return null
        val headerRow = rawRows.first()
        val header = LinkedHashMap<String, Int>()
        headerRow.forEachIndexed { index, raw ->
            val key = normalizeHeader(raw)
            if (key.isNotEmpty() && !header.containsKey(key)) header[key] = index
        }
        val rows = rawRows.drop(1).filter { row -> row.any { it.isNotBlank() } }
        return SheetTable(header, rows)
    }

    private fun normalizeHeader(raw: String): String =
        raw.removePrefix("\uFEFF").trim().lowercase(Locale.ROOT)

    private fun cellAt(row: List<String>, index: Int): String =
        if (index in row.indices) row[index] else ""

    private fun manifestValue(rawRows: List<List<String>>, key: String): String? {
        if (rawRows.isEmpty()) return null
        val headerRow = rawRows.first()
        val headerIndex = headerRow.indexOfFirst { it.trim().equals(key, ignoreCase = true) }
        if (headerIndex >= 0) {
            val fromData = rawRows.drop(1)
                .mapNotNull { row -> cellAt(row, headerIndex).trim().takeIf { it.isNotEmpty() } }
                .firstOrNull()
            if (fromData != null && fromData.lowercase(Locale.ROOT) !in MANIFEST_KEY_CANDIDATES) {
                return fromData
            }
            val sameRow = cellAt(headerRow, headerIndex + 1).trim()
            if (sameRow.isNotEmpty()) return sameRow
        }
        for (row in rawRows) {
            val index = row.indexOfFirst { it.trim().equals(key, ignoreCase = true) }
            if (index >= 0) {
                for (i in index + 1 until row.size) {
                    val value = row[i].trim()
                    if (value.isNotEmpty()) return value
                }
            }
        }
        return null
    }

    private val MANIFEST_KEY_CANDIDATES = setOf(
        "format_id", "base_currency", "default_currency", "currency", "exported_at",
        "export_version", "created_at", "app_version", "generator",
    )

    // ---- domain mapping helpers ----

    private data class CategorySourceRow(
        val sourceUid: String,
        val name: String,
        val isIncome: Boolean,
        val colorHex: String,
        val iconKey: String,
        val sortOrder: Double?,
        val updatedAt: Long,
        val active: Boolean,
        val rowIndex: Int,
    )

    private data class AtxSourceRow(
        val rowIndex: Int,
        val sourceUid: String,
        val accountIdRaw: String,
        val accountNameRaw: String,
        val entryType: String,
        val isIncome: Boolean,
        val isRepayment: Boolean,
        val originalAmount: Double?,
        val currency: String,
        val date: String?,
        val timestampMillis: Long,
        val note: String,
        val counterpartEntryId: String,
        val outName: String,
        val inName: String,
        val updatedAt: Long?,
    )

    private fun resolveCounterpartName(
        table: SheetTable,
        row: List<String>,
        accountUuidBySourceUid: Map<String, String>,
        accounts: List<Account>,
        vararg columns: String,
    ): String {
        val direct = table.firstNonBlank(row, *columns)
        if (direct.isNotEmpty()) return direct
        val idColumns = when {
            columns.any { it.startsWith("out_") || it.startsWith("from_") || it.startsWith("source_") || it == "转出账户" } ->
                listOf("out_account_id", "from_account_id", "source_account_id", "counterpart_account_id")
            columns.any { it.startsWith("in_") || it.startsWith("to_") || it.startsWith("target_") || it == "转入账户" } ->
                listOf("in_account_id", "to_account_id", "target_account_id", "counterpart_account_id")
            else -> listOf("counterpart_account_id")
        }
        for (idColumn in idColumns) {
            val accountId = table.cell(row, idColumn).trim()
            if (accountId.isEmpty()) continue
            val uuid = accountUuidBySourceUid[accountId] ?: continue
            val name = accounts.firstOrNull { it.uuid == uuid }?.name
            if (!name.isNullOrBlank()) return name
        }
        return ""
    }

    private fun inferAssetAccountType(name: String, bankName: String): AccountType {
        val haystack = "$name $bankName".lowercase(Locale.ROOT)
        fun hasAny(vararg tokens: String): Boolean = tokens.any { haystack.contains(it) }
        return when {
            hasAny("现金", "cash") -> AccountType.CASH
            hasAny("微信", "支付宝", "alipay", "wechat", "pay", "钱包", "wallet") -> AccountType.EWALLET
            hasAny("证券", "券商", "股票", "基金", "投资", "富途", "盈透", "ibkr", "老虎", "长桥", "schwab", "fidelity", "vanguard") ->
                AccountType.BROKERAGE
            else -> AccountType.DEBIT
        }
    }

    private fun mapFlowToRecordType(raw: String): String = when (raw.trim().lowercase(Locale.ROOT)) {
        "支出", "expense" -> "expense"
        "收入", "income" -> "income"
        "退款", "refund" -> "refund"
        "报销", "reimbursement" -> "reimbursement"
        else -> ""
    }

    private fun splitTags(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split(';', '；', '|', ',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun addTag(tags: MutableList<String>, tag: String) {
        val cleaned = tag.trim()
        if (cleaned.isNotEmpty() && !tags.contains(cleaned)) tags += cleaned
    }

    private fun normalizeDate(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val candidate = if (text.length > 10 && text[4] == '-' && (text[10] == 'T' || text[10] == ' ')) {
            text.substring(0, 10)
        } else {
            text
        }
        runCatching { return LocalDate.parse(candidate).toString() }
        for (pattern in listOf("yyyy-M-d", "yyyy/M/d", "yyyy.M.d")) {
            runCatching {
                return LocalDate.parse(candidate, DateTimeFormatter.ofPattern(pattern)).toString()
            }
        }
        return null
    }

    private fun hashSuffix(vararg parts: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(parts.joinToString("|").toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    private const val KNOWN_ICON_KEYS =
        "restaurant,directions_car,shopping_cart,sports_esports,medical_services,home,favorite,flight,more_horiz,payments,card_giftcard,work,trending_up,savings,receipt_long,add_circle"

    private fun mapCategoryIcon(iconName: String, categoryName: String): String {
        val raw = iconName.trim().lowercase(Locale.ROOT)
        if (raw.isNotEmpty()) {
            if (raw in KNOWN_ICON_KEYS.split(',')) return raw
            val fromIcon = when {
                raw.contains("restaurant") || raw.contains("fork") || raw.contains("knife") ||
                    raw.contains("food") || raw.contains("dining") || raw.contains("meal") ||
                    raw.contains("noodle") || raw.contains("cup") || raw.contains("coffee") -> "restaurant"
                raw.contains("airplane") || raw.contains("flight") || raw.contains("plane") -> "flight"
                raw.contains("car") || raw.contains("bus") || raw.contains("tram") || raw.contains("train") ||
                    raw.contains("transport") || raw.contains("taxi") || raw.contains("fuel") ||
                    raw.contains("steering") -> "directions_car"
                raw.contains("cart") || raw.contains("bag") || raw.contains("shopping") || raw.contains("store") ||
                    raw.contains("basket") || raw.contains("tshirt") -> "shopping_cart"
                raw.contains("game") || raw.contains("music") || raw.contains("film") || raw.contains("movie") ||
                    raw.contains("party") || raw.contains("ball") || raw.contains("tv") -> "sports_esports"
                raw.contains("cross") || raw.contains("medical") || raw.contains("pill") || raw.contains("health") ||
                    raw.contains("book") || raw.contains("graduation") || raw.contains("school") -> "medical_services"
                raw.contains("house") || raw.contains("home") || raw.contains("sofa") || raw.contains("bed") ||
                    raw.contains("drop") || raw.contains("water") -> "home"
                raw.contains("giftcard") -> "card_giftcard"
                raw.contains("gift") || raw.contains("heart") || raw.contains("favorite") -> "favorite"
                raw.contains("briefcase") || raw.contains("work") || raw.contains("clock") -> "work"
                raw.contains("chart") || raw.contains("trend") || raw.contains("graph") || raw.contains("percent") ||
                    raw.contains("invest") -> "trending_up"
                raw.contains("banknote") || raw.contains("money") || raw.contains("yen") || raw.contains("yuan") ||
                    raw.contains("wallet") || raw.contains("credit") || raw.contains("card") || raw.contains("pay") -> "payments"
                raw.contains("bank") || raw.contains("coin") || raw.contains("piggy") || raw.contains("savings") -> "savings"
                raw.contains("receipt") || raw.contains("doc") || raw.contains("list") -> "receipt_long"
                raw.contains("more") || raw.contains("ellipsis") || raw.contains("grid") -> "more_horiz"
                else -> null
            }
            if (fromIcon != null) return fromIcon
        }
        val name = categoryName.trim()
        if (name.isNotEmpty()) {
            return when {
                name.contains("餐") || name.contains("食") || name.contains("吃") || name.contains("外卖") || name.contains("咖啡") -> "restaurant"
                name.contains("交通") || name.contains("车") || name.contains("公交") || name.contains("地铁") ||
                    name.contains("打车") || name.contains("加油") || name.contains("停车") -> "directions_car"
                name.contains("购物") || name.contains("买") || name.contains("服饰") || name.contains("数码") ||
                    name.contains("日用") || name.contains("美妆") -> "shopping_cart"
                name.contains("娱乐") || name.contains("玩") || name.contains("电影") || name.contains("游戏") ||
                    name.contains("运动") || name.contains("会员") -> "sports_esports"
                name.contains("医") || name.contains("药") || name.contains("看病") || name.contains("教") ||
                    name.contains("书") || name.contains("课") -> "medical_services"
                name.contains("居家") || name.contains("家") || name.contains("房租") || name.contains("水电") ||
                    name.contains("物业") || name.contains("宽带") -> "home"
                name.contains("人情") || name.contains("礼") || name.contains("红包") || name.contains("份子") -> "favorite"
                name.contains("旅行") || name.contains("旅游") || name.contains("飞") || name.contains("酒店") ||
                    name.contains("门票") -> "flight"
                name.contains("工资") || name.contains("薪") -> "payments"
                name.contains("奖金") || name.contains("年终奖") || name.contains("季度奖") || name.contains("项目奖") -> "card_giftcard"
                name.contains("兼职") || name.contains("稿费") || name.contains("外快") || name.contains("副业") -> "work"
                name.contains("理财") || name.contains("投资") || name.contains("收益") || name.contains("基金") ||
                    name.contains("股票") || name.contains("分红") || name.contains("股息") -> "trending_up"
                name.contains("利息") || name.contains("储蓄") -> "savings"
                name.contains("报销") -> "receipt_long"
                else -> "label"
            }
        }
        return "label"
    }
}

// ---- public value parsers (also exercised directly by JVM unit tests) ----

fun pastelFromHex(hex: String): String {
    val normalized = normalizeHexColor(hex, "#5553A6")
    val r = normalized.substring(1, 3).toInt(16)
    val g = normalized.substring(3, 5).toInt(16)
    val b = normalized.substring(5, 7).toInt(16)
    fun blend(channel: Int): Int =
        kotlin.math.round(channel * 0.14 + 255.0 * 0.86).toInt().coerceIn(0, 255)
    return String.format(Locale.ROOT, "#%02X%02X%02X", blend(r), blend(g), blend(b))
}

fun parseIsoUtcMillis(raw: String?): Long? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    runCatching { return Instant.parse(text).toEpochMilli() }
    runCatching { return OffsetDateTime.parse(text).toInstant().toEpochMilli() }
    val clampedZ = if (text.endsWith("z") || text.endsWith("Z")) {
        text.dropLast(1) + "Z"
    } else {
        text
    }
    runCatching { return Instant.parse(clampedZ).toEpochMilli() }
    runCatching { return OffsetDateTime.parse(clampedZ).toInstant().toEpochMilli() }
    val normalized = text.replace(' ', 'T')
    runCatching { return LocalDateTime.parse(normalized).toInstant(ZoneOffset.UTC).toEpochMilli() }
    runCatching {
        return LocalDateTime.parse(text, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
            .toInstant(ZoneOffset.UTC).toEpochMilli()
    }
    runCatching {
        return LocalDateTime.parse(text, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"))
            .toInstant(ZoneOffset.UTC).toEpochMilli()
    }
    return null
}

fun parseLocalDateTime(dateRaw: String?, timeRaw: String?): Long? {
    val dateText = dateRaw?.trim().orEmpty()
    if (dateText.isEmpty()) return null
    val date = runCatching { LocalDate.parse(dateText) }.getOrNull()
        ?: listOf("yyyy-M-d", "yyyy/M/d", "yyyy.M.d").firstNotNullOfOrNull { pattern ->
            runCatching { LocalDate.parse(dateText, DateTimeFormatter.ofPattern(pattern)) }.getOrNull()
        }
        ?: return null
    val timeText = timeRaw?.trim().orEmpty()
    val time = if (timeText.isEmpty()) {
        LocalTime.MIDNIGHT
    } else {
        runCatching { LocalTime.parse(timeText) }.getOrNull()
            ?: listOf("H:mm", "H:mm:ss", "H:mm:ss.SSS").firstNotNullOfOrNull { pattern ->
                runCatching { LocalTime.parse(timeText, DateTimeFormatter.ofPattern(pattern)) }.getOrNull()
            }
            ?: return null
    }
    return date.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

fun parseMoneyString(raw: String?): Double? {
    var text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    var negative = false
    if (text.startsWith("(") && text.endsWith(")")) {
        negative = true
        text = text.substring(1, text.length - 1)
    }
    val cleaned = text
        .replace(",", "")
        .replace("，", "")
        .replace("¥", "")
        .replace("￥", "")
        .replace("$", "")
        .replace(" ", "")
        .replace(" ", "")
        .removePrefix("+")
    val value = cleaned.toDoubleOrNull() ?: return null
    if (!value.isFinite()) return null
    return if (negative) -kotlin.math.abs(value) else value
}

private fun parseDouble(raw: String?): Double? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    return parseMoneyString(text)
}

private fun parseInt(raw: String?): Int? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    return text.toIntOrNull() ?: text.toDoubleOrNull()?.takeIf { it.isFinite() }?.toInt()
}

private fun parseBool(raw: String?, default: Boolean): Boolean {
    val text = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
    if (text.isEmpty()) return default
    return when (text) {
        "1", "true", "yes", "y", "是", "收入", "income", "计入" -> true
        "0", "false", "no", "n", "否", "支出", "expense", "不计入" -> false
        else -> default
    }
}

private fun normalizeHexColor(raw: String?, fallback: String): String {
    val text = raw?.trim().orEmpty().removePrefix("#")
    val hex = when {
        text.length == 8 && text.all(::isHexChar) -> text.takeLast(6)
        text.length == 6 && text.all(::isHexChar) -> text
        text.length == 3 && text.all(::isHexChar) -> text.map { "$it$it" }.joinToString("")
        else -> return fallback
    }
    return "#" + hex.uppercase(Locale.ROOT)
}

private fun isHexChar(ch: Char): Boolean =
    ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'
