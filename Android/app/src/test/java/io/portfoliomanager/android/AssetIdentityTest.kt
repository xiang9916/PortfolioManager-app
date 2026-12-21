package io.portfoliomanager.android

import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.AssetIdentity
import io.portfoliomanager.android.domain.AssetMarket
import io.portfoliomanager.android.domain.AssetTicker
import io.portfoliomanager.android.domain.Pool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetIdentityTest {
    @Test
    fun inferCoversAllFiveMarketsAndDisplayMetadata() {
        assertEquals(AssetMarket.US, AssetMarket.infer("MOCKUS"))
        assertEquals(AssetMarket.HK, AssetMarket.infer("TESTHK.HK"))
        assertEquals(AssetMarket.CN, AssetMarket.infer("999001.CN_FUND"))
        assertEquals(AssetMarket.JP, AssetMarket.infer("TESTJP.T"))
        assertEquals(AssetMarket.SG, AssetMarket.infer("TESTSG.SI"))

        assertEquals("美国", AssetMarket.US.displayName)
        assertEquals("香港", AssetMarket.HK.displayName)
        assertEquals("中国内地", AssetMarket.CN.displayName)
        assertEquals("日本", AssetMarket.JP.displayName)
        assertEquals("新加坡", AssetMarket.SG.displayName)

        assertEquals("USD", AssetMarket.US.defaultCurrency)
        assertEquals("HKD", AssetMarket.HK.defaultCurrency)
        assertEquals("CNY", AssetMarket.CN.defaultCurrency)
        assertEquals("JPY", AssetMarket.JP.defaultCurrency)
        assertEquals("SGD", AssetMarket.SG.defaultCurrency)

        assertEquals("美国 (US)", AssetMarket.US.displayLabel)
        assertEquals(Pool.DOMESTIC, AssetMarket.CN.pool)
        assertEquals(Pool.OVERSEAS, AssetMarket.US.pool)
        assertEquals(Pool.OVERSEAS, AssetMarket.HK.pool)
        assertEquals(Pool.OVERSEAS, AssetMarket.JP.pool)
        assertEquals(Pool.OVERSEAS, AssetMarket.SG.pool)
    }

    @Test
    fun inferCoversSuffixOrderShapeRulesAndUnsignedBoundaries() {
        assertEquals(AssetMarket.CN, AssetMarket.infer("999001.cn_fund"))
        assertEquals(AssetMarket.CN, AssetMarket.infer(" 999002.sz "))
        assertEquals(AssetMarket.CN, AssetMarket.infer("999003.sh"))
        assertEquals(AssetMarket.CN, AssetMarket.infer("999004.ss"))
        assertEquals(AssetMarket.HK, AssetMarket.infer("testhk.hk"))
        assertEquals(AssetMarket.JP, AssetMarket.infer("testjp.t"))
        assertEquals(AssetMarket.SG, AssetMarket.infer("testsg.si"))
        assertEquals(AssetMarket.US, AssetMarket.infer("MOCK-USD"))
        assertEquals(AssetMarket.CN, AssetMarket.infer("999005"))
        assertEquals(AssetMarket.US, AssetMarket.infer("TESTA"))
        assertNull(AssetMarket.infer("99901"))
        assertNull(AssetMarket.infer("9990010"))
        assertNull(AssetMarket.infer("MOCK US"))
        assertNull(AssetMarket.infer("   "))
        assertNull(AssetMarket.infer(null))
    }

    @Test
    fun canonicalResolvesEveryExactAlias() {
        val aliases = mapOf(
            "US" to AssetMarket.US, "USA" to AssetMarket.US, "U.S." to AssetMarket.US,
            "U.S" to AssetMarket.US, "UNITED_STATES" to AssetMarket.US, "US_MARKET" to AssetMarket.US,
            "NASDAQ" to AssetMarket.US, "NYSE" to AssetMarket.US, "AMEX" to AssetMarket.US,
            "ARCA" to AssetMarket.US, "BATS" to AssetMarket.US, "美国" to AssetMarket.US,
            "美股" to AssetMarket.US, "美" to AssetMarket.US,
            "HK" to AssetMarket.HK, "HKEX" to AssetMarket.HK, "SEHK" to AssetMarket.HK,
            "HONGKONG" to AssetMarket.HK, "HONG_KONG" to AssetMarket.HK, "香港" to AssetMarket.HK,
            "港股" to AssetMarket.HK, "港" to AssetMarket.HK,
            "CN" to AssetMarket.CN, "SH" to AssetMarket.CN, "SZ" to AssetMarket.CN,
            "SS" to AssetMarket.CN, "SSE" to AssetMarket.CN, "SZSE" to AssetMarket.CN,
            "CHINA" to AssetMarket.CN, "A" to AssetMarket.CN, "ASHARE" to AssetMarket.CN,
            "A_SHARE" to AssetMarket.CN, "CN_FUND" to AssetMarket.CN, "中国" to AssetMarket.CN,
            "A股" to AssetMarket.CN, "沪深" to AssetMarket.CN, "境内" to AssetMarket.CN,
            "JP" to AssetMarket.JP, "JPX" to AssetMarket.JP, "TSE" to AssetMarket.JP,
            "TOKYO" to AssetMarket.JP, "JAPAN" to AssetMarket.JP, "日本" to AssetMarket.JP,
            "日股" to AssetMarket.JP, "日" to AssetMarket.JP,
            "SG" to AssetMarket.SG, "SGX" to AssetMarket.SG, "SINGAPORE" to AssetMarket.SG,
            "新加坡" to AssetMarket.SG, "狮城" to AssetMarket.SG,
        )
        for ((alias, market) in aliases) {
            assertEquals("alias $alias", market, AssetMarket.canonical(alias))
        }
        assertEquals(AssetMarket.HK, AssetMarket.canonical("  hkex  "))
        assertNull(AssetMarket.canonical("HONG KONG"))
        assertNull(AssetMarket.canonical("UNRECOGNIZED"))
        assertNull(AssetMarket.canonical("   "))
        assertNull(AssetMarket.canonical(null))
    }

    @Test
    fun canonicalUsesFuzzyRulesInSwiftOrder() {
        assertEquals(AssetMarket.US, AssetMarket.canonical("NYSE ARCA"))
        assertEquals(AssetMarket.US, AssetMarket.canonical("AMEX GLOBAL"))
        assertEquals(AssetMarket.HK, AssetMarket.canonical("HKEX MAIN BOARD"))
        assertEquals(AssetMarket.HK, AssetMarket.canonical("SEHK MAIN BOARD"))
        assertEquals(AssetMarket.CN, AssetMarket.canonical("SHANGHAI CONNECT"))
        assertEquals(AssetMarket.CN, AssetMarket.canonical("SHENZHEN CONNECT"))
        assertEquals(AssetMarket.JP, AssetMarket.canonical("TOKYO STOCK EXCHANGE"))
        assertEquals(AssetMarket.JP, AssetMarket.canonical("JAPAN EXCHANGE GROUP"))
        assertEquals(AssetMarket.JP, AssetMarket.canonical("JPX PRIME"))
        assertEquals(AssetMarket.SG, AssetMarket.canonical("SINGAPORE EXCHANGE"))
        assertEquals(AssetMarket.SG, AssetMarket.canonical("SGX MAINBOARD"))
    }

    @Test
    fun resolvePrefersMarketAliasThenTickerInference() {
        assertEquals(AssetMarket.HK, AssetMarket.resolve("HKEX", "MOCKUS"))
        assertEquals(AssetMarket.JP, AssetMarket.resolve("UNRECOGNIZED", "TESTJP.T"))
        assertEquals(AssetMarket.CN, AssetMarket.resolve("cn_fund", "MOCKUS"))
        assertNull(AssetMarket.resolve("UNRECOGNIZED", "not a ticker"))
        assertNull(AssetMarket.resolve(null, null))
    }

    @Test
    fun poolFollowsResolvedMarketThenCurrencyFallback() {
        assertEquals(Pool.DOMESTIC, AssetMarket.pool(null, "999001.CN_FUND", "USD"))
        assertEquals(Pool.DOMESTIC, AssetMarket.pool("CN", "MOCKUS", "USD"))
        assertEquals(Pool.OVERSEAS, AssetMarket.pool("HKEX", "MOCKUS", "CNY"))
        assertEquals(Pool.OVERSEAS, AssetMarket.pool(null, "TESTSG.SI", "CNY"))
        assertEquals(Pool.DOMESTIC, AssetMarket.pool("UNRECOGNIZED", "not a ticker", "cny"))
        assertEquals(Pool.OVERSEAS, AssetMarket.pool("UNRECOGNIZED", "not a ticker", "USD"))
        assertEquals(Pool.OVERSEAS, AssetMarket.pool(null, null, ""))
        assertEquals("domestic", Pool.DOMESTIC.wireValue)
        assertEquals("overseas", Pool.OVERSEAS.wireValue)
    }

    @Test
    fun sixDigitFundRecognitionHonorsSuffixesAndSsBoundary() {
        assertEquals("999001", AssetTicker.fundCode("999001"))
        assertEquals("999001", AssetTicker.fundCode(" 999001.cn_fund "))
        assertEquals("999002", AssetTicker.fundCode("999002.SZ"))
        assertEquals("999003", AssetTicker.fundCode("999003.sh"))
        assertNull(AssetTicker.fundCode("999004.SS"))
        assertNull(AssetTicker.fundCode("99901"))
        assertNull(AssetTicker.fundCode("9990010"))
        assertNull(AssetTicker.fundCode("MOCKUS"))
        assertNull(AssetTicker.fundCode(""))
        assertNull(AssetTicker.fundCode(null))

        assertEquals("999001", AssetTicker.canonical("999001.sz"))
        assertEquals("999004.SS", AssetTicker.canonical("999004.ss"))
        assertEquals("TESTHK.HK", AssetTicker.canonical("  testhk.hk "))
        assertEquals("", AssetTicker.canonical(null))
        assertEquals("", AssetTicker.canonical("   "))
    }

    @Test
    fun effectiveTickerPrefersNonBlankTickerAndFallsBackToKey() {
        assertEquals("KEYA", AssetTicker.effectiveTicker("KEYA", null))
        assertEquals("KEYA", AssetTicker.effectiveTicker("KEYA", "   "))
        assertEquals("TESTHK.HK", AssetTicker.effectiveTicker("KEYA", " TESTHK.HK "))
    }

    @Test
    fun identityDerivesCanonicalTickerFundCodeMarketAndPool() {
        val fund = AssetIdentity(key = "ignored", ticker = " 999001.cn_fund ", marketRaw = null, currency = "CNY")
        assertEquals("999001.cn_fund", fund.effectiveTicker)
        assertEquals("999001", fund.canonicalTicker)
        assertEquals("999001", fund.fundCode)
        assertEquals(AssetMarket.CN, fund.resolvedMarket)
        assertEquals(Pool.DOMESTIC, fund.resolvedPool)

        val ssBoundary = AssetIdentity(key = "a", ticker = "999004.SS", marketRaw = null, currency = "CNY")
        assertEquals("999004.SS", ssBoundary.canonicalTicker)
        assertNull(ssBoundary.fundCode)
        assertEquals(AssetMarket.CN, ssBoundary.resolvedMarket)
        assertEquals(Pool.DOMESTIC, ssBoundary.resolvedPool)

        val hk = AssetIdentity(key = "TESTHK.HK", ticker = "   ", marketRaw = null, currency = "HKD")
        assertEquals("TESTHK.HK", hk.effectiveTicker)
        assertEquals("TESTHK.HK", hk.canonicalTicker)
        assertNull(hk.fundCode)
        assertEquals(AssetMarket.HK, hk.resolvedMarket)
        assertEquals(Pool.OVERSEAS, hk.resolvedPool)

        val jp = AssetIdentity(key = "jp", ticker = "TESTJP.T", marketRaw = null, currency = "JPY")
        assertEquals(AssetMarket.JP, jp.resolvedMarket)
        assertEquals(Pool.OVERSEAS, jp.resolvedPool)
        val sg = AssetIdentity(key = "sg", ticker = "TESTSG.SI", marketRaw = null, currency = "SGD")
        assertEquals(AssetMarket.SG, sg.resolvedMarket)
        assertEquals(Pool.OVERSEAS, sg.resolvedPool)
        val us = AssetIdentity(key = "us", ticker = "MOCKUS", marketRaw = null, currency = "USD")
        assertEquals(AssetMarket.US, us.resolvedMarket)
        assertEquals(Pool.OVERSEAS, us.resolvedPool)

        val override = AssetIdentity(key = "override", ticker = "TESTHK.HK", marketRaw = "NASDAQ", currency = "HKD")
        assertEquals(AssetMarket.US, override.resolvedMarket)
        assertEquals(Pool.OVERSEAS, override.resolvedPool)

        val fallback = AssetIdentity(key = "unknown-key", ticker = "???", marketRaw = null, currency = "cny")
        assertNull(fallback.resolvedMarket)
        assertEquals(Pool.DOMESTIC, fallback.resolvedPool)
    }

    @Test
    fun identityFromAssetMatchesStoredFieldsAndTickerInference() {
        val asset = Asset(
            key = "MOCKUS",
            name = "Mock US",
            ticker = "MOCKUS",
            market = null,
            pool = Pool.OVERSEAS,
            currency = "USD",
        )
        val identity = AssetIdentity.from(asset)
        assertEquals("MOCKUS", identity.canonicalTicker)
        assertNull(identity.fundCode)
        assertEquals(AssetMarket.US, identity.resolvedMarket)
        assertEquals(Pool.OVERSEAS, identity.resolvedPool)
        assertTrue(identity.market == AssetMarket.US)
    }
}
