package io.portfoliomanager.android.data

/** RFC 8259 JSON tree with no external dependencies. */
sealed interface JsonValue {
    data class JsonObject(val entries: Map<String, JsonValue>) : JsonValue
    data class JsonArray(val items: List<JsonValue>) : JsonValue
    data class JsonString(val value: String) : JsonValue
    data class JsonNumber(val raw: String, val doubleValue: Double, val longValue: Long?) : JsonValue {
        // Numbers are compared by value so 1, 1.0 and 1e0 stay equal across a stringify/parse round-trip.
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is JsonNumber) return false
            if (longValue != null && other.longValue != null) return longValue == other.longValue
            return doubleValue == other.doubleValue
        }

        override fun hashCode(): Int {
            val integral = longValue ?: if (doubleValue.isFinite() && doubleValue == Math.rint(doubleValue) &&
                kotlin.math.abs(doubleValue) <= 9_007_199_254_740_992.0) doubleValue.toLong() else null
            return integral?.hashCode() ?: doubleValue.hashCode()
        }
    }
    data class JsonBool(val value: Boolean) : JsonValue
    data object JsonNull : JsonValue
}

typealias JsonObject = JsonValue.JsonObject
typealias JsonArray = JsonValue.JsonArray
typealias JsonString = JsonValue.JsonString
typealias JsonNumber = JsonValue.JsonNumber
typealias JsonBool = JsonValue.JsonBool

/** Flat alias for the null singleton; JsonValue.JsonNull remains the canonical spelling. */
val JsonNull: JsonValue = JsonValue.JsonNull

/** Pure Kotlin JSON parser and pretty/compact serializer. */
object SimpleJson {
    private val numberPattern = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")
    private const val MAX_DEPTH = 1000

