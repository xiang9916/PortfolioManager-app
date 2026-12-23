package io.portfoliomanager.android.data.market

import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.PricePoint
import io.portfoliomanager.android.domain.Quote

enum class FeedKind { YAHOO, EASTMONEY }

data class MarketFeed(val kind: FeedKind, val symbol: String)

data class AssetLookupResult(
    val key: String,
    val ticker: String,
    val name: String?,
    val price: Double,
    val currency: String,
    val date: String,
    val source: String,
)

data class MarketSyncResult(
    val quotes: List<Quote>,
    val fxRates: List<FxRate>,
    val assetNames: Map<String, String>,
    val failedSymbols: List<String>,
    val failedCurrencies: List<String>,
    val prices: List<PricePoint> = emptyList(),
)

data class MarketQuoteFetch(
    val quote: Quote,
    val name: String?,
    val prices: List<PricePoint> = emptyList(),
)

interface MarketDataClient {
    fun lookupAsset(rawCode: String): AssetLookupResult
    fun fetchQuote(assetKey: String, ticker: String?, fallbackCurrency: String? = null): Pair<Quote, String?>
    /** 抓取最新价并附带历史日线（默认实现兼容仅实现 fetchQuote 的测试假客户端）。 */
    fun fetchMarketQuote(
        assetKey: String,
        ticker: String?,
        fallbackCurrency: String? = null,
    ): MarketQuoteFetch {
        val (quote, name) = fetchQuote(assetKey, ticker, fallbackCurrency)
        return MarketQuoteFetch(quote, name)
    }
    fun fetchFxRate(currency: String): FxRate
    fun syncAll(assets: Map<String, Asset>, holdings: List<Holding>, currencies: Set<String>): MarketSyncResult
}
