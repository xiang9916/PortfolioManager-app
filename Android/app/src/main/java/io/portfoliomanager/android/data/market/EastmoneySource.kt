package io.portfoliomanager.android.data.market

import io.portfoliomanager.android.data.JsonArray
import io.portfoliomanager.android.data.SimpleJson
import io.portfoliomanager.android.data.arr
import io.portfoliomanager.android.data.dbl
import io.portfoliomanager.android.data.lng
import io.portfoliomanager.android.data.obj
import io.portfoliomanager.android.domain.AssetTicker
import io.portfoliomanager.android.domain.PricePoint
import io.portfoliomanager.android.domain.Quote
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId

class EastmoneySource(
    private val fetcher: HttpTextFetcher = UrlConnectionHttpFetcher(),
) {
    fun lookupAsset(rawCode: String): AssetLookupResult {
        val code = normalizeCode(rawCode)
        val text = fetchRaw(code)
        val name = extractName(text)
        val nav = parseLatestNav(text)
        if (name == null && nav == null) throw IllegalStateException("天天基金返回为空：$code")
        if (nav == null) throw IllegalStateException("天天基金未能解析有效净值：$code")
        return AssetLookupResult(
            key = code,
            ticker = code,
            name = name,
            price = nav.value,
            currency = CURRENCY,
            date = nav.date,
            source = SOURCE,
        )
    }

    fun fetchQuote(symbol: String): Pair<Quote, String?> {
        val fetched = fetchQuoteWithHistory(symbol)
        return fetched.quote to fetched.name
    }

    fun fetchQuoteWithHistory(symbol: String): MarketQuoteFetch {
        val code = normalizeCode(symbol)
        val text = fetchRaw(code)
        val name = extractName(text)
        val unitRows = parseNetWorthRows(text)
        val cumulativeRows = parseAcWorthRows(text)
        val nav = (unitRows.lastOrNull() ?: cumulativeRows.lastOrNull())
            ?: throw IllegalStateException("天天基金未能解析有效净值：$code")
        val quote = Quote(
            symbol = code,
            price = nav.value,
            currency = CURRENCY,
            date = nav.date,
            source = SOURCE,
        )
        val unitByDate = HashMap<String, Double>()
        for (row in unitRows) unitByDate[row.date] = row.value
        val closeRows = cumulativeRows.ifEmpty { unitRows }
        val prices = closeRows.map { row ->
            PricePoint(
                assetKey = code,
                date = row.date,
                close = row.value,
                rawClose = unitByDate[row.date],
                currency = CURRENCY,
            )
        }
        return MarketQuoteFetch(quote = quote, name = name, prices = prices)
    }

    private fun normalizeCode(rawCode: String): String =
        AssetTicker.fundCode(rawCode)
            ?: throw IllegalArgumentException("天天基金代码必须为 6 位数字：$rawCode")

    private fun fetchRaw(code: String): String {
        val url = "https://fund.eastmoney.com/pingzhongdata/$code.js"
        val headers = mapOf(
            "User-Agent" to "Mozilla/5.0",
            "Referer" to "https://fundf10.eastmoney.com/jjjz_$code.html",
        )
        val response = fetcher.get(url, headers)
        if (response.statusCode != 200) {
            throw IllegalStateException("天天基金请求失败（$code）：HTTP ${response.statusCode}")
        }
        if (response.body.isBlank()) {
            throw IllegalStateException("天天基金返回为空：$code")
        }
        return response.body
    }

    private fun parseLatestNav(text: String): NavPoint? =
        parseNetWorthRows(text).lastOrNull() ?: parseAcWorthRows(text).lastOrNull()

    private fun parseNetWorthRows(text: String): List<NavPoint> {
        val arrayText = extractJSArray(text, "Data_netWorthTrend") ?: return emptyList()
        val parsed = parseArray(arrayText) ?: return emptyList()
        val rows = ArrayList<NavPoint>()
        for (item in parsed.items) {
            val point = item.obj() ?: continue
            val value = point.dbl("y") ?: continue
            if (!value.isFinite() || value <= 0.0) continue
            val milliseconds = point.lng("x") ?: continue
            val date = shanghaiDate(milliseconds) ?: continue
            rows += NavPoint(value, date)
        }
        return rows
    }

    private fun parseAcWorthRows(text: String): List<NavPoint> {
        val arrayText = extractJSArray(text, "Data_ACWorthTrend") ?: return emptyList()
        val parsed = parseArray(arrayText) ?: return emptyList()
        val rows = ArrayList<NavPoint>()
        for (item in parsed.items) {
            val pair = item.arr() ?: continue
            if (pair.items.size < 2) continue
            val value = pair.items[1].dbl() ?: continue
            if (!value.isFinite() || value <= 0.0) continue
            val milliseconds = pair.items[0].lng() ?: continue
            val date = shanghaiDate(milliseconds) ?: continue
            rows += NavPoint(value, date)
        }
        return rows
    }

    private fun parseArray(arrayText: String): JsonArray? =
        try {
            SimpleJson.parse(arrayText).arr()
        } catch (_: Exception) {
            null
        }

    private fun shanghaiDate(milliseconds: Long): String? =
        try {
            Instant.ofEpochMilli(milliseconds).atZone(CN_ZONE).toLocalDate().toString()
        } catch (_: DateTimeException) {
            null
        }

    private fun extractName(text: String): String? {
        val marker = text.indexOf("fS_name")
        if (marker < 0) return null
        val after = text.substring(marker + "fS_name".length)
        val equals = after.indexOf('=')
        if (equals < 0) return null
        val afterEquals = after.substring(equals + 1)
        val open = afterEquals.indexOf('"')
        if (open < 0) return null
        val inner = afterEquals.substring(open + 1)
        val close = inner.indexOf('"')
        if (close < 0) return null
        return inner.substring(0, close)
    }

    private fun extractJSArray(text: String, marker: String): String? {
        val markerIndex = text.indexOf(marker)
        if (markerIndex < 0) return null
        val open = text.indexOf('[', markerIndex + marker.length)
        if (open < 0) return null
        val semicolon = text.indexOf(';', open)
        if (semicolon < 0) return null
        val close = text.lastIndexOf(']', semicolon - 1)
        if (close < open) return null
        return text.substring(open, close + 1)
    }

    private data class NavPoint(val value: Double, val date: String)

    private companion object {
        const val SOURCE = "eastmoney"
        const val CURRENCY = "CNY"
        val CN_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
    }
}
