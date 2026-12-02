package rego4k.stdlib.units

import rego4k.types.ScalarType
import rego4k.types.Type
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import rego4k.builtins.*
import rego4k.stdlib.codepoints.mapCodePoints
import rego4k.stdlib.go.GoFloat
import rego4k.stdlib.numbers.isInOpaRange
import rego4k.values.*

/**
 * The unit builtins: `units.parse` and `units.parse_bytes`, ports of `parse_units.go` and `parse_bytes.go` in OPA.
 * They parse amounts with SI and binary units, for example "10Ki". As in OPA, each error message starts with the
 * name of the builtin, so the error of the call has the name two times.
 */
internal object Units {
    private const val MAX_EXPONENT_DIGITS = 6

    /** The amounts of the units of `units.parse`, after OPA changes all letters but the first to lower case. */
    private val siUnits: Map<String, BigDecimal> = mapOf(
        "m" to BigDecimal(0.001), // The float64 nearest to 0.001, as in OPA.
        "" to BigDecimal.ONE,
        "k" to BigDecimal(1000), "K" to BigDecimal(1000), "ki" to pow2(10), "Ki" to pow2(10),
        "M" to pow10(6), "mi" to pow2(20), "Mi" to pow2(20),
        "g" to pow10(9), "G" to pow10(9), "gi" to pow2(30), "Gi" to pow2(30),
        "t" to pow10(12), "T" to pow10(12), "ti" to pow2(40), "Ti" to pow2(40),
        "p" to pow10(15), "P" to pow10(15), "pi" to pow2(50), "Pi" to pow2(50),
        "e" to pow10(18), "E" to pow10(18), "ei" to pow2(60), "Ei" to pow2(60),
    )

    /** The amounts of the units of `units.parse_bytes`, in lower case. */
    private val byteUnits: Map<String, BigDecimal> = mapOf(
        "" to BigDecimal.ONE,
        "kb" to pow10(3), "k" to pow10(3), "kib" to pow2(10), "ki" to pow2(10),
        "mb" to pow10(6), "m" to pow10(6), "mib" to pow2(20), "mi" to pow2(20),
        "gb" to pow10(9), "g" to pow10(9), "gib" to pow2(30), "gi" to pow2(30),
        "tb" to pow10(12), "t" to pow10(12), "tib" to pow2(40), "ti" to pow2(40),
        "pb" to pow10(15), "p" to pow10(15), "pib" to pow2(50), "pi" to pow2(50),
        "eb" to pow10(18), "e" to pow10(18), "eib" to pow2(60), "ei" to pow2(60),
    )

    private fun pow2(n: Int) = BigDecimal(BigInteger.TWO.pow(n))
    private fun pow10(n: Int) = BigDecimal.TEN.pow(n)

    private class ExponentTooLarge : Exception()

    /**
     * OPA's `extractNumAndUnit`: the amount is the text before the first character that is not an ASCII digit,
     * `.`, `+`, `-` or an exponent. An `e` that has no digit or sign after it starts the unit, for example "10e" is 10 exa.
     */
    private fun numAndUnit(s: String): Pair<String, String> {
        var firstNonNum = -1
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (!(c in '0'..'9' || c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-')) {
                firstNonNum = i
                break
            }
            if (c == 'e' || c == 'E') {
                val next = s.getOrNull(i + 1)
                if (next == null || !(next in '0'..'9' || next == '+' || next == '-')) {
                    firstNonNum = i
                    break
                }
                if (next == '+' || next == '-') i++
                var end = i + 1
                while (end < s.length && s[end] in '0'..'9') end++
                if (end - (i + 1) > MAX_EXPONENT_DIGITS) throw ExponentTooLarge()
            }
            i++
        }
        if (firstNonNum == 0) return "" to s
        val (num, unit) = if (firstNonNum > 0) s.substring(0, firstNonNum) to s.substring(firstNonNum) else s to ""
        // OPA's `ast.NumberInRange`: a text that is not a number is in range.
        if (num.toBigDecimalOrNull()?.let(::isInOpaRange) == false) throw ExponentTooLarge()
        return num to unit
    }

    /** The text of the [unit] bytes in an error message. Go cuts the first byte of the unit, so a character of more than one byte becomes U+FFFD. */
    private fun firstByteAndLowerCase(unit: ByteArray): String =
        Str(unit.copyOf(1)).value + Str(unit.copyOfRange(1, unit.size)).value.mapCodePoints(Character::toLowerCase)

    /** OPA's `units.parse`. As in Go, it reads bytes: here each char of the work strings is one byte of [raw]. */
    private fun parse(raw: Str): Num {
        val s = String(raw.bytes(), Charsets.ISO_8859_1).replace("\"", "")
        if (s.contains(' ')) throw BuiltinException("units.parse: spaces not allowed in resource strings")
        val (num, unit) = try { numAndUnit(s) } catch (e: ExponentTooLarge) { throw BuiltinException("units.parse: exponent too large") }
        if (num.isEmpty()) throw BuiltinException("units.parse: no amount provided")
        val unitBytes = unit.toByteArray(Charsets.ISO_8859_1)
        val normalized = if (unitBytes.size > 1) firstByteAndLowerCase(unitBytes) else Str(unitBytes).value
        val multiplier = siUnits[normalized] ?: throw BuiltinException("units.parse: unit $normalized not recognized")
        val amount = num.toBigDecimalOrNull() ?: throw BuiltinException("units.parse: could not parse amount to a number")
        val product = amount.multiply(multiplier)
        if (product.signum() == 0 || product.stripTrailingZeros().scale() <= 0) return integer(product.toBigIntegerExact())
        // Go's `big.Rat.FloatString(10)`: 10 decimals, with halves rounded away from zero.
        val rounded = product.setScale(10, RoundingMode.HALF_UP)
        return Num(rounded, (if (product.signum() < 0 && rounded.signum() == 0) "-" else "") + rounded.toPlainString())
    }

    private fun parseBytes(raw: String): Num {
        val s = raw.mapCodePoints(Character::toLowerCase).replace("\"", "")
        if (s.contains(' ')) throw BuiltinException("units.parse_bytes: spaces not allowed in resource strings")
        val (num, unit) = try { numAndUnit(s) } catch (e: ExponentTooLarge) { throw BuiltinException("units.parse_bytes: exponent too large") }
        if (num.isEmpty()) throw BuiltinException("units.parse_bytes: no byte amount provided")
        val multiplier = byteUnits[unit] ?: throw BuiltinException("units.parse_bytes: byte unit $unit not recognized")
        val amount = num.toBigDecimalOrNull() ?: throw BuiltinException("units.parse_bytes: could not parse byte amount to a number")
        // OPA multiplies two `big.Float`s with a 64-bit mantissa, and then truncates the product to an integer.
        val product = GoFloat.toDecimalExact(GoFloat.mul(GoFloat.of(amount), GoFloat.of(multiplier)))
        return integer(product.setScale(0, RoundingMode.DOWN).toBigIntegerExact())
    }

    /** An integer with all its digits as its text, as OPA gives it. */
    private fun integer(i: BigInteger) = Num(BigDecimal(i), i.toString())

    val all = listOf(
        Builtin.Pure("units.parse", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.NUMBER)) { args -> parse(args.strValue(0)) },
        Builtin.Pure("units.parse_bytes", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.NUMBER)) { args -> parseBytes(args.str(0)) },
    )
}
