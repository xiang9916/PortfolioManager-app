package io.portfoliomanager.android.domain

import androidx.compose.runtime.Immutable

/** 卡片账本账目类型。 */
enum class AccountType {
    CASH, DEBIT, CREDIT, EWALLET, BROKERAGE
}

/** 账本账户；uuid 供增量同步，deletedAt 为软删除时间戳。 */
@Immutable
data class Account(
    val id: Long,
    val uuid: String,
    val name: String,
    val type: AccountType,
    val currency: String,
    val initialBalance: Double = 0.0,
    val creditLimit: Double? = null,
    val colorHex: String = "#607D8B",
    val sortOrder: Int = 0,
    val archived: Boolean = false,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
    /** 账户尾号/简标（如后 4 位数字），选填。 */
    val cardTail: String = "",
    /** 是否计入总资产汇总；关闭后仍单独计算该账户余额，只是不计入净资产。 */
    val includeInAssets: Boolean = true,
)

/** 账本交易类型。 */
enum class TxType {
    EXPENSE, INCOME, TRANSFER
}

/** 收支分类；预设分类与用户分类共用同一结构。 */
@Immutable
data class Category(
    val id: Long,
    val uuid: String,
    val name: String,
    val txType: TxType,
    val iconKey: String,
    val colorHex: String,
    val sortOrder: Int,
    val isPreset: Boolean,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    /** 分类卡片柔和马卡龙底色。 */
    val cardBgHex: String = "#FFF9EB",
)

/** 一笔账本交易；转账由 accountId -> toAccountId 表达，可带跨币种到账金额。 */
@Immutable
data class LedgerTransaction(
    val id: Long,
    val uuid: String,
    val txType: TxType,
    val accountId: Long,
    val toAccountId: Long? = null,
    val categoryId: Long? = null,
    val amount: Double,
    val currency: String,
    val toAmount: Double? = null,
    val toCurrency: String? = null,
    val date: String,
    val timestampMillis: Long,
    val note: String = "",
    val tags: List<String> = emptyList(),
    val linkedAssetKey: String? = null,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
    /** 二级子分类（如早餐/午餐/晚餐），选填。 */
    val subcategory: String? = null,
)

/** 增量同步元数据。 */
@Immutable
data class SyncMeta(
    val deviceId: String,
    val lastSyncAt: Long? = null,
    val schemaVersion: Int = LEDGER_SCHEMA_VERSION,
    val themeId: String = "classic_yellow",
)

/** 主页周期切换：今天 / 本月 / 今年。 */
enum class HomePeriod { DAY, MONTH, YEAR }

const val LEDGER_SCHEMA_VERSION: Int = 1
