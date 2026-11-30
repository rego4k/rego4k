package rego4k.values

import java.math.BigDecimal
import java.math.BigInteger

/**
 * A number with arbitrary precision. Equality is numeric: `1 == 1.0`.
 *
 * [text] is the text of the number in JSON and in Rego text, as in OPA. OPA keeps the text of a number from source
 * or JSON, for example `1.0`, `1E2` or `-0`. Thus [literal] holds that text. A computed number has no literal.
 * Its text is the [format] of its value.
 */
class Num(value: BigDecimal, private val literal: String? = null) : Value() {
    val value: BigDecimal = value.stripTrailingZerosSafe()

    constructor(value: Int) : this(BigDecimal(value))
    constructor(value: Long) : this(BigDecimal(value))
    constructor(value: BigInteger) : this(BigDecimal(value))
    constructor(value: Double) : this(BigDecimal(value.toString()))

    override val sortOrder = 2
    override val typeName = "number"

    val isInteger: Boolean get() = value.scale() <= 0

    val text: String get() = literal ?: format(value)

    fun toBigIntegerOrNull(): BigInteger? = if (isInteger) value.toBigIntegerExact() else null
    fun toIntOrNull(): Int? = toBigIntegerOrNull()?.takeIf { it.bitLength() < 32 }?.toInt()

    /**
     * The int64 that OPA's `ast.Number.Int64` reads from the [text] (`util.Atoi64`), or null. The text can have a sign
     * and a fraction of zeros (`1.0`), but no exponent (`1e0`). It can have a maximum of 19 characters after the sign.
     */
    fun toInt64OrNull(): Long? {
        val negative = text.startsWith('-')
        val unsigned = if (negative || text.startsWith('+')) text.substring(1) else text
        if (unsigned.length !in 1..19 || !unsigned.matches(INT64_TEXT)) return null
        val whole = unsigned.substringBefore('.').ifEmpty { "0" }
        return (if (negative) "-$whole" else whole).toLongOrNull()
    }

    override fun compareSameType(other: Value) = value.compareTo((other as Num).value)
    override fun equals(other: Any?) = other is Num && other.value.compareTo(value) == 0
    override fun hashCode() = value.hashCode()

    companion object {
        val ZERO = Num(0)
        val ONE = Num(1)
        private val INT64_TEXT = Regex("""[0-9]*(\.0*)?""")

        /**
         * The text that OPA gives a computed number. OPA computes with Go's `big.Float` and writes the result with
         * `Text('f', -1)` for an integer and `Text('g', -1)` for other numbers:
         * - An integer has all its digits, for example `100000000000000000000000000`.
         * - Another number has the shortest `%g` form. If its decimal exponent is less than -4 or more than 5, the form
         *   has an exponent with a sign and two digits or more, for example `1e-07` and `1.2345675e+06`.
         */
        fun format(v: BigDecimal): String {
            val d = v.stripTrailingZerosSafe()
            if (d.scale() <= 0) return d.toBigIntegerExact().toString()
            val digits = d.unscaledValue().abs().toString()
            val exponent = digits.length - d.scale() - 1
            if (exponent in -4..5) return d.toPlainString()
            val mantissa = if (digits.length == 1) digits else digits[0] + "." + digits.substring(1)
            val sign = if (d.signum() < 0) "-" else ""
            return sign + mantissa + "e" + (if (exponent < 0) "-" else "+") + Math.abs(exponent).toString().padStart(2, '0')
        }
    }
}

private fun BigDecimal.stripTrailingZerosSafe(): BigDecimal =
    if (signum() == 0) BigDecimal.ZERO else stripTrailingZeros()
