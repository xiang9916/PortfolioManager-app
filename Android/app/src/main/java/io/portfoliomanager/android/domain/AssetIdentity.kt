package io.portfoliomanager.android.domain

import java.util.Locale

/** 代码规范化：全仓唯一的代码规则入口。 */
object AssetTicker {
    private val fundSuffixes = listOf(".CN_FUND", ".SZ", ".SH")

    /** 去空白、转大写；6 位境内基金代码去掉 .CN_FUND/.SZ/.SH 后缀。.SS 不是基金后缀。 */
    fun canonical(raw: String?): String {
        if (raw == null) return ""
        val upper = raw.trim().uppercase(Locale.ROOT)
        if (upper.isEmpty()) return ""
        return fundCode(upper) ?: upper
    }

    /** 裸 6 位数字或带基金后缀的 6 位数字代码；否则 null。 */
    fun fundCode(raw: String?): String? {
        if (raw == null) return null
        val upper = raw.trim().uppercase(Locale.ROOT)
        if (upper.isEmpty()) return null
        for (suffix in fundSuffixes) {
            if (upper.endsWith(suffix)) {
                val body = upper.dropLast(suffix.length)
                return if (isSixDigits(body)) body else null
            }
        }
        return if (isSixDigits(upper)) upper else null
    }

    /** 非空 ticker 优先（去首尾空白），空或缺省按 key 兜底。 */
    fun effectiveTicker(key: String, ticker: String?): String {
        if (ticker != null) {
            val trimmed = ticker.trim()
            if (trimmed.isNotEmpty()) return trimmed
        }
        return key
    }

    private fun isSixDigits(text: String): Boolean =
        text.length == 6 && text.all { it in '0'..'9' }
}

/** 一个资产的身份：规范化代码、基金代码、市场、池与币种。 */
data class AssetIdentity(
    val key: String,
    val ticker: String? = null,
    val marketRaw: String? = null,
    val currency: String = "CNY",
) {
    val effectiveTicker: String = AssetTicker.effectiveTicker(key, ticker)
    val canonicalTicker: String = AssetTicker.canonical(effectiveTicker)
    val fundCode: String? = AssetTicker.fundCode(effectiveTicker)
    val resolvedMarket: AssetMarket? = AssetMarket.resolve(marketRaw, effectiveTicker)
    val resolvedPool: Pool = AssetMarket.pool(marketRaw, effectiveTicker, currency)

    val market: AssetMarket? get() = resolvedMarket
    val pool: Pool get() = resolvedPool

    companion object {
        fun from(asset: Asset): AssetIdentity = AssetIdentity(
            key = asset.key,
            ticker = asset.ticker,
            marketRaw = asset.market?.name,
            currency = asset.currency,
        )
    }
}
