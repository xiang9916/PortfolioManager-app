package io.portfoliomanager.android.domain

import androidx.compose.runtime.Immutable

/** 卡片账本账目类型。 */
enum class AccountType {
    CASH, DEBIT, CREDIT, EWALLET, BROKERAGE, RECEIVABLE, PAYABLE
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
    /** 选填备注。 */
    val note: String = "",
    /** 选填到期日（YYYY-MM-DD）。 */
    val dueDate: String = "",
)

/** 策略分组：每只投资资产只归属一个分组；系统内置默认分组不可删除。 */
@Immutable
data class StrategyGroup(
    val id: String,
    val name: String,
    val icon: String = DEFAULT_ICON,
    val sortOrder: Double = 0.0,
    val isDefault: Boolean = id == DEFAULT_ID,
) {
    companion object {
        const val DEFAULT_ID = "default"
        const val DEFAULT_NAME = "默认分组"
        const val DEFAULT_ICON = "folder"
        const val DEFAULT_SORT_ORDER = 999999.0

        fun defaultGroup(): StrategyGroup = StrategyGroup(
            id = DEFAULT_ID,
            name = DEFAULT_NAME,
            icon = DEFAULT_ICON,
            sortOrder = DEFAULT_SORT_ORDER,
            isDefault = true,
        )
    }
}

/** 账本交易类型。 */
enum class TxType {
    EXPENSE, INCOME, TRANSFER
}

/** 独立币种账本：仅收纳本账本的收支流水，拥有独立的分类体系。 */
@Immutable
data class LedgerBook(
    val id: Long,
    val uuid: String,
    val name: String,
    val currency: String,
    val sortOrder: Int = 0,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
) {
    companion object {
        const val DEFAULT_UUID = "book-default-cny"
        const val DEFAULT_NAME = "日常账本"
        const val DEFAULT_CURRENCY = "CNY"
    }
}

/** 二级分类；隶属于某一个一级收支分类。 */
@Immutable
data class Subcategory(
    val id: Long,
    val uuid: String,
    val categoryId: Long,
    val name: String,
    val sortOrder: Int = 0,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
)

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
    /** 所属账本 id。 */
    val bookId: Long = 1L,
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
    /** 所属账本 id；转帐不归属任何账本（null，仓库层强制）。非转账默认归入默认账本 id=1。 */
    val bookId: Long? = if (txType == TxType.TRANSFER) null else 1L,
    /** 异币种资金账户实扣/实入原币金额；为 null 时按汇率自动折算。 */
    val accountAmount: Double? = null,
)

/** 列表信息密度预设（id 持久化到 sync_meta.ui_density）。 */
enum class UiDensity(val id: String, val label: String, val subtitle: String) {
    COMPACT("compact", "紧凑", "高信息密度，单屏展示更多内容"),
    STANDARD("standard", "标准", "舒展间距与字号，阅读更轻松");

    companion object {
        /** 缺失或未知 id 一律回退到紧凑。 */
        fun fromId(id: String?): UiDensity =
            entries.firstOrNull { it.id == id?.trim() } ?: COMPACT
    }
}

/** 增量同步元数据。 */
@Immutable
data class SyncMeta(
    val deviceId: String,
    val lastSyncAt: Long? = null,
    val schemaVersion: Int = LEDGER_SCHEMA_VERSION,
    val themeId: String = "classic_yellow",
    val uiDensity: String = UiDensity.COMPACT.id,
    val activeBookId: Long? = null,
)

/** 主页周期切换：今天 / 本月 / 今年。 */
enum class HomePeriod { DAY, MONTH, YEAR }

const val LEDGER_SCHEMA_VERSION: Int = 2
