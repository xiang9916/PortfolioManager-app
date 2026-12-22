package io.portfoliomanager.android.ui

import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.AssetMarket
import io.portfoliomanager.android.domain.DefaultCatalog
import io.portfoliomanager.android.domain.Pool
import io.portfoliomanager.android.domain.HomePeriod
import io.portfoliomanager.android.domain.TxType
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round

/** 展示层格式化工具：纯 Kotlin，无 Android 依赖，便于复用与单测。 */

private val moneySymbols = DecimalFormatSymbols(Locale.US)
private val decimalFormats = ThreadLocal.withInitial { HashMap<String, DecimalFormat>() }
private val currencyPrefixByCode: Map<String, String> =
    DefaultCatalog.currencies.associate { it.code to it.symbol }
private val timeOfDayFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.US)

/** DecimalFormat 非线程安全：按线程缓存 pattern -> formatter，滚动/日历渲染不再新建对象。 */
private fun formatWithPattern(value: Double, pattern: String): String {
    val formats = requireNotNull(decimalFormats.get())
    val format = formats.getOrPut(pattern) {
        DecimalFormat(pattern, moneySymbols).apply {
            roundingMode = RoundingMode.HALF_UP
        }
    }
    return format.format(value)
}

private fun grouped(value: Double, decimals: Int): String {
    val pattern = if (decimals <= 0) "#,##0" else "#,##0." + "0".repeat(decimals)
    return formatWithPattern(value, pattern)
}

private fun hasVisibleDigits(text: String): Boolean = text.any { it in '1'..'9' }

/** 币种符号；未知币种回退为币种代码加空格。 */
fun currencyPrefix(currency: String): String {
    val code = currency.trim().uppercase(Locale.ROOT)
    return currencyPrefixByCode[code] ?: "$code "
}

/** 金额展示：默认两位小数、千分位分组；showCode 为 true 时显示币种代码。 */
fun formatMoney(amount: Double, currency: String, decimals: Int = 2, showCode: Boolean = false): String {
    if (!amount.isFinite()) return "--"
    val body = grouped(abs(amount), decimals)
    val sign = if (amount < 0.0 && hasVisibleDigits(body)) "-" else ""
    return if (showCode) {
        "$sign$body ${currency.trim().uppercase(Locale.ROOT)}"
    } else {
        "$sign${currencyPrefix(currency)}$body"
    }
}

/** 带正负号的金额：收入/利得正数显示 +，支出/亏损负数显示 -。 */
fun formatSignedMoney(amount: Double, currency: String, decimals: Int = 2, showCode: Boolean = false): String {
    if (!amount.isFinite()) return "--"
    val displayed = formatMoney(abs(amount), currency, decimals, showCode)
    return when {
        amount > 0.0 && hasVisibleDigits(displayed) -> "+$displayed"
        amount < 0.0 && hasVisibleDigits(displayed) -> "-$displayed"
        else -> displayed
    }
}

/** 紧凑金额：用于日历格、图表与市场小计。 */
fun formatCompactMoney(amount: Double, currency: String): String {
    if (!amount.isFinite()) return "--"
    val value = abs(amount)
    val prefix = if (amount < 0.0 && value >= 1.0) "-" else ""
    val symbol = currencyPrefix(currency)
    return when {
        value >= 100_000_000.0 -> "$prefix$symbol${trimTrailingZero(value / 100_000_000.0)}亿"
        value >= 10_000.0 -> "$prefix$symbol${trimTrailingZero(value / 10_000.0)}万"
        value >= 1.0 -> formatMoney(amount, currency, 0)
        value > 0.0 -> "$prefix$symbol<1"
        else -> formatMoney(0.0, currency, 0)
    }
}

private fun trimTrailingZero(value: Double): String =
    String.format(Locale.US, "%.1f", value).removeSuffix(".0")

/**
 * 走势图 Y 轴刻度：从 0 起步，步长向上取整到 1/2/5×10^n 的整数，永不出现小数或 ¥<1 刻度。
 * 全零数据没有可参考的量级，回退为 0/100/200/300 这类干净整数刻度。
 */
