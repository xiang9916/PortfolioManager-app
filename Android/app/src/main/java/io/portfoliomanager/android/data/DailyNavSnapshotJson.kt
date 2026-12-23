package io.portfoliomanager.android.data

import io.portfoliomanager.android.domain.DailyHoldingBaseline
import io.portfoliomanager.android.domain.DailyStrategySnapshot

/** 每日净值快照策略明细/持仓基线的 JSON 编解码；字段名与 macOS Codable 模型一致。 */
internal object DailyNavSnapshotJson {
    fun strategiesValue(list: List<DailyStrategySnapshot>): JsonValue.JsonArray =
        JsonValue.JsonArray(list.map { item ->
            JsonValue.JsonObject(linkedMapOf(
                "groupId" to item.groupId.toJsonValue(),
                "groupName" to item.groupName.toJsonValue(),
                "marketValue" to item.marketValue.toJsonValue(),
                "cost" to item.cost.toJsonValue(),
            ))
        })

    fun baselinesValue(list: List<DailyHoldingBaseline>): JsonValue.JsonArray =
        JsonValue.JsonArray(list.map { item ->
            JsonValue.JsonObject(linkedMapOf(
                "assetKey" to item.assetKey.toJsonValue(),
                "quantity" to item.quantity.toJsonValue(),
                "costBasis" to item.costBasis.toJsonValue(),
                "currency" to item.currency.toJsonValue(),
                "pool" to item.pool.toJsonValue(),
                "strategyGroupId" to item.strategyGroupId.toJsonValue(),
                "strategyGroupName" to item.strategyGroupName.toJsonValue(),
            ))
        })

    fun encodeStrategiesText(list: List<DailyStrategySnapshot>): String =
        SimpleJson.stringify(strategiesValue(list), pretty = false, sortKeys = false)

    fun encodeBaselinesText(list: List<DailyHoldingBaseline>): String =
        SimpleJson.stringify(baselinesValue(list), pretty = false, sortKeys = false)

    fun parseStrategies(raw: String?): List<DailyStrategySnapshot> {
        if (raw.isNullOrBlank()) return emptyList()
        val value = runCatching { SimpleJson.parse(raw) }.getOrNull() ?: return emptyList()
        return strategiesFromValue(value)
    }

    fun parseBaselines(raw: String?): List<DailyHoldingBaseline> {
        if (raw.isNullOrBlank()) return emptyList()
        val value = runCatching { SimpleJson.parse(raw) }.getOrNull() ?: return emptyList()
        return baselinesFromValue(value)
    }

    /** 兼容 JSON 字符串（DB/macOS 备份）与直接嵌套数组两种形态，键名兼容 camelCase/snake_case。 */
    fun strategiesFromValue(value: JsonValue?): List<DailyStrategySnapshot> {
        val array = arrayValue(value) ?: return emptyList()
        return array.items.mapNotNull { item ->
            val row = item as? JsonValue.JsonObject ?: return@mapNotNull null
            val groupId = row.str("groupId") ?: row.str("group_id") ?: return@mapNotNull null
            val groupName = row.str("groupName") ?: row.str("group_name") ?: return@mapNotNull null
            DailyStrategySnapshot(
                groupId = groupId,
                groupName = groupName,
                marketValue = number(row, "marketValue", "market_value") ?: 0.0,
                cost = number(row, "cost") ?: 0.0,
            )
        }
    }

    fun baselinesFromValue(value: JsonValue?): List<DailyHoldingBaseline> {
        val array = arrayValue(value) ?: return emptyList()
        return array.items.mapNotNull { item ->
            val row = item as? JsonValue.JsonObject ?: return@mapNotNull null
            val assetKey = row.str("assetKey") ?: row.str("asset_key") ?: return@mapNotNull null
            val currency = row.str("currency") ?: return@mapNotNull null
            val pool = row.str("pool") ?: return@mapNotNull null
            val strategyGroupId = row.str("strategyGroupId")
                ?: row.str("strategy_group_id") ?: return@mapNotNull null
            val strategyGroupName = row.str("strategyGroupName")
                ?: row.str("strategy_group_name") ?: return@mapNotNull null
            DailyHoldingBaseline(
                assetKey = assetKey,
                quantity = number(row, "quantity") ?: 0.0,
                costBasis = number(row, "costBasis", "cost_basis") ?: 0.0,
                currency = currency,
                pool = pool,
                strategyGroupId = strategyGroupId,
                strategyGroupName = strategyGroupName,
            )
        }
    }

    private fun arrayValue(value: JsonValue?): JsonValue.JsonArray? = when (value) {
        is JsonValue.JsonArray -> value
        is JsonValue.JsonString -> {
            if (value.value.isBlank()) null else {
                runCatching { SimpleJson.parse(value.value) }.getOrNull() as? JsonValue.JsonArray
            }
        }
        else -> null
    }

    private fun number(row: JsonValue.JsonObject, vararg keys: String): Double? {
        for (key in keys) {
            row.dbl(key)?.let { return it }
            row.str(key)?.toDoubleOrNull()?.let { return it }
        }
        return null
    }
}
