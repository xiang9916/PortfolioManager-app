package io.portfoliomanager.android.domain

import androidx.compose.runtime.Immutable

/** 资产（Schema v10 assets 行）。 */
@Immutable
data class Asset(
    val id: Long? = null,
    val key: String,
    val name: String,
    val ticker: String? = null,
    val market: AssetMarket? = null,
    val assetClass: String? = null,
    val pool: Pool,
    val currency: String = "CNY",
    val source: String? = null,
    val feeRate: Double? = null,
    val sortOrder: Double? = null,
    val strategyGroupId: String = StrategyGroup.DEFAULT_ID,
)

/** 持仓（Schema v10 holdings 行）。costBasis 为 holding 币种口径的总成本。 */
@Immutable
data class Holding(
    val id: Long? = null,
    val assetKey: String,
    val quantity: Double,
    val costBasis: Double,
    val currency: String = "CNY",
    val asOfDate: String,
)

/** 币种到人民币的汇率（Schema v10 fx_rates 行）。 */
@Immutable
data class FxRate(
    val currency: String,
    val rateToCny: Double,
    val asOfDate: String,
    val source: String? = null,
) {
    val id: String get() = currency
}

/** 最新报价（Schema v10 quotes 行；symbol 在落库口径中承载 asset key）。 */
@Immutable
data class Quote(
    val symbol: String,
    val price: Double,
    val currency: String? = null,
    val date: String,
    val source: String,
)

/** 组合快照（Schema v10 snapshots 行）。 */
@Immutable
data class Snapshot(
    val id: Long? = null,
    val date: String,
    val totalValue: Double,
    val domesticValue: Double,
    val overseasValue: Double,
)

enum class FinancialPeriod(val wireValue: String) {
    QUARTER("quarter"),
    HALF_YEAR("halfYear"),
    ANNUAL("annual"),
}

/** 期间收益汇总（Schema v10 income_periods 行）。 */
@Immutable
data class IncomePeriod(
    val id: Long? = null,
    val period: FinancialPeriod,
    val periodEnd: String,
    val dividends: Double = 0.0,
    val realizedPnl: Double = 0.0,
    val source: String? = null,
)

/** 季度财务分析底稿（Schema v10 quarterly_reports 行）；null 表示尚未填写。 */
@Immutable
data class QuarterlyReport(
    val id: Long? = null,
    val periodEnd: String,
    val marketValue: Double? = null,
    val totalCost: Double? = null,
    val interestDomestic: Double? = null,
    val interestOverseas: Double? = null,
    val dividendDomestic: Double? = null,
    val dividendOverseas: Double? = null,
    val capitalGainDomestic: Double? = null,
    val capitalGainOverseas: Double? = null,
    val taxes: Double? = null,
    val source: String? = null,
)

/** 一笔落库股息（Schema v10 dividends 行）。 */
@Immutable
data class DividendRecord(
    val assetKey: String,
    val exDate: String,
    val amount: Double,
    val currency: String,
    val source: String,
) {
    val id: String get() = "$assetKey@$exDate"
    val year: Int get() = exDate.take(4).toIntOrNull() ?: 0
}

enum class DividendFetchStatus(val wireValue: String) {
    OK("ok"),
    UNAVAILABLE("unavailable"),
    FAILED("failed"),
}

/** 单个标的的股息抓取元数据（Schema v10 dividend_fetch_meta 行）。 */
@Immutable
data class DividendFetchMeta(
    val assetKey: String,
    val status: DividendFetchStatus,
    val source: String?,
    val fetchedAt: String,
) {
    val id: String get() = assetKey
}