    fun parse(input: String): JsonValue {
        val parser = Parser(input)
        val value = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.atEnd()) parser.fail("trailing content")
        return value
    }

    fun stringify(value: JsonValue, pretty: Boolean = true, sortKeys: Boolean = true): String {
        val out = StringBuilder()
        writeValue(out, value, pretty, sortKeys, 0)
        return out.toString()
    }

    private fun writeValue(out: StringBuilder, value: JsonValue, pretty: Boolean, sortKeys: Boolean, depth: Int) {
        when (value) {
            is JsonValue.JsonNull -> out.append("null")
            is JsonValue.JsonBool -> out.append(if (value.value) "true" else "false")
            is JsonValue.JsonString -> writeString(out, value.value)
            is JsonValue.JsonNumber -> writeNumber(out, value)
            is JsonValue.JsonArray -> writeArray(out, value, pretty, sortKeys, depth)
            is JsonValue.JsonObject -> writeObject(out, value, pretty, sortKeys, depth)
        }
    }

    private fun writeArray(out: StringBuilder, array: JsonValue.JsonArray, pretty: Boolean, sortKeys: Boolean, depth: Int) {
        if (array.items.isEmpty()) { out.append("[]"); return }
        if (!pretty) {
            out.append('[')
            array.items.forEachIndexed { index, item ->
                if (index > 0) out.append(',')
                writeValue(out, item, false, sortKeys, depth + 1)
            }
            out.append(']')
            return
        }
        out.append("[\n")
        array.items.forEachIndexed { index, item ->
            if (index > 0) out.append(",\n")
            indent(out, depth + 1)
            writeValue(out, item, true, sortKeys, depth + 1)
        }
        out.append('\n')
        indent(out, depth)
        out.append(']')
    }

    private fun writeObject(out: StringBuilder, obj: JsonValue.JsonObject, pretty: Boolean, sortKeys: Boolean, depth: Int) {
        val keys = if (sortKeys) obj.entries.keys.sorted() else obj.entries.keys.toList()
        if (keys.isEmpty()) { out.append("{}"); return }
        if (!pretty) {
            out.append('{')
            keys.forEachIndexed { index, key ->
                if (index > 0) out.append(',')
                writeString(out, key)
                out.append(':')
                writeValue(out, obj.entries.getValue(key), false, sortKeys, depth + 1)
            }
            out.append('}')
            return
        }
        out.append("{\n")
        keys.forEachIndexed { index, key ->
            if (index > 0) out.append(",\n")
            indent(out, depth + 1)
            writeString(out, key)
            out.append(": ")
            writeValue(out, obj.entries.getValue(key), true, sortKeys, depth + 1)
        }
        out.append('\n')
        indent(out, depth)
        out.append('}')
    }

    private fun indent(out: StringBuilder, depth: Int) {
        repeat(depth) { out.append("  ") }
    }

    private fun writeString(out: StringBuilder, text: String) {
        out.append('"')
        for (ch in text) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (ch.code < 0x20) {
                    out.append("\\u")
                    out.append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    out.append(ch)
                }
            }
        }
        out.append('"')
    }

    private fun writeNumber(out: StringBuilder, number: JsonValue.JsonNumber) {
        val d = number.doubleValue
        val long = number.longValue
        if (d.isFinite()) {
            if (long != null) { out.append(long); return }
            if (d == Math.rint(d) && kotlin.math.abs(d) <= 9_007_199_254_740_992.0) {
                out.append(d.toLong())
                return
            }
            out.append(d.toString())
            return
        }
        if (numberPattern.matches(number.raw)) { out.append(number.raw); return }
        throw IllegalArgumentException("Cannot serialize non-finite JSON number: ${number.raw}")
    }

    private class Parser(private val source: String) {
        private var index = 0
        private var depth = 0

        fun atEnd(): Boolean = index >= source.length

        fun skipWhitespace() {
            while (index < source.length) {
                val c = source[index]
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') index++ else break
            }
        }

        fun fail(message: String): Nothing {
            var line = 1
            var column = 1
            for (i in 0 until minOf(index, source.length)) {
                if (source[i] == '\n') { line++; column = 1 } else column++
            }
            throw IllegalArgumentException("Invalid JSON at line $line, column $column (index $index): $message")
        }

        fun parseValue(): JsonValue {
            skipWhitespace()
            if (atEnd()) fail("unexpected end of input")
            return when (val c = source[index]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> JsonValue.JsonString(parseString())
                't' -> parseLiteral("true", JsonValue.JsonBool(true))
                'f' -> parseLiteral("false", JsonValue.JsonBool(false))
                'n' -> parseLiteral("null", JsonValue.JsonNull)
                '-', in '0'..'9' -> parseNumber()
                else -> fail("unexpected character '$c'")
            }
        }

        private fun parseLiteral(text: String, value: JsonValue): JsonValue {
            if (!source.startsWith(text, index)) fail("invalid literal, expected $text")
            index += text.length
            return value
        }

        private fun enter() {
            depth++
            if (depth > MAX_DEPTH) fail("nesting too deep (max $MAX_DEPTH)")
        }

        private fun parseObject(): JsonValue.JsonObject {
            enter()
            index++
            val entries = LinkedHashMap<String, JsonValue>()
            skipWhitespace()
            if (peek() == '}') { index++; depth--; return JsonValue.JsonObject(entries) }
            while (true) {
                skipWhitespace()
                if (peek() != '"') fail("expected string key in object")
                val key = parseString()
                skipWhitespace()
                if (peek() != ':') fail("expected ':' after object key")
                index++
                val value = parseValue()
                entries[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> { index++ }
                    '}' -> { index++; depth--; return JsonValue.JsonObject(entries) }
                    null -> fail("unterminated object")
                    else -> fail("expected ',' or '}' in object")
                }
            }
        }

        private fun parseArray(): JsonValue.JsonArray {
            enter()
            index++
            val items = ArrayList<JsonValue>()
            skipWhitespace()
            if (peek() == ']') { index++; depth--; return JsonValue.JsonArray(items) }
            while (true) {
                val value = parseValue()
                items += value
                skipWhitespace()
                when (peek()) {
                    ',' -> { index++ }
                    ']' -> { index++; depth--; return JsonValue.JsonArray(items) }
                    null -> fail("unterminated array")
                    else -> fail("expected ',' or ']' in array")
                }
            }
        }

        private fun parseString(): String {
            index++
            val out = StringBuilder()
            while (index < source.length) {
                val c = source[index++]
                when {
                    c == '"' -> return out.toString()
                    c == '\\' -> {
                        if (atEnd()) fail("unterminated escape sequence")
                        when (val escape = source[index++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (index + 4 > source.length) fail("incomplete \\uXXXX escape")
                                val hex = source.substring(index, index + 4)
                                if (!hex.all { it.isHexDigit() }) fail("invalid \\uXXXX escape '$hex'")
                                out.append(hex.toInt(16).toChar())
                                index += 4
                            }
                            else -> fail("invalid escape '\\$escape'")
                        }
                    }
                    c.code < 0x20 -> fail("unescaped control character in string")
                    else -> out.append(c)
                }
            }
            fail("unterminated string")
        }

        private fun parseNumber(): JsonValue.JsonNumber {
            val start = index
            if (peek() == '-') { index++; if (atEnd()) fail("incomplete number") }
            when (val first = peek()) {
                '0' -> {
                    index++
                    if (peek()?.let { it in '0'..'9' } == true) fail("leading zeros are not allowed")
                }
                in '1'..'9' -> {
                    index++
                    while (peek()?.let { it in '0'..'9' } == true) index++
                }
                null -> fail("incomplete number")
                else -> fail("invalid number starting with '$first'")
            }
            if (peek() == '.') {
                index++
                if (peek()?.let { it in '0'..'9' } != true) fail("expected digit after decimal point")
                while (peek()?.let { it in '0'..'9' } == true) index++
            }
            if (peek() == 'e' || peek() == 'E') {
                index++
                if (peek() == '+' || peek() == '-') index++
                if (peek()?.let { it in '0'..'9' } != true) fail("expected digit in exponent")
                while (peek()?.let { it in '0'..'9' } == true) index++
            }
            val raw = source.substring(start, index)
            val doubleValue = raw.toDoubleOrNull() ?: fail("invalid number '$raw'")
            val hasFractionOrExponent = raw.indexOf('.') >= 0 || raw.indexOf('e') >= 0 || raw.indexOf('E') >= 0
            val longValue = if (hasFractionOrExponent) null else raw.toLongOrNull()
            return JsonValue.JsonNumber(raw, doubleValue, longValue)
        }

        private fun peek(): Char? = if (index < source.length) source[index] else null
    }
}

