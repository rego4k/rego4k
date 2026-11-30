package rego4k.values

import java.math.BigDecimal
import java.math.BigInteger

/**
 * A number with arbitrary precision. Equality is numeric: `1 == 1.0`.
 * If the number comes from source or JSON, [text] keeps the literal spelling.
 * The OPA `sprintf` builtin gives different output for `100` and `1e2`.
 */
class Num(value: BigDecimal, val text: String? = null) : Value() {
    val value: BigDecimal = value.stripTrailingZerosSafe()

    constructor(value: Int) : this(BigDecimal(value))
    constructor(value: Long) : this(BigDecimal(value))
    constructor(value: BigInteger) : this(BigDecimal(value))
    constructor(value: Double) : this(BigDecimal(value.toString()))

    override val sortOrder = 2
    override val typeName = "number"

    val isInteger: Boolean get() = value.scale() <= 0

    fun toBigIntegerOrNull(): BigInteger? = if (isInteger) value.toBigIntegerExact() else null
    fun toIntOrNull(): Int? = toBigIntegerOrNull()?.takeIf { it.bitLength() < 32 }?.toInt()
    fun toLongOrNull(): Long? = toBigIntegerOrNull()?.takeIf { it.bitLength() < 64 }?.toLong()

    override fun compareSameType(other: Value) = value.compareTo((other as Num).value)
    override fun equals(other: Any?) = other is Num && other.value.compareTo(value) == 0
    override fun hashCode() = value.hashCode()
    override fun toString(): String = format(value)

    companion object {
        val ZERO = Num(0)
        val ONE = Num(1)

        /** Formats the number as OPA prints it. An integer has all its digits, but an integer with more than 21 digits has exponent form. Other numbers have plain decimal form. */
        fun format(v: BigDecimal): String {
            if (v.signum() == 0) return "0"
            if (v.scale() <= 0) {
                return if (v.precision() - v.scale() > 21) v.toString().lowercase().replace("+", "")
                else v.toBigInteger().toString()
            }
            return v.toPlainString()
        }
    }
}

private fun BigDecimal.stripTrailingZerosSafe(): BigDecimal =
    if (signum() == 0) BigDecimal.ZERO else stripTrailingZeros()
