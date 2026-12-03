package rego4k.stdlib.go

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/** Ports of Go's `strconv` package: the text of a float64, the quotes of strings and runes, and the parse functions. */
@Rego4kVolatile object GoStrconv {

    /** Like Go's `strconv.Quote`. */
    fun quote(s: String): String = quote(s.toByteArray())

    /** Like Go's `strconv.Quote` of a Go string that can hold bytes that are not UTF-8. Such a byte becomes `\xNN`. */
    fun quote(bytes: ByteArray): String = quoteWith(bytes, '"', asciiOnly = false)

    /** Like Go's `strconv.QuoteToASCII`. */
    fun quoteToAscii(bytes: ByteArray): String = quoteWith(bytes, '"', asciiOnly = true)

    /** Like Go's `strconv.QuoteRune` and `strconv.QuoteRuneToASCII`. A value that is not a valid rune gives U+FFFD. */
    fun quoteRune(r: Int, asciiOnly: Boolean): String =
        StringBuilder("'").also { escapedRune(it, if (isValidRune(r)) r else 0xFFFD, '\'', asciiOnly) }.append('\'').toString()

    /** Like Go's `strconv.CanBackquote`: the string has no control character (except tab), no backquote and no BOM. */
    fun canBackquote(s: String): Boolean = s.codePoints().noneMatch { (it < ' '.code && it != '\t'.code) || it == '`'.code || it == 0x7F || it == 0xFEFF }

    /** Like Go's `strconv.IsPrint`: a letter, mark, number, punctuation, symbol or the ASCII space. */
    fun isPrint(r: Int): Boolean = r == ' '.code || when (Character.getType(r).toByte()) {
        Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER, Character.MODIFIER_LETTER, Character.OTHER_LETTER,
        Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK,
        Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER,
        Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION, Character.END_PUNCTUATION,
        Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION, Character.OTHER_PUNCTUATION,
        Character.MATH_SYMBOL, Character.CURRENCY_SYMBOL, Character.MODIFIER_SYMBOL, Character.OTHER_SYMBOL -> true
        else -> false
    }

    /** Like Go's `utf8.ValidRune`: a Unicode scalar value. */
    fun isValidRune(r: Int): Boolean = r in 0..0x10FFFF && r !in 0xD800..0xDFFF

    /** Go's `appendQuotedWith`. */
    private fun quoteWith(bytes: ByteArray, quote: Char, asciiOnly: Boolean): String {
        val sb = StringBuilder().append(quote)
        Str(bytes).forEachRune(onRune = { escapedRune(sb, it, quote, asciiOnly) }, onInvalidByte = { sb.append("\\x%02x".format(it)) })
        return sb.append(quote).toString()
    }

    /** Go's `appendEscapedRune`. */
    private fun escapedRune(sb: StringBuilder, r: Int, quote: Char, asciiOnly: Boolean) {
        if (r == quote.code || r == '\\'.code) {
            sb.append('\\').appendCodePoint(r)
            return
        }
        if (if (asciiOnly) r < 0x80 && isPrint(r) else isPrint(r)) {
            sb.appendCodePoint(r)
            return
        }
        when (r) {
            7 -> sb.append("\\a")
            8 -> sb.append("\\b")
            12 -> sb.append("\\f")
            '\n'.code -> sb.append("\\n")
            '\r'.code -> sb.append("\\r")
            '\t'.code -> sb.append("\\t")
            11 -> sb.append("\\v")
            else -> when {
                r < ' '.code || r == 0x7F -> sb.append("\\x%02x".format(r))
                r < 0x10000 -> sb.append("\\u%04x".format(r))
                else -> sb.append("\\U%08x".format(r))
            }
        }
    }

    /** An error of a parse function, with Go's message, for example `strconv.ParseFloat: parsing "x": invalid syntax`. */
    class NumError(message: String) : Exception(message)

    /** Like Go's `strconv.ParseBool`. */
    fun parseBool(s: String): Boolean = when (s) {
        "1", "t", "T", "TRUE", "true", "True" -> true
        "0", "f", "F", "FALSE", "false", "False" -> false
        else -> throw NumError("strconv.ParseBool: parsing ${quote(s)}: invalid syntax")
    }

    /** Like Go's `strconv.ParseInt(s, 10, 32)`: a decimal int32 with an optional sign. */
    fun parseInt32(s: String): Int {
        if (!s.matches(DECIMAL)) throw NumError("strconv.ParseInt: parsing ${quote(s)}: invalid syntax")
        return BigInteger(s.removePrefix("+")).takeIf { it.bitLength() < 32 }?.toInt()
            ?: throw NumError("strconv.ParseInt: parsing ${quote(s)}: value out of range")
    }

    private val DECIMAL = Regex("[+-]?[0-9]+")

