package io.portfoliomanager.android.data.market

import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.Holding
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
)

interface MarketDataClient {
    fun lookupAsset(rawCode: String): AssetLookupResult
    fun fetchQuote(assetKey: String, ticker: String?, fallbackCurrency: String? = null): Pair<Quote, String?>
    fun fetchFxRate(currency: String): FxRate
    fun syncAll(assets: Map<String, Asset>, holdings: List<Holding>, currencies: Set<String>): MarketSyncResult
}
