package io.portfoliomanager.android.domain

import java.util.Locale

/** 预置收支分类模板；uuid/updatedAt 等本地字段由建库流程填充。 */
data class PresetCategory(
    val name: String,
    val txType: TxType,
    val iconKey: String,
    val colorHex: String,
    val sortOrder: Int,
    /** 卡片柔和马卡龙底色（主页 3 列分类卡片网格）。 */
    val cardBgHex: String = "#FFF9EB",
)

/** 预置账户模板（新库种子）；余额默认为 0.0。 */
data class PresetAccount(
    val name: String,
    val type: AccountType,
    val currency: String = "CNY",
    val initialBalance: Double = 0.0,
    val cardTail: String = "",
    val colorHex: String = "#607D8B",
)

/** 常用币种及其离线参考汇率（1 单位该币种 = ? CNY）。 */
data class CurrencyInfo(
    val code: String,
    val symbol: String,
    val displayName: String,
    val defaultRateToCny: Double,
)

/** 预置常用收支分类、账户模板与币种目录；汇率只是离线参考，实际以用户 fx_rates 为准。 */
object DefaultCatalog {
    /** 支出分类：对齐 Budget.app daily.csv 的 16 色活力色板 + 柔和马卡龙卡片底色。 */
    val expenseCategories: List<PresetCategory> = listOf(
        PresetCategory("餐饮", TxType.EXPENSE, "restaurant", "#FECC5A", 0, "#FFF6E0"),
        PresetCategory("交通", TxType.EXPENSE, "directions_car", "#5AA6FE", 1, "#EAF4FF"),
        PresetCategory("购物", TxType.EXPENSE, "shopping_cart", "#FE5A5A", 2, "#FFECEC"),
        PresetCategory("娱乐", TxType.EXPENSE, "sports_esports", "#BC92E8", 3, "#F4ECFF"),
        PresetCategory("医教", TxType.EXPENSE, "medical_services", "#20DAB8", 4, "#E6FAF5"),
        PresetCategory("居家", TxType.EXPENSE, "home", "#FE9F5A", 5, "#FFF0E6"),
        PresetCategory("人情", TxType.EXPENSE, "favorite", "#FE81AB", 6, "#FFEDF3"),
        PresetCategory("旅行", TxType.EXPENSE, "flight", "#7BA0E9", 7, "#EDF3FF"),
        PresetCategory("其他支出", TxType.EXPENSE, "more_horiz", "#54C4AA", 8, "#E6F7F3"),
    )

    /** 收入分类：同样采用 Budget.app 活力色板与柔和马卡龙卡片底色。 */
    val incomeCategories: List<PresetCategory> = listOf(
        PresetCategory("工资", TxType.INCOME, "payments", "#5BDAA4", 0, "#E8FAF2"),
        PresetCategory("奖金", TxType.INCOME, "card_giftcard", "#FECC5A", 1, "#FFF6E0"),
        PresetCategory("兼职", TxType.INCOME, "work", "#FE9F5A", 2, "#FFF0E6"),
        PresetCategory("理财收益", TxType.INCOME, "trending_up", "#7BA0E9", 3, "#EDF3FF"),
        PresetCategory("分红利息", TxType.INCOME, "savings", "#20DAB8", 4, "#E6FAF5"),
        PresetCategory("报销", TxType.INCOME, "receipt_long", "#5BDAD3", 5, "#E6FAF9"),
        PresetCategory("其他收入", TxType.INCOME, "add_circle", "#FF7774", 6, "#FFECEB"),
    )

    val categories: List<PresetCategory> get() = expenseCategories + incomeCategories

    /** 分类名到二级子分类的推荐映射；未命中返回空列表。 */
    private val subcategoryTable: Map<String, List<String>> = mapOf(
        "餐饮" to listOf("早餐", "午餐", "晚餐", "夜宵", "零食", "饮料水果", "买菜原料", "油盐酱醋"),
        "交通" to listOf("地铁公交", "打车", "加油", "停车", "火车机票"),
        "购物" to listOf("服饰", "数码", "日用", "美妆", "家居"),
        "娱乐" to listOf("电影", "游戏", "运动", "聚会", "会员"),
        "医教" to listOf("药品", "看病", "书籍", "课程"),
        "居家" to listOf("房租", "水电煤", "物业", "宽带"),
        "人情" to listOf("红包", "礼物", "份子钱", "孝敬长辈"),
        "旅行" to listOf("机票", "酒店", "门票", "购物"),
        "其他支出" to listOf("其他"),
        "工资" to listOf("基本工资", "绩效", "补贴"),
        "奖金" to listOf("年终奖", "季度奖", "项目奖"),
        "兼职" to listOf("稿费", "外快", "副业"),
        "理财收益" to listOf("基金收益", "股票收益", "存款利息"),
        "分红利息" to listOf("股息", "基金分红", "银行利息"),
        "报销" to listOf("差旅报销", "医疗报销", "其他报销"),
        "其他收入" to listOf("其他"),
    )

    /** 返回某分类的二级子分类列表（如餐饮 → 早餐/午餐/晚餐…）。 */
    fun subcategoriesFor(categoryName: String): List<String> =
        subcategoryTable[categoryName.trim()] ?: emptyList()

    /** 预设账户模板：微信钱包、支付宝、现金、储蓄卡、信用卡（初始余额 0.0）。 */
    val accountTemplates: List<PresetAccount> = listOf(
        PresetAccount("微信钱包", AccountType.EWALLET),
        PresetAccount("支付宝", AccountType.EWALLET),
        PresetAccount("现金", AccountType.CASH),
        PresetAccount("储蓄卡", AccountType.DEBIT),
        PresetAccount("信用卡", AccountType.CREDIT, initialBalance = 0.0),
    )

    val presetAccounts: List<PresetAccount> get() = accountTemplates
    val defaultAccounts: List<PresetAccount> get() = accountTemplates

    val currencies: List<CurrencyInfo> = listOf(
        CurrencyInfo("CNY", "¥", "人民币", 1.0),
        CurrencyInfo("USD", "$", "美元", 7.2),
        CurrencyInfo("HKD", "HK$", "港币", 0.92),
        CurrencyInfo("JPY", "¥", "日元", 0.048),
        CurrencyInfo("SGD", "S$", "新加坡元", 5.35),
        CurrencyInfo("EUR", "€", "欧元", 7.8),
        CurrencyInfo("GBP", "£", "英镑", 9.1),
    )

    val defaultFxRates: Map<String, Double> = currencies.associate { it.code to it.defaultRateToCny }

    /** 离线参考汇率打底，用户 fx_rates 覆盖同币种。 */
    fun fxRatesWithOverrides(userRates: List<FxRate>): Map<String, Double> {
        val merged = LinkedHashMap(defaultFxRates)
        for (rate in userRates) {
            merged[rate.currency.trim().uppercase(Locale.ROOT)] = rate.rateToCny
        }
        return merged
    }
}