fun trendAxisTicks(values: List<Double>, tickCount: Int = 3): List<Double> {
    require(tickCount > 0) { "tickCount must be positive" }
    val dataMax = values.filter { it.isFinite() }.maxOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val step = if (dataMax <= 0.0) 100.0 else niceIntegerStep(dataMax / tickCount)
    return (0..tickCount).map { step * it }
}

private fun niceIntegerStep(rawStep: Double): Double {
    if (!rawStep.isFinite() || rawStep <= 1.0) return 1.0
    val exponent = floor(log10(rawStep))
    val magnitude = 10.0.pow(exponent)
    val normalized = rawStep / magnitude
    val nice = when {
        normalized <= 1.0 + 1e-9 -> 1.0
        normalized <= 2.0 + 1e-9 -> 2.0
        normalized <= 5.0 + 1e-9 -> 5.0
        else -> 10.0
    }
    return round(nice * magnitude).coerceAtLeast(1.0)
}

/** 份额/数量：最多保留四位小数并去掉末尾零。 */
fun formatQuantity(quantity: Double): String {
    if (!quantity.isFinite()) return "--"
    return BigDecimal.valueOf(quantity)
        .setScale(4, RoundingMode.HALF_UP)
        .stripTrailingZeros()
        .let { if (it.scale() < 0) it.setScale(0) else it }
        .toPlainString()
}

/** 百分比展示：value 已是百分数（例如 12.5 表示 12.50%）。 */
fun formatPercent(value: Double, decimals: Int = 2, signed: Boolean = true): String {
    if (!value.isFinite()) return "--"
    val body = grouped(abs(value), decimals)
    val sign = when {
        !signed -> ""
        value > 0.0 && hasVisibleDigits(body) -> "+"
        value < 0.0 && hasVisibleDigits(body) -> "-"
        else -> ""
    }
    return "$sign$body%"
}

/** 汇率等小数：最多给定位数，按需去尾零。 */
fun formatRate(rate: Double, maxDecimals: Int = 4): String {
    if (!rate.isFinite()) return "--"
    return BigDecimal.valueOf(rate)
        .setScale(maxDecimals, RoundingMode.HALF_UP)
        .stripTrailingZeros()
        .let { if (it.scale() < 0) it.setScale(0) else it }
        .toPlainString()
}

fun txTypeLabel(type: TxType): String = when (type) {
    TxType.EXPENSE -> "支出"
    TxType.INCOME -> "收入"
    TxType.TRANSFER -> "转账"
}

fun accountTypeLabel(type: AccountType): String = when (type) {
    AccountType.CASH -> "现金"
    AccountType.DEBIT -> "储蓄卡"
    AccountType.CREDIT -> "信用卡"
    AccountType.EWALLET -> "电子钱包"
    AccountType.BROKERAGE -> "证券账户"
    AccountType.RECEIVABLE -> "应收"
    AccountType.PAYABLE -> "应付"
}

/** 账户类型徽标文字：单字，避免依赖未内置的扩展图标。 */
fun accountTypeGlyph(type: AccountType): String = when (type) {
    AccountType.CASH -> "现"
    AccountType.DEBIT -> "储"
    AccountType.CREDIT -> "信"
    AccountType.EWALLET -> "钱"
    AccountType.BROKERAGE -> "券"
    AccountType.RECEIVABLE -> "收"
    AccountType.PAYABLE -> "付"
}

fun poolLabel(pool: Pool): String = if (pool == Pool.DOMESTIC) "境内" else "境外"

fun marketLabel(market: AssetMarket?): String = market?.let { "${it.name} ${it.displayName}" } ?: "市场未识别"

/** 收支分类徽标字：取分类名首字。 */
fun categoryGlyph(name: String): String = name.trim().take(1).ifEmpty { "类" }

fun formatShortDate(date: String): String = if (date.length >= 10) date.substring(5, 10) else date

fun weekdayLabel(date: String): String {
    val day = runCatching { LocalDate.parse(date).dayOfWeek }.getOrNull() ?: return ""
    return when (day) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }
}

