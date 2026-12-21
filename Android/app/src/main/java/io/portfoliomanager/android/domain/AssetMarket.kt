package io.portfoliomanager.android.domain

import java.util.Locale

/** 标的所属市场闭集。展示名、默认币种与池归属的唯一来源。 */
enum class AssetMarket(val displayName: String, val defaultCurrency: String) {
    US("美国", "USD"),
    HK("香港", "HKD"),
    CN("中国内地", "CNY"),
    JP("日本", "JPY"),
    SG("新加坡", "SGD");

    val displayLabel: String get() = "$displayName ($name)"

    /** 中国内地归境内；其余市场归境外。 */
    val pool: Pool get() = if (this == CN) Pool.DOMESTIC else Pool.OVERSEAS

    companion object {
        private val aliases: Map<String, AssetMarket> = mapOf(
            "US" to US, "USA" to US, "U.S." to US, "U.S" to US,
            "UNITED_STATES" to US, "US_MARKET" to US,
            "NASDAQ" to US, "NYSE" to US, "AMEX" to US, "ARCA" to US, "BATS" to US,
            "美国" to US, "美股" to US, "美" to US,
            "HK" to HK, "HKEX" to HK, "SEHK" to HK, "HONGKONG" to HK, "HONG_KONG" to HK,
            "香港" to HK, "港股" to HK, "港" to HK,
            "CN" to CN, "SH" to CN, "SZ" to CN, "SS" to CN, "SSE" to CN, "SZSE" to CN,
            "CHINA" to CN, "A" to CN, "ASHARE" to CN, "A_SHARE" to CN, "CN_FUND" to CN,
            "中国" to CN, "A股" to CN, "沪深" to CN, "境内" to CN,
            "JP" to JP, "JPX" to JP, "TSE" to JP, "TOKYO" to JP, "JAPAN" to JP,
            "日本" to JP, "日股" to JP, "日" to JP,
            "SG" to SG, "SGX" to SG, "SINGAPORE" to SG, "新加坡" to SG, "狮城" to SG,
        )

        private val fuzzy: List<Pair<String, AssetMarket>> = listOf(
            "NASDAQ" to US, "NYSE" to US, "AMEX" to US, "ARCA" to US,
            "HKEX" to HK, "SEHK" to HK,
            "SHANGHAI" to CN, "SHENZHEN" to CN,
            "TOKYO" to JP, "JAPAN" to JP, "JPX" to JP,
            "SINGAPORE" to SG, "SGX" to SG,
        )

        /** 任意原文归一成闭集市场；精确别名优先，其次按固定顺序做包含匹配。 */
        fun canonical(raw: String?): AssetMarket? {
            if (raw == null) return null
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val upper = trimmed.uppercase(Locale.ROOT)
            aliases[upper]?.let { return it }
            for ((needle, market) in fuzzy) {
                if (upper.contains(needle)) return market
            }
            return null
        }

        /** 从 ticker 形态/后缀推断市场，规则顺序与 Swift 实现一致。 */
        fun infer(ticker: String?): AssetMarket? {
            if (ticker == null) return null
            val t = ticker.trim().uppercase(Locale.ROOT)
            if (t.isEmpty()) return null
            return when {
                t.endsWith(".CN_FUND") -> CN
                t.endsWith(".HK") -> HK
                t.endsWith(".T") -> JP
                t.endsWith(".SI") -> SG
                t.endsWith(".SZ") || t.endsWith(".SH") || t.endsWith(".SS") -> CN
                t.endsWith("-USD") -> US
                t.length == 6 && t.all { it in '0'..'9' } -> CN
                t.all { it in 'A'..'Z' } -> US
                else -> null
            }
        }

        /** 已填的 market（归一化）优先，其次 ticker 推断。 */
        fun resolve(marketRaw: String?, ticker: String?): AssetMarket? =
            canonical(marketRaw) ?: infer(ticker)

        /** 市场解析不出来时按币种回退：CNY 境内，其余境外。 */
        fun pool(marketRaw: String?, ticker: String?, currency: String): Pool {
            resolve(marketRaw, ticker)?.let { return it.pool }
            return if (currency.uppercase(Locale.ROOT) == "CNY") Pool.DOMESTIC else Pool.OVERSEAS
        }
    }
}

/** 资金池归属，仅境内/境外两态。 */
enum class Pool(val wireValue: String) {
    DOMESTIC("domestic"),
    OVERSEAS("overseas"),
}
