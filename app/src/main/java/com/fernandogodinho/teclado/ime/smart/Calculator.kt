package com.fernandogodinho.teclado.ime.smart

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Calculator inside the keyboard: type "12,5 × 3 + 4 =" and the keyboard offers the result.
 * A small recursive-descent parser (no scripting engine), Brazilian number format aware.
 */
object Calculator {

    data class Match(val expression: String, val result: String)

    private val MC = MathContext(20, RoundingMode.HALF_EVEN)

    /** Looks at the text before the cursor; only expressions ending in "=" are evaluated. */
    fun detect(before: String): Match? {
        val trimmed = before.trimEnd()
        if (!trimmed.endsWith("=")) return null
        val body = trimmed.dropLast(1)
        // Longest run of calculator characters right before the "=".
        var start = body.length
        while (start > 0 && body[start - 1] in ALLOWED) start--
        // Text such as "max 2 x 3 =" leaves a dangling operator at the start: drop it.
        val expr = body.substring(start).trim().trimStart { it in "*×x/÷^%+ " }.trim()
        if (expr.length < 3 || expr.none { it.isDigit() } || expr.none { it in OPERATORS }) return null
        // A leading "-" alone is not a calculation ("-5 =").
        if (expr.drop(1).none { it in OPERATORS }) return null
        val value = evaluate(expr) ?: return null
        // The result comes written the Brazilian way, unless the user is writing "2.5".
        val dotted = !expr.contains(',') && Regex("\\d\\.\\d").containsMatchIn(expr) && !Regex("(?<![\\d.])\\d{1,3}(\\.\\d{3})+(?![\\d.])").containsMatchIn(expr)
        // "1.250,50 × 3" is money: the answer is 3.751,50 and not 3.751,5.
        val cents = Regex("[,.]\\d{2}(?![\\d.,])").containsMatchIn(expr)
        // Shares and discounts of money stop at the cents.
        val money = if (cents && expr.any { it in "%/÷" }) value.setScale(2, RoundingMode.HALF_UP) else value
        return Match(expr, format(money, decimalComma = !dotted, grouped = expr.contains(',') || !dotted && expr.contains('.'), minDecimals = if (cents) 2 else 0))
    }

    fun evaluate(expression: String): BigDecimal? = runCatching {
        val p = Parser(normalize(expression))
        val v = p.expression()
        if (!p.atEnd()) null else v
    }.getOrNull()

    fun format(value: BigDecimal, decimalComma: Boolean, grouped: Boolean = decimalComma, minDecimals: Int = 0): String {
        val rounded = value.setScale(MAX_DECIMALS, RoundingMode.HALF_UP).stripTrailingZeros()
        val scaled = if (rounded.scale() in 1 until minDecimals) rounded.setScale(minDecimals) else rounded
        val plain = if (scaled.compareTo(BigDecimal.ZERO) == 0) "0" else scaled.toPlainString()
        if (!decimalComma) return plain
        val negative = plain.startsWith("-")
        val digits = plain.removePrefix("-")
        val intPart = digits.substringBefore('.')
        val frac = digits.substringAfter('.', "")
        val whole = if (grouped) intPart.reversed().chunked(3).joinToString(".").reversed() else intPart
        return (if (negative) "-" else "") + whole + (if (frac.isNotEmpty()) ",$frac" else "")
    }

    private const val MAX_DECIMALS = 6
    private const val OPERATORS = "+-−*×x/÷^%"
    private val ALLOWED = (OPERATORS + "0123456789.,() ").toSet()

    /** Converts Brazilian numbers ("1.250,50") and symbols to a plain internal form. */
    private fun normalize(expr: String): String {
        val decimalComma = expr.contains(',')
        val sb = StringBuilder()
        val number = Regex("[0-9][0-9.,]*")
        var i = 0
        while (i < expr.length) {
            val m = number.find(expr, i)
            if (m != null && m.range.first == i) {
                var n = m.value
                n = if (decimalComma) n.replace(".", "").replace(',', '.') else if (Regex("\\d{1,3}(\\.\\d{3})+").matches(n)) n.replace(".", "") else n
                sb.append(n)
                i = m.range.last + 1
                continue
            }
            val c = expr[i]
            sb.append(
                when (c) {
                    '×', 'x' -> '*'
                    '÷' -> '/'
                    '−' -> '-'
                    else -> c
                },
            )
            i++
        }
        return sb.toString().replace(" ", "")
    }

    private class Parser(val s: String) {
        var pos = 0
        fun atEnd() = pos >= s.length
        private fun peek() = if (pos < s.length) s[pos] else '\u0000'

        fun expression(): BigDecimal {
            var v = term()
            while (true) {
                v = when (peek()) {
                    '+' -> { pos++; v.add(share(v) ?: term(), MC) }
                    '-' -> { pos++; v.subtract(share(v) ?: term(), MC) }
                    else -> return v
                }
            }
        }

        /** "200 + 10%" is ten percent of the 200, as on any calculator. */
        private fun share(of: BigDecimal): BigDecimal? {
            val m = Regex("(\\d+(?:\\.\\d+)?)%(?=[+-]|$|\\))").matchAt(s, pos) ?: return null
            pos = m.range.last + 1
            return of.multiply(BigDecimal(m.groupValues[1]), MC).divide(BigDecimal(100), MC)
        }

        fun term(): BigDecimal {
            var v = power()
            while (true) {
                v = when (peek()) {
                    '*' -> { pos++; v.multiply(power(), MC) }
                    '/' -> {
                        pos++
                        val d = power()
                        require(d.signum() != 0)
                        v.divide(d, MC)
                    }
                    else -> return v
                }
            }
        }

        fun power(): BigDecimal {
            val base = unary()
            if (peek() == '^') {
                pos++
                val exp = power()
                val e = exp.toInt()
                require(exp.compareTo(BigDecimal(e)) == 0 && e in -50..50)
                return if (e >= 0) base.pow(e, MC) else BigDecimal.ONE.divide(base.pow(-e, MC), MC)
            }
            return base
        }

        fun unary(): BigDecimal = when (peek()) {
            '-' -> { pos++; unary().negate() }
            '+' -> { pos++; unary() }
            else -> percent()
        }

        fun percent(): BigDecimal {
            var v = primary()
            while (peek() == '%') {
                pos++
                v = v.divide(BigDecimal(100), MC)
            }
            return v
        }

        fun primary(): BigDecimal {
            if (peek() == '(') {
                pos++
                val v = expression()
                require(peek() == ')')
                pos++
                return v
            }
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
            require(pos > start)
            return BigDecimal(s.substring(start, pos))
        }
    }
}
