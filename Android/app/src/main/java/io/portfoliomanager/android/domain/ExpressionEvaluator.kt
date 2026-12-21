package io.portfoliomanager.android.domain

/**
 * 纯 Kotlin 安全四则运算表达式求值器（不依赖脚本引擎）。
 * 支持 + - * × / ÷、小数点与先乘除后加减；末尾尚未输入完的运算符会被宽容忽略。
 * 非法字符、语法错误、除零或非有限结果统一返回 null。
 */
object ExpressionEvaluator {
    private const val OPERATOR_CHARS = "+-*×/÷"

    /** 当前输入是否已含运算符（决定键盘右下角显示 `=` 还是 `✓`）。 */
    fun hasOperator(expr: String): Boolean = expr.any { it in OPERATOR_CHARS }

    /** 求值；如 `14+8` → 22.0，`14+` → 14.0，`12.5*2-5` → 20.0。 */
    fun evaluate(expr: String): Double? {
        val text = expr.trim()
        if (text.isEmpty()) return null
        val parser = Parser(text)
        val value = parser.parseExpression() ?: return null
        parser.skipSpaces()
        if (!parser.atEnd()) return null
        return value.takeIf { it.isFinite() }
    }

    private class Parser(private val text: String) {
        private var index = 0

        fun atEnd(): Boolean = index >= text.length

        fun skipSpaces() {
            while (index < text.length && text[index].isWhitespace()) index++
        }

        private fun peek(): Char? {
            skipSpaces()
            return if (index < text.length) text[index] else null
        }

        private fun consume(): Char = text[index++]

        fun parseExpression(): Double? {
            var value = parseTerm() ?: return null
            while (true) {
                val op = peek() ?: return value
                if (op != '+' && op != '-') return value
                consume()
                if (peek() == null) return value
                val rhs = parseTerm() ?: return null
                value = apply(value, rhs, op) ?: return null
            }
        }

        private fun parseTerm(): Double? {
            var value = parseFactor() ?: return null
            while (true) {
                val op = peek() ?: return value
                if (op != '*' && op != '×' && op != '/' && op != '÷') return value
                consume()
                if (peek() == null) return value
                val rhs = parseFactor() ?: return null
                value = apply(value, rhs, op) ?: return null
            }
        }

        private fun parseFactor(): Double? {
            val ch = peek() ?: return null
            if (ch == '+') {
                consume()
                return parseFactor()
            }
            if (ch == '-') {
                consume()
                val inner = parseFactor() ?: return null
                return -inner
            }
            return parseNumber()
        }

        private fun parseNumber(): Double? {
            skipSpaces()
            val start = index
            var dotSeen = false
            var digitSeen = false
            while (index < text.length) {
                val ch = text[index]
                when {
                    ch.isDigit() -> {
                        digitSeen = true
                        index++
                    }
                    ch == '.' -> {
                        if (dotSeen) return null
                        dotSeen = true
                        index++
                    }
                    else -> break
                }
            }
            if (!digitSeen) return null
            val number = text.substring(start, index).toDoubleOrNull() ?: return null
            return if (number.isFinite()) number else null
        }

        private fun apply(lhs: Double, rhs: Double, op: Char): Double? {
            val result = when (op) {
                '+' -> lhs + rhs
                '-' -> lhs - rhs
                '*', '×' -> lhs * rhs
                '/', '÷' -> {
                    if (rhs == 0.0) return null
                    lhs / rhs
                }
                else -> return null
            }
            return result.takeIf { it.isFinite() }
        }
    }
}