fun monthTitle(yearMonth: String): String {
    val parsed = runCatching { YearMonth.parse(yearMonth) }.getOrNull() ?: return yearMonth
    return "${parsed.year}年${String.format(Locale.US, "%02d", parsed.monthValue)}月"
}

fun isValidDate(text: String): Boolean = runCatching { LocalDate.parse(text.trim()) }.isSuccess

fun parseAmount(text: String): Double? =
    text.trim().toDoubleOrNull()?.takeIf { it.isFinite() }

/** 输入框回填：不带千分位、不带多余尾零的纯数字文本。 */
fun plainNumber(value: Double): String {
    if (!value.isFinite()) return ""
    return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
}

/** 金额/份额输入过滤：仅保留数字与一个小数点。 */
fun sanitizeDecimalInput(raw: String): String {
    val builder = StringBuilder()
    var hasDot = false
    for (ch in raw) {
        when {
            ch in '0'..'9' -> builder.append(ch)
            ch == '.' && !hasDot -> {
                hasDot = true
                builder.append(ch)
            }
        }
    }
    return builder.toString()
}

/** 新交易的时间戳：今天保留当前时刻，其它日期落到当日正午附近以稳定排序。 */
fun timestampForDate(date: String, nowMillis: Long = System.currentTimeMillis()): Long {
    val parsed = runCatching { LocalDate.parse(date.trim()) }.getOrNull() ?: return nowMillis
    if (parsed == LocalDate.now()) return nowMillis
    return parsed.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}
/** 图标/卡片金额：去掉多余尾零（¥24、¥120.5），最多两位小数，带千分位分组。 */
fun formatTrimMoney(amount: Double, currency: String, signed: Boolean = false): String {
    if (!amount.isFinite()) return "--"
    val body = formatWithPattern(abs(amount), "#,##0.##")
    val visible = hasVisibleDigits(body)
    val sign = when {
        amount < 0.0 && visible -> "-"
        signed && amount > 0.0 && visible -> "+"
        else -> ""
    }
    return "$sign${currencyPrefix(currency)}$body"
}

fun formatTrimSignedMoney(amount: Double, currency: String): String =
    formatTrimMoney(amount, currency, signed = true)

/** 紧凑无分组金额：分类卡片等窄列使用，整数不显示 .00。 */
fun formatPlainTrimMoney(amount: Double, currency: String): String {
    if (!amount.isFinite()) return "--"
    val body = formatWithPattern(abs(amount), "0.##")
    val visible = hasVisibleDigits(body)
    val sign = if (amount < 0.0 && visible) "-" else ""
    return "$sign${currencyPrefix(currency)}$body"
}

/** 一天中的时刻 HH:mm（流水行右侧时间）。 */
fun formatTimeOfDay(millis: Long): String {
    if (millis <= 0L) return ""
    return runCatching {
        java.time.Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalTime()
            .format(timeOfDayFormatter)
    }.getOrDefault("")
}

/** 日期分组标题：M月d日。 */
fun formatMonthDay(date: String): String {
    val parsed = runCatching { LocalDate.parse(date.trim()) }.getOrNull() ?: return date
    return "${parsed.monthValue}月${parsed.dayOfMonth}日"
}

/** 主页顶栏中央文案：今天 / 本月 / 今年，历史锚点显示具体日期。 */
fun formatHomeAnchorLabel(period: HomePeriod, anchorDate: String, todayDate: String): String {
    val anchor = runCatching { LocalDate.parse(anchorDate.trim()) }.getOrNull() ?: return anchorDate
    val today = runCatching { LocalDate.parse(todayDate.trim()) }.getOrNull()
    return when (period) {
        HomePeriod.DAY -> if (today != null && anchor == today) "今天" else "${anchor.monthValue}月${anchor.dayOfMonth}日"
        HomePeriod.MONTH -> if (today != null && anchor.year == today.year && anchor.monthValue == today.monthValue) {
            "本月"
        } else {
            "${anchor.year}年${anchor.monthValue}月"
        }
        HomePeriod.YEAR -> if (today != null && anchor.year == today.year) "今年" else "${anchor.year}年"
    }
}