private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

fun jsonObject(vararg pairs: Pair<String, JsonValue?>): JsonValue.JsonObject {
    val map = LinkedHashMap<String, JsonValue>(pairs.size)
    for ((key, value) in pairs) map[key] = value ?: JsonValue.JsonNull
    return JsonValue.JsonObject(map)
}

fun jsonArray(vararg items: JsonValue?): JsonValue.JsonArray =
    JsonValue.JsonArray(items.map { it ?: JsonValue.JsonNull })

fun String.toJsonValue(): JsonValue = JsonValue.JsonString(this)
fun Boolean.toJsonValue(): JsonValue = JsonValue.JsonBool(this)
fun Int.toJsonValue(): JsonValue = JsonValue.JsonNumber(toString(), toDouble(), toLong())
fun Long.toJsonValue(): JsonValue = JsonValue.JsonNumber(toString(), toDouble(), this)
fun Double.toJsonValue(): JsonValue {
    require(!isNaN() && !isInfinite()) { "JSON cannot represent non-finite numbers" }
    val whole = this == Math.rint(this) && kotlin.math.abs(this) <= 9_007_199_254_740_992.0
    return if (whole) {
        val long = toLong()
        JsonValue.JsonNumber(long.toString(), this, long)
    } else {
        JsonValue.JsonNumber(this.toString(), this, null)
    }
}

fun Any?.toJsonValue(): JsonValue = when (this) {
    null -> JsonValue.JsonNull
    is JsonValue -> this
    is String -> JsonValue.JsonString(this)
    is Boolean -> JsonValue.JsonBool(this)
    is Int -> JsonValue.JsonNumber(toString(), toDouble(), toLong())
    is Long -> JsonValue.JsonNumber(toString(), toDouble(), this)
    is Float -> toDouble().toJsonValue()
    is Double -> toJsonValue()
    is Number -> toDouble().toJsonValue()
    is Map<*, *> -> JsonValue.JsonObject(entries.associate { (k, v) -> k.toString() to v.toJsonValue() })
    is Iterable<*> -> JsonValue.JsonArray(map { it.toJsonValue() })
    is Array<*> -> JsonValue.JsonArray(map { it.toJsonValue() })
    else -> JsonValue.JsonString(toString())
}

fun JsonValue.obj(): JsonValue.JsonObject? = this as? JsonValue.JsonObject
fun JsonValue.arr(): JsonValue.JsonArray? = this as? JsonValue.JsonArray
fun JsonValue.str(): String? = (this as? JsonValue.JsonString)?.value
fun JsonValue.dbl(): Double? = (this as? JsonValue.JsonNumber)?.doubleValue
fun JsonValue.lng(): Long? {
    val number = this as? JsonValue.JsonNumber ?: return null
    number.longValue?.let { return it }
    val d = number.doubleValue
    if (d.isFinite() && d == Math.rint(d) && kotlin.math.abs(d) <= 9_007_199_254_740_992.0) return d.toLong()
    return null
}
fun JsonValue.bool(): Boolean? = (this as? JsonValue.JsonBool)?.value

fun JsonObject.obj(key: String): JsonValue.JsonObject? = entries[key]?.obj()
fun JsonObject.arr(key: String): JsonValue.JsonArray? = entries[key]?.arr()
fun JsonObject.str(key: String): String? = entries[key]?.str()
fun JsonObject.dbl(key: String): Double? = entries[key]?.dbl()
fun JsonObject.lng(key: String): Long? = entries[key]?.lng()
fun JsonObject.bool(key: String): Boolean? = entries[key]?.bool()

fun JsonValue.obj(key: String): JsonValue.JsonObject? = obj()?.entries?.get(key)?.obj()
fun JsonValue.arr(key: String): JsonValue.JsonArray? = obj()?.entries?.get(key)?.arr()
fun JsonValue.str(key: String): String? = obj()?.entries?.get(key)?.str()
fun JsonValue.dbl(key: String): Double? = obj()?.entries?.get(key)?.dbl()
fun JsonValue.lng(key: String): Long? = obj()?.entries?.get(key)?.lng()
fun JsonValue.bool(key: String): Boolean? = obj()?.entries?.get(key)?.bool()
