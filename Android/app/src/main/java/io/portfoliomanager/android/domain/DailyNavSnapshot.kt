package io.portfoliomanager.android.domain

import androidx.compose.runtime.Immutable

/** 某一策略分组在当日的市值与成本（折人民币）。 */
@Immutable
data class DailyStrategySnapshot(
    val groupId: String,
    val groupName: String,
    val marketValue: Double,
    val cost: Double,
)

/** 反算漏记日时使用的持仓基线：份额 / 成本（原币）/ 币种 / 池 / 策略分组。 */
@Immutable
data class DailyHoldingBaseline(
    val assetKey: String,
    val quantity: Double,
    val costBasis: Double,
    val currency: String,
    val pool: String,
    val strategyGroupId: String,
    val strategyGroupName: String,
)

/**
 * 某一自然日的组合净值快照（ADR 0016）：人民币绝对金额口径，
 * 双端共有投资层 + 策略层，Android 额外记录整体资产层（可空列兼容 mac 端导入）。
 */
@Immutable
data class DailyNavSnapshot(
    val date: String,
    val investMarketValue: Double,
    val investCost: Double,
    val investUnrealizedGain: Double,
    val domesticValue: Double,
    val overseasValue: Double,
    val strategies: List<DailyStrategySnapshot>,
    val holdingsBaseline: List<DailyHoldingBaseline>,
    val netWorth: Double? = null,
    val totalAssets: Double? = null,
    val totalLiabilities: Double? = null,
    val cashValue: Double? = null,
    val creditDebt: Double? = null,
    val receivableValue: Double? = null,
    val payableDebt: Double? = null,
)

/** 历史日线：close 为总回报口径（复权/累计），rawClose 为真实现价（未复权/单位净值）。 */
@Immutable
data class PricePoint(
    val assetKey: String,
    val date: String,
    val close: Double,
    val rawClose: Double?,
    val currency: String,
)

/** 正式每日净值快照的首个记录日（ADR 0016）。 */
const val FIRST_DAILY_NAV_SNAPSHOT_DATE = "2027-01-01"
