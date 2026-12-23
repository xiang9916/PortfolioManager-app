package io.portfoliomanager.android.data.market

import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.PricePoint
import io.portfoliomanager.android.domain.Quote
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class MarketDataSyncService(
    private val fetcher: HttpTextFetcher = UrlConnectionHttpFetcher(),
    private val nowEpochSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
    private val utcToday: () -> String = { LocalDate.now(ZoneOffset.UTC).toString() },
    private val concurrency: Int = 5,
) : MarketDataClient {
    private val yahoo = YahooFinanceSource(fetcher, nowEpochSeconds, utcToday)
    private val eastmoney = EastmoneySource(fetcher)

    override fun lookupAsset(rawCode: String): AssetLookupResult {
        val feed = MarketFeedRouter.resolve(rawCode)
            ?: throw IllegalArgumentException("无法识别资产代码：$rawCode")
        return when (feed.kind) {
            FeedKind.YAHOO -> yahoo.lookupAsset(feed.symbol)
            FeedKind.EASTMONEY -> eastmoney.lookupAsset(feed.symbol)
        }
    }

    override fun fetchQuote(
        assetKey: String,
        ticker: String?,
        fallbackCurrency: String?,
    ): Pair<Quote, String?> {
        val fetched = fetchMarketQuote(assetKey, ticker, fallbackCurrency)
        return fetched.quote to fetched.name
    }

    override fun fetchMarketQuote(
        assetKey: String,
        ticker: String?,
        fallbackCurrency: String?,
    ): MarketQuoteFetch {
        val feed = MarketFeedRouter.resolve(assetKey, ticker)
            ?: throw IllegalArgumentException("无法识别资产代码：$assetKey")
        val fetched = when (feed.kind) {
            FeedKind.YAHOO -> yahoo.fetchQuoteWithHistory(feed.symbol, fallbackCurrency)
            FeedKind.EASTMONEY -> eastmoney.fetchQuoteWithHistory(feed.symbol)
        }
        val quote = fetched.quote.copy(symbol = assetKey)
        val history = fetched.prices.map { it.copy(assetKey = assetKey) }
        val prices = ensureLatestPricePoint(history, quote)
        return MarketQuoteFetch(quote = quote, name = fetched.name, prices = prices)
    }

    /** 历史 K 线之外至少把最新价对应日期写入 prices；同日已有 K 线则保留历史口径。 */
    private fun ensureLatestPricePoint(history: List<PricePoint>, quote: Quote): List<PricePoint> {
        if (history.any { it.date == quote.date }) return history
        if (!quote.price.isFinite() || quote.price <= 0.0 || quote.date.isBlank()) return history
        val currency = quote.currency?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: "CNY"
        val latest = PricePoint(
            assetKey = quote.symbol,
            date = quote.date,
            close = quote.price,
            rawClose = quote.price,
            currency = currency,
        )
        return history + latest
    }

    override fun fetchFxRate(currency: String): FxRate = yahoo.fetchFxRate(currency)

    override fun syncAll(
        assets: Map<String, Asset>,
        holdings: List<Holding>,
        currencies: Set<String>,
    ): MarketSyncResult {
        val quoteTargets = holdings.map { it.assetKey }.distinct().map { key ->
            val asset = assets[key]
            QuoteTarget(key, asset?.ticker, asset?.currency)
        }
        val fxTargets = resolveFxTargets(currencies)
        val total = quoteTargets.size + fxTargets.size
        if (total == 0) {
            return MarketSyncResult(emptyList(), emptyList(), emptyMap(), emptyList(), emptyList())
        }
        val quoteResults = arrayOfNulls<MarketQuoteFetch>(quoteTargets.size)
        val quoteFailed = BooleanArray(quoteTargets.size)
        val fxResults = arrayOfNulls<FxRate>(fxTargets.size)
        val fxFailed = BooleanArray(fxTargets.size)
        val executor = Executors.newFixedThreadPool(concurrency.coerceAtLeast(1).coerceAtMost(total))
        try {
            val tasks = ArrayList<Callable<Unit>>(total)
            quoteTargets.forEachIndexed { index, target ->
                tasks.add(Callable {
                    try {
                        quoteResults[index] = fetchMarketQuote(target.key, target.ticker, target.fallbackCurrency)
                    } catch (_: Exception) {
                        quoteFailed[index] = true
                    }
                })
            }
            fxTargets.forEachIndexed { index, currency ->
                tasks.add(Callable {
                    try {
                        fxResults[index] = fetchFxRate(currency)
                    } catch (_: Exception) {
                        fxFailed[index] = true
                    }
                })
            }
            executor.invokeAll(tasks).forEach { it.get() }
        } finally {
            executor.shutdownNow()
        }
        val quotes = ArrayList<Quote>()
        val prices = ArrayList<PricePoint>()
        val failedSymbols = ArrayList<String>()
        val assetNames = LinkedHashMap<String, String>()
        quoteTargets.forEachIndexed { index, target ->
            val result = quoteResults[index]
            if (quoteFailed[index] || result == null) {
                failedSymbols += target.key
            } else {
                quotes += result.quote
                prices += result.prices
                val name = result.name?.trim()?.takeIf { it.isNotEmpty() }
                if (name != null) assetNames[target.key] = name
            }
        }
        val fxRates = ArrayList<FxRate>()
        val failedCurrencies = ArrayList<String>()
        fxTargets.forEachIndexed { index, currency ->
            val rate = fxResults[index]
            if (fxFailed[index] || rate == null) {
                failedCurrencies += currency
            } else {
                fxRates += rate
            }
        }
        return MarketSyncResult(quotes, fxRates, assetNames, failedSymbols, failedCurrencies, prices)
    }

    private fun resolveFxTargets(currencies: Set<String>): List<String> {
        val normalized = LinkedHashSet<String>()
        for (raw in currencies) {
            val code = raw.trim().uppercase(Locale.ROOT)
            if (code.isNotEmpty() && code != "CNY") normalized += code
        }
        return if (normalized.isEmpty()) DEFAULT_FX_CURRENCIES else normalized.toList()
    }

    private data class QuoteTarget(
        val key: String,
        val ticker: String?,
        val fallbackCurrency: String?,
    )

    private companion object {
        val DEFAULT_FX_CURRENCIES: List<String> = listOf("USD", "HKD", "JPY", "SGD")
    }
}