    /**
     * Like Go's `strconv.ParseFloat(s, 64)` for decimal and hexadecimal numbers, without `inf` and `nan`.
     * Returns the float64 of [s]. Go accepts `_` between digits, and a hexadecimal number must have a `p` exponent.
     */
    fun parseFloat(s: String): Double {
        if (!isFloatSyntax(s)) throw NumError("strconv.ParseFloat: parsing ${quote(s)}: invalid syntax")
        val digits = s.replace("_", "")
        val f = digits.toDouble() // The syntax is valid, so Java reads the same number, also "-0" and hexadecimal.
        if (f.isInfinite()) throw NumError("strconv.ParseFloat: parsing ${quote(s)}: value out of range")
        return f
    }

    /** The number has the prefix `0x` and at least one more character, as in Go's `readFloat`. */
    fun isHexFloat(s: String): Boolean {
        val i = if (s.startsWith('+') || s.startsWith('-')) 1 else 0
        return i + 2 < s.length && s[i] == '0' && s[i + 1].lowercaseChar() == 'x'
    }

    /** The syntax of Go's `readFloat`, for the whole string. */
    private fun isFloatSyntax(s: String): Boolean {
        val hex = isHexFloat(s)
        var i = if (s.startsWith('+') || s.startsWith('-')) 1 else 0
        if (hex) i += 2
        fun isDigit(c: Char) = c in '0'..'9' || (hex && c.lowercaseChar() in 'a'..'f')
        var underscores = false
        var sawDot = false
        var sawDigits = false
        while (i < s.length) {
            val c = s[i]
            when {
                c == '_' -> underscores = true
                c == '.' && !sawDot -> sawDot = true
                isDigit(c) -> sawDigits = true
                else -> break
            }
            i++
        }
        if (!sawDigits) return false
        if (i < s.length && s[i].lowercaseChar() == (if (hex) 'p' else 'e')) {
            i++
            if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
            if (i >= s.length || s[i] !in '0'..'9') return false
            while (i < s.length && (s[i] in '0'..'9' || s[i] == '_')) {
                if (s[i] == '_') underscores = true
                i++
            }
        } else if (hex) return false
        if (underscores && !underscoreOk(s.substring(0, i))) return false
        return i == s.length
    }

    /** Go's `underscoreOK`: each `_` is between two digits, or between the base prefix and a digit. */
    private fun underscoreOk(signed: String): Boolean {
        val s = if (signed.startsWith('+') || signed.startsWith('-')) signed.substring(1) else signed
        var saw = '^'
        var i = 0
        var hex = false
        if (s.length >= 2 && s[0] == '0' && s[1].lowercaseChar() in "box") {
            i = 2
            saw = '0'
            hex = s[1].lowercaseChar() == 'x'
        }
        while (i < s.length) {
            val c = s[i]
            if (c in '0'..'9' || (hex && c.lowercaseChar() in 'a'..'f')) saw = '0'
            else if (c == '_') {
                if (saw != '0') return false
                saw = '_'
            } else {
                if (saw == '_') return false
                saw = '!'
            }
            i++
        }
        return saw != '_'
    }

    /**
     * Like Go's `strconv.FormatFloat(v, fmt, prec, 64)`, for the formats `b`, `e`, `E`, `f`, `g`, `G`, `x` and `X`.
     * A precision of -1 gives the fewest digits that read back as [v].
     */
    fun formatFloat(v: Double, fmt: Char, prec: Int): String {
        if (v.isNaN()) return "NaN"
        if (v.isInfinite()) return if (v > 0) "+Inf" else "-Inf"
        val neg = v < 0 || (v == 0.0 && 1.0 / v < 0)
        val sign = if (neg) "-" else ""
        val abs = Math.abs(v)
        return when (fmt) {
            'b' -> sign + binaryExponent(abs)
            'x', 'X' -> sign + hexadecimal(abs, prec, fmt)
            else -> sign + decimal(abs, fmt, prec)
        }
    }

    /** Go's `%b`: the mantissa and the binary exponent, for example `6755399441055744p-52`. */
    private fun binaryExponent(abs: Double): String {
        val bits = abs.toRawBits()
        val biased = (bits ushr 52).toInt()
        var mant = bits and ((1L shl 52) - 1)
        var exp = biased
        if (biased == 0) exp++ else mant = mant or (1L shl 52)
        exp += -1023 - 52
        return "${mant}p${if (exp >= 0) "+" else ""}$exp"
    }

