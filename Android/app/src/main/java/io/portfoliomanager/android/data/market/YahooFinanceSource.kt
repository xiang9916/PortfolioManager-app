package io.portfoliomanager.android.data.market

import io.portfoliomanager.android.data.JsonValue
import io.portfoliomanager.android.data.SimpleJson
import io.portfoliomanager.android.data.arr
import io.portfoliomanager.android.data.dbl
import io.portfoliomanager.android.data.lng
import io.portfoliomanager.android.data.obj
import io.portfoliomanager.android.data.str
import io.portfoliomanager.android.domain.AssetTicker
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.PricePoint
import io.portfoliomanager.android.domain.Quote
import java.net.URLEncoder
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

class YahooFinanceSource(
    private val fetcher: HttpTextFetcher = UrlConnectionHttpFetcher(),
    private val nowEpochSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
    private val utcToday: () -> String = { Instant.now().atZone(ZoneOffset.UTC).toLocalDate().toString() },
) {
    fun lookupAsset(rawCode: String): AssetLookupResult {
        val symbol = AssetTicker.canonical(rawCode)
        require(symbol.isNotEmpty()) { "Yahoo 资产代码不能为空" }
        val chart = fetchChart(symbol, fallbackCurrency = null)
        return AssetLookupResult(
            key = symbol,
            ticker = symbol,
            name = chart.name,
            price = chart.price,
            currency = chart.currency,
            date = chart.date,
            source = SOURCE,
        )
    }

    fun fetchQuote(symbol: String, fallbackCurrency: String? = null): Pair<Quote, String?> {
        val fetched = fetchQuoteWithHistory(symbol, fallbackCurrency)
        return fetched.quote to fetched.name
    }

    fun fetchQuoteWithHistory(symbol: String, fallbackCurrency: String? = null): MarketQuoteFetch {
        val canonical = AssetTicker.canonical(symbol)
        require(canonical.isNotEmpty()) { "Yahoo 行情代码不能为空" }
        val chart = fetchChart(canonical, fallbackCurrency)
        val quote = Quote(
            symbol = canonical,
            price = chart.price,
            currency = chart.currency,
            date = chart.date,
            source = SOURCE,
        )
        return MarketQuoteFetch(quote = quote, name = chart.name, prices = chart.prices)
    }

    fun fetchFxRate(currency: String): FxRate {
        val code = currency.trim().uppercase(Locale.ROOT)
        require(code.isNotEmpty()) { "货币代码不能为空" }
        val chart = fetchChart("${code}CNY=X", fallbackCurrency = null)
        return FxRate(
            currency = code,
            rateToCny = chart.price,
            asOfDate = utcToday(),
            source = SOURCE,
        )
    }

    private fun fetchChart(symbol: String, fallbackCurrency: String?): ChartSnapshot {
        val response = fetcher.get(
            chartUrl(symbol),
            mapOf("User-Agent" to "Mozilla/5.0", "Accept" to "application/json"),
        )
        if (response.statusCode != 200) {
            throw IllegalStateException("Yahoo 行情请求失败（$symbol）：HTTP ${response.statusCode}")
        }
        if (response.body.isBlank()) {
            throw IllegalStateException("Yahoo 行情返回为空：$symbol")
        }
        val root = try {
            SimpleJson.parse(response.body)
        } catch (error: Exception) {
            throw IllegalStateException("Yahoo 行情解析失败（$symbol）：${error.message}", error)
        }
        val result = root.obj("chart")?.arr("result")?.items?.firstOrNull()?.obj()
            ?: throw IllegalStateException("Yahoo 行情结果为空：$symbol")
        val meta = result.obj("meta")
        val currency = meta?.str("currency")?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackCurrency?.trim()?.takeIf { it.isNotEmpty() }
            ?: "USD"
        val name = meta?.str("longName")?.trim()?.takeIf { it.isNotEmpty() }
            ?: meta?.str("shortName")?.trim()?.takeIf { it.isNotEmpty() }
        val regularPrice = meta?.dbl("regularMarketPrice")?.takeIf { it.isFinite() && it > 0.0 }
        val regularTime = meta?.lng("regularMarketTime") ?: 0L
        val timestamps = result.arr("timestamp")?.items.orEmpty()
        val indicators = result.obj("indicators")
        val adjclose = indicators?.arr("adjclose")?.items?.firstOrNull()?.obj()
            ?.arr("adjclose")?.items.orEmpty()
        val close = indicators?.arr("quote")?.items?.firstOrNull()?.obj()
            ?.arr("close")?.items.orEmpty()
        val priceAndDate = when {
            regularPrice != null -> {
                val date = if (regularTime > 0L) utcDateFromSeconds(regularTime) else utcToday()
                regularPrice to date
            }
            else -> {
                val adjusted = lastFinitePositive(adjclose)
                val selected = adjusted ?: lastFinitePositive(close)
                if (selected == null) {
                    throw IllegalStateException("Yahoo 行情缺少有效价格：$symbol")
                }
                selected.value to timestampDate(timestamps.getOrNull(selected.index))
            }
        }
        return ChartSnapshot(
            name = name,
            currency = currency,
            price = priceAndDate.first,
            date = priceAndDate.second,
            prices = historyPoints(symbol, currency, timestamps, adjclose, close),
        )
    }

    private fun chartUrl(symbol: String): String {
        val now = nowEpochSeconds()
        val encoded = URLEncoder.encode(symbol, "UTF-8").replace("+", "%20")
        return "$YAHOO_CHART_BASE$encoded" +
            "?period1=${now - 14L * 86_400L}&period2=$now&interval=1d"
    }

    private fun timestampDate(value: JsonValue?): String =
        utcDateFromSeconds(value?.lng() ?: 0L)

    private fun utcDateFromSeconds(seconds: Long): String {
        if (seconds <= 0L) return utcToday()
        return try {
            Instant.ofEpochSecond(seconds).atZone(ZoneOffset.UTC).toLocalDate().toString()
        } catch (_: DateTimeException) {
            utcToday()
        }
    }

    private fun lastFinitePositive(values: List<JsonValue>): IndexedValue<Double>? {
        for (index in values.indices.reversed()) {
            val value = values[index].dbl()
            if (value != null && value.isFinite() && value > 0.0) return IndexedValue(index, value)
        }
        return null
    }

    /** 历史序列 → PricePoint：close 优先 adjclose（总回报口径），rawClose 为未复权收盘价。 */
    private fun historyPoints(
        symbol: String,
        currency: String,
        timestamps: List<JsonValue>,
        adjclose: List<JsonValue>,
        close: List<JsonValue>,
    ): List<PricePoint> {
        val out = ArrayList<PricePoint>(timestamps.size)
        for (index in timestamps.indices) {
            val raw = close.getOrNull(index)?.dbl()?.takeIf { it.isFinite() && it > 0.0 }
            val adjusted = adjclose.getOrNull(index)?.dbl()?.takeIf { it.isFinite() && it > 0.0 }
            val selected = adjusted ?: raw ?: continue
            val seconds = timestamps[index].lng() ?: continue
            out += PricePoint(
                assetKey = symbol,
                date = utcDateFromSeconds(seconds),
                close = selected,
                rawClose = raw,
                currency = currency,
            )
        }
        return out
    }

    private data class ChartSnapshot(
        val name: String?,
        val currency: String,
        val price: Double,
        val date: String,
        val prices: List<PricePoint> = emptyList(),
    )

    private companion object {
        const val SOURCE = "yahoo"
        const val YAHOO_CHART_BASE = "https://query1.finance.yahoo.com/v8/finance/chart/"
    }
}
