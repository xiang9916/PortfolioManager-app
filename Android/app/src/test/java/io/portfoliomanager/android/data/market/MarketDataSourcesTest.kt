package io.portfoliomanager.android.data.market

import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.PricePoint
import io.portfoliomanager.android.domain.Pool
import io.portfoliomanager.android.domain.Quote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class MarketDataSourcesTest {
    private val fixedNow = Instant.parse("2024-01-10T00:00:00Z").epochSecond
    private val fixedToday = "2024-01-10"


    @Test
    fun routerUsesFundCodeBeforeCanonicalYahoo() {
        assertEquals(MarketFeed(FeedKind.EASTMONEY, "999001"), MarketFeedRouter.resolve("999001"))
        assertEquals(
            MarketFeed(FeedKind.EASTMONEY, "999002"),
            MarketFeedRouter.resolve("ignored", " 999002.SZ "),
        )
        assertEquals(MarketFeed(FeedKind.EASTMONEY, "999003"), MarketFeedRouter.resolve("999003.sh"))
        assertEquals(
            MarketFeed(FeedKind.EASTMONEY, "999003"),
            MarketFeedRouter.resolve("999003.CN_FUND"),
        )
        assertEquals(MarketFeed(FeedKind.YAHOO, "999004.SS"), MarketFeedRouter.resolve(" 999004.ss "))
        assertEquals(MarketFeed(FeedKind.YAHOO, "600999.SS"), MarketFeedRouter.resolve("600999.SS"))
        assertEquals(MarketFeed(FeedKind.YAHOO, "TESTUS"), MarketFeedRouter.resolve(" testus "))
        assertEquals(
            MarketFeed(FeedKind.YAHOO, "TESTHK.HK"),
            MarketFeedRouter.resolve("ignored", " testhk.hk "),
        )
        assertEquals(MarketFeed(FeedKind.YAHOO, "TESTUS"), MarketFeedRouter.resolve("TESTUS", "   "))
        assertNull(MarketFeedRouter.resolve("   "))
        assertNull(MarketFeedRouter.resolve("", ""))
    }

    @Test
    fun yahooUsesRegularMarketPriceUtcDateAndLongName() {
        val regularTime = Instant.parse("2024-01-02T23:30:00Z").epochSecond
        val oldTime = Instant.parse("2023-12-28T00:00:00Z").epochSecond
        var seenUrl = ""
        var seenHeaders: Map<String, String> = emptyMap()
        val source = YahooFinanceSource(
            fetcher = HttpTextFetcher { url, headers ->
                seenUrl = url
                seenHeaders = headers
                HttpResponse(
                    200,
                    yahooBody(
                        currency = "USD",
                        longName = "虚构美股",
                        shortName = "虚构短名",
                        regularPrice = 111.25,
                        regularTime = regularTime,
                        timestamps = listOf(oldTime),
                        adjclose = listOf(99.0),
                        close = listOf(98.0),
                    ),
                )
            },
            nowEpochSeconds = { fixedNow },
            utcToday = { fixedToday },
        )

        val (quote, name) = source.fetchQuote("TESTUS")

        assertEquals(yahooChartUrl("TESTUS"), seenUrl)
        assertEquals("Mozilla/5.0", seenHeaders["User-Agent"])
        assertEquals("application/json", seenHeaders["Accept"])
        assertEquals(quote, Quote("TESTUS", 111.25, "USD", "2024-01-02", "yahoo"))
        assertEquals("虚构美股", name)
    }

    @Test
    fun yahooEncodesSpacesAsPercent20() {
        var seenUrl = ""
        val source = YahooFinanceSource(
            fetcher = HttpTextFetcher { url, _ ->
                seenUrl = url
                HttpResponse(200, yahooBody(regularPrice = 12.5, close = emptyList()))
            },
            nowEpochSeconds = { fixedNow },
            utcToday = { fixedToday },
        )

        source.fetchQuote("TEST US")

        assertEquals(yahooChartUrl("TEST%20US"), seenUrl)
    }

    @Test
    fun yahooFallsBackToLastPositiveAdjcloseThenClose() {
        val selectedTime = Instant.parse("2024-01-03T23:30:00Z").epochSecond
        val ignoredTime = Instant.parse("2024-01-05T12:00:00Z").epochSecond
        val adjSource = YahooFinanceSource(
            fetcher = HttpTextFetcher { _, _ ->
                HttpResponse(
                    200,
                    yahooBody(
                        currency = "HKD",
                        shortName = "虚构港股",
                        regularPrice = 0.0,
                        regularTime = ignoredTime,
                        timestamps = listOf(selectedTime, selectedTime, ignoredTime, ignoredTime),
                        adjclose = listOf(null, 42.5, 0.0, -3.0),
                        close = listOf(41.0, 43.0, 44.0, 45.0),
                    ),
                )
            },
            nowEpochSeconds = { fixedNow },
            utcToday = { fixedToday },
        )
        val (adjusted, adjustedName) = adjSource.fetchQuote("TESTHK.HK")
        assertEquals(42.5, adjusted.price, 0.0)
        assertEquals("HKD", adjusted.currency)
        assertEquals("2024-01-03", adjusted.date)
        assertEquals("虚构港股", adjustedName)

        val closeTime = Instant.parse("2024-02-04T23:30:00Z").epochSecond
        val closeSource = YahooFinanceSource(
            fetcher = HttpTextFetcher { _, _ ->
                HttpResponse(
                    200,
                    yahooBody(
                        currency = "",
                        timestamps = listOf(selectedTime, closeTime),
                        adjclose = listOf(null, 0.0),
                        close = listOf(10.0, 12.75),
                    ),
                )
            },
            nowEpochSeconds = { fixedNow },
            utcToday = { fixedToday },
        )
        val (closed, closedName) = closeSource.fetchQuote("TESTUS", fallbackCurrency = "HKD")
        assertEquals(12.75, closed.price, 0.0)
        assertEquals("HKD", closed.currency)
        assertEquals("2024-02-04", closed.date)
        assertNull(closedName)
    }

    @Test
    fun yahooFallsBackToUsdAndTodayWhenMetadataAndRegularTimeAreMissing() {
        val source = YahooFinanceSource(
            fetcher = HttpTextFetcher { _, _ ->
                HttpResponse(
                    200,
                    yahooBody(
                        currency = null,
                        regularPrice = 8.5,
                        timestamps = listOf(Instant.parse("2023-12-01T00:00:00Z").epochSecond),
                        close = listOf(7.5),
                    ),
                )
            },
            nowEpochSeconds = { fixedNow },
            utcToday = { fixedToday },
        )

        val (quote, name) = source.fetchQuote("TESTUS", fallbackCurrency = "   ")

        assertEquals(8.5, quote.price, 0.0)
        assertEquals("USD", quote.currency)
        assertEquals(fixedToday, quote.date)
        assertNull(name)
    }

    @Test
    fun yahooFetchesFxFromCurrencyCnyPairAndUsesUtcToday() {
        var seenUrl = ""
        val source = YahooFinanceSource(
            fetcher = HttpTextFetcher { url, _ ->
                seenUrl = url
                HttpResponse(
                    200,
                    yahooBody(
                        currency = "CNY",
                        regularPrice = 7.25,
                        regularTime = Instant.parse("2024-01-09T23:30:00Z").epochSecond,
                        close = emptyList(),
                    ),
                )
            },
            nowEpochSeconds = { fixedNow },
            utcToday = { fixedToday },
        )

        val rate = source.fetchFxRate("USD")

        assertEquals(yahooChartUrl("USDCNY%3DX"), seenUrl)
        assertEquals(FxRate("USD", 7.25, fixedToday, "yahoo"), rate)
    }

    @Test
    fun yahooReportsHttpEmptyAndPriceFailuresInChinese() {
        val httpError = YahooFinanceSource(
            fetcher = HttpTextFetcher { _, _ -> HttpResponse(503, "unavailable") },
            nowEpochSeconds = { fixedNow },
            utcToday = { fixedToday },
        )
        assertChineseFailure("Yahoo", "HTTP 503") { httpError.fetchQuote("TESTUS") }
        assertChineseFailure("Yahoo", "HTTP 503") { httpError.fetchFxRate("USD") }

        val empty = YahooFinanceSource(
            fetcher = HttpTextFetcher { _, _ -> HttpResponse(200, "{\"chart\":{\"result\":[]}}") },
            nowEpochSeconds = { fixedNow },
            utcToday = { fixedToday },
        )
        assertChineseFailure("Yahoo", "为空") { empty.fetchQuote("TESTUS") }
        assertChineseFailure("Yahoo", "为空") { empty.fetchFxRate("USD") }

        val noPrice = YahooFinanceSource(
            fetcher = HttpTextFetcher { _, _ ->
                HttpResponse(200, yahooBody(currency = "USD", close = emptyList()))
            },
            nowEpochSeconds = { fixedNow },
            utcToday = { fixedToday },
        )
        assertChineseFailure("Yahoo", "价格") { noPrice.fetchQuote("TESTUS") }
    }

    @Test
    fun eastmoneyExtractsNameLatestPositiveNavAndShanghaiDate() {
        val earlierMs = Instant.parse("2023-12-31T16:00:00Z").toEpochMilli()
        val crossingMs = Instant.parse("2024-01-01T16:00:00Z").toEpochMilli()
        val nextMs = Instant.parse("2024-01-02T16:00:00Z").toEpochMilli()
        val body = eastmoneyJs(
            name = "虚构测试基金",
            net = """[
                {"x": $earlierMs, "y": 1.5},
                {"x": $crossingMs, "y": 2.345},
                {"x": $nextMs, "y": 0.0},
                {"x": $nextMs, "y": null}
            ]""".trimIndent(),
            ac = "[[$earlierMs, 9.99]]",
        )
        var seenUrl = ""
        var seenHeaders: Map<String, String> = emptyMap()
        val source = EastmoneySource(
            fetcher = HttpTextFetcher { url, headers ->
                seenUrl = url
                seenHeaders = headers
                HttpResponse(200, body)
            },
        )

        val (quote, name) = source.fetchQuote("999001")

        assertEquals("https://fund.eastmoney.com/pingzhongdata/999001.js", seenUrl)
        assertEquals("Mozilla/5.0", seenHeaders["User-Agent"])
        assertEquals("https://fundf10.eastmoney.com/jjjz_999001.html", seenHeaders["Referer"])
        assertEquals(Quote("999001", 2.345, "CNY", "2024-01-02", "eastmoney"), quote)
        assertEquals("虚构测试基金", name)

        val lookedUp = source.lookupAsset("999001.SZ")
        assertEquals(
            AssetLookupResult(
                key = "999001",
                ticker = "999001",
                name = "虚构测试基金",
                price = 2.345,
                currency = "CNY",
                date = "2024-01-02",
                source = "eastmoney",
            ),
            lookedUp,
        )
    }

    @Test
    fun eastmoneyFallsBackToAcWorthTrendWhenNetWorthTrendIsEmpty() {
        val firstMs = Instant.parse("2023-12-31T16:00:00Z").toEpochMilli()
        val crossingMs = Instant.parse("2024-01-01T16:00:00Z").toEpochMilli()
        val nextMs = Instant.parse("2024-01-02T16:00:00Z").toEpochMilli()
        val body = eastmoneyJs(
            name = "虚构累计基金",
            net = "[]",
            ac = "[[$firstMs, 3.1], [$crossingMs, 4.32], [$nextMs, 0.0]]",
        )
        val source = EastmoneySource(HttpTextFetcher { _, _ -> HttpResponse(200, body) })

        val (quote, name) = source.fetchQuote("999002.SH")

        assertEquals(Quote("999002", 4.32, "CNY", "2024-01-02", "eastmoney"), quote)
        assertEquals("虚构累计基金", name)
    }

    @Test
    fun eastmoneyReportsHttpEmptyAndMissingNavFailuresInChinese() {
        val httpError = EastmoneySource(HttpTextFetcher { _, _ -> HttpResponse(500, "error") })
        assertChineseFailure("天天基金", "HTTP 500") { httpError.fetchQuote("999001") }

        val empty = EastmoneySource(HttpTextFetcher { _, _ -> HttpResponse(200, "   ") })
        assertChineseFailure("天天基金", "为空") { empty.fetchQuote("999001") }

        val noNav = EastmoneySource(
            HttpTextFetcher { _, _ ->
                HttpResponse(200, eastmoneyJs(name = "虚构空基金", net = "[]", ac = "[]"))
            },
        )
        assertChineseFailure("天天基金", "净值") { noNav.fetchQuote("999001") }
    }

    @Test
    fun syncIsolatesFailuresAndUsesDistinctHoldingTargets() {
        val regularTime = Instant.parse("2024-01-02T23:30:00Z").epochSecond
        val crossingMs = Instant.parse("2024-01-01T16:00:00Z").toEpochMilli()
        val requested = Collections.synchronizedList(mutableListOf<String>())
        val fetcher = HttpTextFetcher { url, _ ->
            requested += url
            when {
                url.contains("/chart/TESTUS?") -> HttpResponse(
                    200,
                    yahooBody(
                        currency = "USD",
                        longName = "虚构美股",
                        regularPrice = 111.25,
                        regularTime = regularTime,
                        close = emptyList(),
                    ),
                )
                url.contains("/chart/999004.SS?") -> HttpResponse(500, "offline")
                url.contains("/chart/USDCNY%3DX?") -> HttpResponse(
                    200,
                    yahooBody(currency = "CNY", regularPrice = 7.25, regularTime = fixedNow),
                )
                url.contains("/chart/HKDCNY%3DX?") -> throw IOException("fx offline")
                url.contains("/pingzhongdata/999001.js") -> HttpResponse(
                    200,
                    eastmoneyJs(
                        name = "虚构基金",
                        net = "[{\"x\": $crossingMs, \"y\": 2.345}]",
                        ac = "[]",
                    ),
                )
                else -> HttpResponse(404, "unexpected: $url")
            }
        }
        val service = MarketDataSyncService(
            fetcher = fetcher,
            nowEpochSeconds = { fixedNow },
            utcToday = { fixedToday },
        )
        val assets = mapOf(
            "TESTUS" to Asset(
                key = "TESTUS",
                name = "TESTUS",
                ticker = "TESTUS",
                pool = Pool.OVERSEAS,
                currency = "USD",
            ),
            "999001" to Asset(
                key = "999001",
                name = "999001",
                ticker = "999001.SZ",
                pool = Pool.DOMESTIC,
                currency = "CNY",
            ),
            "999004.SS" to Asset(
                key = "999004.SS",
                name = "999004.SS",
                ticker = "999004.SS",
                pool = Pool.DOMESTIC,
                currency = "CNY",
            ),
        )
        val holdings = listOf(
            Holding(assetKey = "TESTUS", quantity = 1.0, costBasis = 10.0, currency = "USD", asOfDate = "2024-01-01"),
            Holding(assetKey = "TESTUS", quantity = 2.0, costBasis = 20.0, currency = "USD", asOfDate = "2024-01-01"),
            Holding(assetKey = "999001", quantity = 3.0, costBasis = 30.0, currency = "CNY", asOfDate = "2024-01-01"),
            Holding(assetKey = "999004.SS", quantity = 4.0, costBasis = 40.0, currency = "CNY", asOfDate = "2024-01-01"),
        )

        val result = service.syncAll(assets, holdings, setOf("USD", "HKD", "CNY"))

        assertEquals(setOf("TESTUS", "999001"), result.quotes.map { it.symbol }.toSet())
        val bySymbol = result.quotes.associateBy { it.symbol }
        assertEquals(Quote("TESTUS", 111.25, "USD", "2024-01-02", "yahoo"), bySymbol["TESTUS"])
        assertEquals(Quote("999001", 2.345, "CNY", "2024-01-02", "eastmoney"), bySymbol["999001"])
        assertEquals(listOf(FxRate("USD", 7.25, fixedToday, "yahoo")), result.fxRates)
        assertEquals(mapOf("TESTUS" to "虚构美股", "999001" to "虚构基金"), result.assetNames)
        assertEquals(listOf("999004.SS"), result.failedSymbols)
        assertEquals(listOf("HKD"), result.failedCurrencies)
        assertEquals(1, requested.count { it.contains("/chart/TESTUS?") })
        assertEquals(1, requested.count { it.contains("/chart/999004.SS?") })
        assertEquals(1, requested.count { it.contains("/chart/USDCNY%3DX?") })
        assertEquals(1, requested.count { it.contains("/chart/HKDCNY%3DX?") })
        assertEquals(5, requested.size)
    }

    @Test
    fun syncUsesDefaultFxCurrenciesAndHonorsConcurrencyLimit() {
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val started = CountDownLatch(2)
        val requested = Collections.synchronizedList(mutableListOf<String>())
        val fetcher = HttpTextFetcher { url, _ ->
            requested += url
            val current = active.incrementAndGet()
            maxActive.updateAndGet { previous -> maxOf(previous, current) }
            try {
                started.countDown()
                started.await(1, TimeUnit.SECONDS)
                val code = Regex("/chart/([A-Z]{3})CNY%3DX").find(url)?.groupValues?.get(1)
                    ?: error("unexpected FX URL: $url")
                val rate = when (code) {
                    "USD" -> 7.1
                    "HKD" -> 0.91
                    "JPY" -> 0.048
                    "SGD" -> 5.3
                    else -> error("unexpected currency: $code")
                }
                HttpResponse(200, yahooBody(currency = "CNY", regularPrice = rate, regularTime = fixedNow))
            } finally {
                active.decrementAndGet()
            }
        }
        val service = MarketDataSyncService(
            fetcher = fetcher,
            nowEpochSeconds = { fixedNow },
            utcToday = { fixedToday },
            concurrency = 2,
        )

        val result = service.syncAll(emptyMap(), emptyList(), setOf("CNY"))

        assertEquals(listOf("USD", "HKD", "JPY", "SGD"), result.fxRates.map { it.currency })
        assertTrue(result.fxRates.all { it.asOfDate == fixedToday && it.source == "yahoo" })
        assertTrue(result.quotes.isEmpty())
        assertTrue(result.failedSymbols.isEmpty())
        assertTrue(result.failedCurrencies.isEmpty())
        assertTrue(result.assetNames.isEmpty())
        assertEquals(2, maxActive.get())
        assertEquals(4, requested.size)
        val requestedCurrencies = requested.mapNotNull {
            Regex("/chart/([A-Z]{3})CNY%3DX").find(it)?.groupValues?.get(1)
        }.toSet()
        assertEquals(setOf("USD", "HKD", "JPY", "SGD"), requestedCurrencies)
    }

    @Test
    fun serviceRoutesFetchQuoteAndLookupAssetThroughTheSelectedSource() {
        val regularTime = Instant.parse("2024-01-02T23:30:00Z").epochSecond
        val crossingMs = Instant.parse("2024-01-01T16:00:00Z").toEpochMilli()
        val requested = mutableListOf<String>()
        val service = MarketDataSyncService(
            fetcher = HttpTextFetcher { url, _ ->
                requested += url
                when {
                    url.contains("/chart/TESTUS?") -> HttpResponse(
                        200,
                        yahooBody(
                            currency = "",
                            shortName = "虚构指数",
                            regularPrice = 55.5,
                            regularTime = regularTime,
                            close = emptyList(),
                        ),
                    )
                    url.contains("/pingzhongdata/999001.js") -> HttpResponse(
                        200,
                        eastmoneyJs(
                            name = "虚构基金",
                            net = "[{\"x\": $crossingMs, \"y\": 2.345}]",
                        ),
                    )
                    else -> HttpResponse(404, "unexpected: $url")
                }
            },
            nowEpochSeconds = { fixedNow },
            utcToday = { fixedToday },
        )

        val (quote, name) = service.fetchQuote("CUSTOM_KEY", " testus ", "HKD")
        assertEquals("CUSTOM_KEY", quote.symbol)
        assertEquals(55.5, quote.price, 0.0)
        assertEquals("HKD", quote.currency)
        assertEquals("yahoo", quote.source)
        assertEquals("虚构指数", name)
        assertTrue(requested.last().startsWith(yahooChartUrl("TESTUS")))

        assertEquals(
            AssetLookupResult(
                key = "TESTUS",
                ticker = "TESTUS",
                name = "虚构指数",
                price = 55.5,
                currency = "USD",
                date = "2024-01-02",
                source = "yahoo",
            ),
            service.lookupAsset(" testus "),
        )
        assertEquals(
            AssetLookupResult(
                key = "999001",
                ticker = "999001",
                name = "虚构基金",
                price = 2.345,
                currency = "CNY",
                date = "2024-01-02",
                source = "eastmoney",
            ),
            service.lookupAsset(" 999001.sz "),
        )
    }

    @Test
    fun marketRefreshParsesYahooMultiDayHistoryAndAddsLatestQuoteDate() {
        val t1 = Instant.parse("2024-01-02T21:00:00Z").epochSecond
        val t2 = Instant.parse("2024-01-03T21:00:00Z").epochSecond
        val regularTime = Instant.parse("2024-01-04T21:00:00Z").epochSecond
        val service = MarketDataSyncService(
            fetcher = HttpTextFetcher { url, _ ->
                assertTrue(url.contains("/chart/TESTUS?"))
                HttpResponse(
                    200,
                    yahooBody(
                        currency = "USD",
                        regularPrice = 12.5,
                        regularTime = regularTime,
                        timestamps = listOf(t1, t2),
                        adjclose = listOf(11.0, 12.0),
                        close = listOf(10.0, 11.5),
                    ),
                )
            },
            nowEpochSeconds = { fixedNow },
            utcToday = { fixedToday },
        )

        val fetched = service.fetchMarketQuote("CUSTOM_KEY", " testus ", "USD")

        assertEquals("CUSTOM_KEY", fetched.quote.symbol)
        assertEquals(12.5, fetched.quote.price, 0.0)
        assertEquals("2024-01-04", fetched.quote.date)
        assertEquals(
            listOf(
                PricePoint("CUSTOM_KEY", "2024-01-02", 11.0, 10.0, "USD"),
                PricePoint("CUSTOM_KEY", "2024-01-03", 12.0, 11.5, "USD"),
                PricePoint("CUSTOM_KEY", "2024-01-04", 12.5, 12.5, "USD"),
            ),
            fetched.prices,
        )
    }

    @Test
    fun eastmoneyHistoryUsesCumulativeCloseAndUnitNavRawClose() {
        val unit1 = Instant.parse("2024-01-01T16:00:00Z").toEpochMilli()
        val unit2 = Instant.parse("2024-01-02T16:00:00Z").toEpochMilli()
        val body = eastmoneyJs(
            name = "虚构历史基金",
            net = """[{"x": $unit1, "y": 2.0}, {"x": $unit2, "y": 2.1}]""",
            ac = "[[$unit1, 3.0], [$unit2, 3.2]]",
        )
        val source = EastmoneySource(HttpTextFetcher { _, _ -> HttpResponse(200, body) })

        val fetched = source.fetchQuoteWithHistory("999001")

        assertEquals("虚构历史基金", fetched.name)
        assertEquals(Quote("999001", 2.1, "CNY", "2024-01-03", "eastmoney"), fetched.quote)
        assertEquals(
            listOf(
                PricePoint("999001", "2024-01-02", 3.0, 2.0, "CNY"),
                PricePoint("999001", "2024-01-03", 3.2, 2.1, "CNY"),
            ),
            fetched.prices,
        )
    }

    private fun yahooChartUrl(encodedSymbol: String): String =
        "https://query1.finance.yahoo.com/v8/finance/chart/$encodedSymbol" +
            "?period1=${fixedNow - 14L * 86_400L}&period2=$fixedNow&interval=1d"

    private fun yahooBody(
        currency: String? = null,
        longName: String? = null,
        shortName: String? = null,
        regularPrice: Double? = null,
        regularTime: Long? = null,
        timestamps: List<Long> = emptyList(),
        adjclose: List<Double?>? = null,
        close: List<Double?> = emptyList(),
    ): String {
        val meta = buildList {
            if (currency != null) add("\"currency\": \"$currency\"")
            if (longName != null) add("\"longName\": \"$longName\"")
            if (shortName != null) add("\"shortName\": \"$shortName\"")
            if (regularPrice != null) add("\"regularMarketPrice\": $regularPrice")
            if (regularTime != null) add("\"regularMarketTime\": $regularTime")
        }.joinToString(", ")
        val indicators = buildList {
            if (adjclose != null) {
                add("\"adjclose\": [{\"adjclose\": ${nullableArray(adjclose)}}]")
            }
            add("\"quote\": [{\"close\": ${nullableArray(close)}}]")
        }.joinToString(", ")
        return """{"chart":{"result":[{"meta":{$meta},"timestamp":[${timestamps.joinToString(", ")}],"indicators":{$indicators}}]}}"""
    }

    private fun nullableArray(values: List<Double?>): String =
        values.joinToString(prefix = "[", postfix = "]", separator = ", ") { it?.toString() ?: "null" }

    private fun eastmoneyJs(name: String? = null, net: String? = null, ac: String? = null): String =
        buildString {
            if (name != null) append("var fS_name = \"$name\";\n")
            if (net != null) append("var Data_netWorthTrend = $net;\n")
            if (ac != null) append("var Data_ACWorthTrend = $ac;\n")
        }

    private fun assertChineseFailure(vararg fragments: String, block: () -> Unit) {
        try {
            block()
            fail("expected IllegalStateException")
        } catch (error: IllegalStateException) {
            val message = error.message.orEmpty()
            for (fragment in fragments) {
                assertTrue("message '$message' must contain '$fragment'", message.contains(fragment))
            }
            assertTrue("message must contain Chinese: '$message'", message.any { it in '\u4e00'..'\u9fff' })
        }
    }
}
