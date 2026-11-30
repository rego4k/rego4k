package rego4k.yaml.golang

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Go's text of a float: `strconv.FormatFloat(x, 'g', -1, bitSize)`. A `bitSize` of 32 first converts [x] to a float32.
 * Examples: `1`, `0.5`, `1e+06`, `1.23456789e+08`, `1e-05`, `+Inf` and `NaN`.
 */
fun formatFloat(x: Double, bitSize: Int): String {
    val f = if (bitSize == 32) x.toFloat().toDouble() else x
    if (f.isNaN()) return "NaN"
    if (f.isInfinite()) return if (f > 0) "+Inf" else "-Inf"
    val digits = ShortestDigits.of(f, bitSize)
    val exponent = digits.pointPosition - 1
    return if (exponent < -4 || exponent >= 6) digits.exponentForm() else digits.decimalForm()
}

/**
 * The text of a float64 in JSON, as Go's `encoding/json` writes it: the decimal form, but the exponent form
 * for an absolute value less than 1e-6 or not less than 1e21. Examples: `1`, `0.000001`, `1e-7` and `1e+21`.
 */
fun formatJsonFloat(x: Double): String {
    val digits = ShortestDigits.of(x, 64)
    val abs = Math.abs(x)
    if (abs == 0.0 || abs >= 1e-6 && abs < 1e21) return digits.decimalForm()
    return digits.exponentForm().replace(Regex("e-0(\\d)$"), "e-$1")
}

/**
 * The shortest decimal digits that give the float again, as Go's `strconv` finds them: the value is
 * `0.<digits> × 10^pointPosition`. Of two candidates with the same length, the digits are the closer one.
 */
private class ShortestDigits(val negative: Boolean, val digits: String, val pointPosition: Int) {
    /** For example `1.5e+06`. The exponent has at least two digits. */
    fun exponentForm(): String {
        val exponent = pointPosition - 1
        val mantissa = if (digits.length == 1) digits else digits[0] + "." + digits.substring(1)
        val sign = if (exponent < 0) "-" else "+"
        return (if (negative) "-" else "") + mantissa + "e" + sign + Math.abs(exponent).toString().padStart(2, '0')
    }

    /** For example `1500000` and `0.0015`. */
    fun decimalForm(): String {
        val text = when {
            pointPosition <= 0 -> "0." + "0".repeat(-pointPosition) + digits
            pointPosition >= digits.length -> digits + "0".repeat(pointPosition - digits.length)
            else -> digits.substring(0, pointPosition) + "." + digits.substring(pointPosition)
        }
        return (if (negative) "-" else "") + text
    }

    companion object {
        fun of(f: Double, bitSize: Int): ShortestDigits {
            val negative = 1.0 / f < 0
            if (f == 0.0) return ShortestDigits(negative, "0", 1)
            val exact = BigDecimal(Math.abs(f))
            // Java gives the shortest digits too. But if one digit is enough, Java gives the closest two digits.
            val java = BigDecimal(if (bitSize == 32) Math.abs(f).toFloat().toString() else Math.abs(f).toString())
            val shortest = oneDigit(exact, bitSize) ?: java.stripTrailingZeros()
            val digits = shortest.unscaledValue().toString()
            return ShortestDigits(negative, digits, digits.length - shortest.scale())
        }

        /** The closer of the two one-digit decimals next to [exact] that give the float again, if one of them does. */
        private fun oneDigit(exact: BigDecimal, bitSize: Int): BigDecimal? =
            listOf(RoundingMode.FLOOR, RoundingMode.CEILING)
                .map { exact.round(MathContext(1, it)) }
                .filter { if (bitSize == 32) it.toFloat().toDouble() == exact.toDouble() else it.toDouble() == exact.toDouble() }
                .minByOrNull { it.subtract(exact).abs() }
    }
}
