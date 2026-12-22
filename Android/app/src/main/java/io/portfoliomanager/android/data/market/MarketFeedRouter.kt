package io.portfoliomanager.android.data.market

import io.portfoliomanager.android.domain.AssetTicker

object MarketFeedRouter {
    fun resolve(key: String, ticker: String? = null): MarketFeed? {
        val effective = AssetTicker.effectiveTicker(key, ticker)
        val fundCode = AssetTicker.fundCode(effective)
        if (fundCode != null) return MarketFeed(FeedKind.EASTMONEY, fundCode)
        val canonical = AssetTicker.canonical(effective)
        if (canonical.isNotEmpty()) return MarketFeed(FeedKind.YAHOO, canonical)
        return null
    }
}