    /** Go's `fmtX`: `0x1.8p+00`. The mantissa has a leading 1 (or 0 for zero), then the hex digits of the fraction. */
    private fun hexadecimal(abs: Double, prec: Int, fmt: Char): String {
        val bits = abs.toRawBits()
        val biased = (bits ushr 52).toInt()
        var mant = (bits and ((1L shl 52) - 1)).toULong()
        var exp = biased
        if (biased == 0) exp++ else mant = mant or (1UL shl 52)
        exp -= 1023
        if (mant == 0UL) exp = 0
        mant = mant shl 8 // The leading 1 is at bit 60.
        while (mant != 0UL && mant and (1UL shl 60) == 0UL) {
            mant = mant shl 1
            exp--
        }
        if (prec in 0..14) {
            val shift = prec * 4
            val extra = (mant shl shift) and ((1UL shl 60) - 1UL)
            mant = mant shr (60 - shift)
            if (extra or (mant and 1UL) > (1UL shl 59)) mant++
            mant = mant shl (60 - shift)
            if (mant and (1UL shl 61) != 0UL) {
                mant = mant shr 1
                exp++
            }
        }
        val digits = if (fmt == 'X') "0123456789ABCDEF" else "0123456789abcdef"
        val sb = StringBuilder().append('0').append(fmt).append(('0' + ((mant shr 60) and 1UL).toInt()))
        mant = mant shl 4
        if (prec < 0 && mant != 0UL) {
            sb.append('.')
            while (mant != 0UL) {
                sb.append(digits[((mant shr 60) and 15UL).toInt()])
                mant = mant shl 4
            }
        } else if (prec > 0) {
            sb.append('.')
            repeat(prec) {
                sb.append(digits[((mant shr 60) and 15UL).toInt()])
                mant = mant shl 4
            }
        }
        sb.append(if (fmt == 'X') 'P' else 'p').append(if (exp < 0) '-' else '+')
        return sb.append(Math.abs(exp).toString().padStart(2, '0')).toString()
    }

    /** The decimal digits of a number without leading and trailing zeros, and the position of the decimal point (Go's `decimal`). */
    private class Digits(val d: String, val dp: Int) {
        val nd get() = d.length

        companion object {
            fun of(x: BigDecimal): Digits {
                if (x.signum() == 0) return Digits("", 0)
                val s = x.stripTrailingZeros()
                val d = s.unscaledValue().toString()
                return Digits(d, d.length - s.scale())
            }
        }
    }

    /** Go's `genericFtoa` and `formatDigits` for the formats `e`, `E`, `f`, `g` and `G`. */
    private fun decimal(abs: Double, fmt: Char, precision: Int): String {
        var prec = precision
        val shortest = prec < 0
        val exact = BigDecimal(abs)
        val digs: Digits
        if (shortest) {
            digs = Digits.of(shortestDecimal(abs))
            prec = when (fmt) {
                'e', 'E' -> maxOf(digs.nd - 1, 0)
                'f' -> maxOf(digs.nd - digs.dp, 0)
                else -> digs.nd
            }
        } else {
            digs = when (fmt) {
                'e', 'E' -> Digits.of(exact.round(MathContext(prec + 1, RoundingMode.HALF_EVEN)))
                'f' -> Digits.of(exact.setScale(prec, RoundingMode.HALF_EVEN))
                else -> {
                    if (prec == 0) prec = 1
                    Digits.of(exact.round(MathContext(prec, RoundingMode.HALF_EVEN)))
                }
            }
        }
        return when (fmt) {
            'e', 'E' -> fmtE(digs, prec, fmt)
            'f' -> fmtF(digs, prec)
            else -> {
                var eprec = prec
                if (eprec > digs.nd && digs.nd >= digs.dp) eprec = digs.nd
                if (shortest) eprec = 6 // The shortest form uses %e for an exponent of 6 or more.
                val exp = digs.dp - 1
                if (exp < -4 || exp >= eprec) fmtE(digs, minOf(prec, digs.nd) - 1, if (fmt == 'g') 'e' else 'E')
                else fmtF(digs, maxOf((if (prec > digs.dp) digs.nd else prec) - digs.dp, 0))
            }
        }
    }

    /**
     * The decimal with the fewest digits that reads back as [abs]. If more than one decimal has that number of digits,
     * the decimal nearest to [abs] wins. This is the result of the Ryu algorithm that Go uses.
     */
    private fun shortestDecimal(abs: Double): BigDecimal {
        if (abs == 0.0) return BigDecimal.ZERO
        val exact = BigDecimal(abs)
        for (n in 1..17) {
            val nearest = listOf(RoundingMode.HALF_EVEN, RoundingMode.DOWN, RoundingMode.UP)
                .map { exact.round(MathContext(n, it)) }
                .filter { it.toDouble() == abs }
                .minByOrNull { (it - exact).abs() }
            if (nearest != null) return nearest
        }
        return exact
    }

    /** Go's `fmtE`: `d.dddde±dd`. */
    private fun fmtE(d: Digits, prec: Int, fmt: Char): String {
        val sb = StringBuilder().append(if (d.nd != 0) d.d[0] else '0')
        if (prec > 0) {
            sb.append('.')
            for (i in 1..prec) sb.append(if (i < d.nd) d.d[i] else '0')
        }
        val exp = if (d.nd == 0) 0 else d.dp - 1
        sb.append(fmt).append(if (exp < 0) '-' else '+')
        return sb.append(Math.abs(exp).toString().padStart(2, '0')).toString()
    }

    /** Go's `fmtF`: `ddd.ddd`. */
    private fun fmtF(d: Digits, prec: Int): String {
        val sb = StringBuilder()
        if (d.dp > 0) for (i in 0 until d.dp) sb.append(if (i < d.nd) d.d[i] else '0')
        else sb.append('0')
        if (prec > 0) {
            sb.append('.')
            for (i in 1..prec) {
                val j = d.dp + i - 1
                sb.append(if (j in 0 until d.nd) d.d[j] else '0')
            }
        }
        return sb.toString()
    }
}
