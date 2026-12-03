package rego4k.stdlib.numbers

import java.math.BigDecimal
import rego4k.optins.Rego4kVolatile

/**
 * OPA's limit for a number from a string (`validateNumber` in `ast/term.go`): the binary exponent of the number
 * is at most 100000. OPA has the limit because the cost to print a `big.Float` grows faster than its exponent.
 * The binary exponent comes from the decimal exponent and the first 17 digits, so a number at the limit can differ.
 */
@Rego4kVolatile fun isInOpaRange(d: BigDecimal): Boolean {
    if (d.signum() == 0) return true
    val leading = "0.${d.unscaledValue().abs().toString().take(17)}".toDouble()
    val binaryExponent = (Math.log10(leading) + (d.precision() - d.scale())) / Math.log10(2.0)
    return Math.abs(binaryExponent) <= 100_000
}

/**
 * OPA's `ast.NumberChecked` for a text that Go's `strconv.ParseFloat` accepts: if the text has an exponent that can be
 * large, the number must be in range ([isInOpaRange]). Returns the error message, or null. A hexadecimal number is a
 * float64, so it is always in range.
 */
@Rego4kVolatile fun numberCheckError(text: String): String? {
    val e = text.indexOfFirst { it == 'e' || it == 'E' }
    if (e < 0) return null
    val exponent = text.substring(e + 1).toIntOrNull()
    if (exponent != null && e + Math.abs(exponent) <= 25_000) return null
    val d = text.replace("_", "").toBigDecimalOrNull() ?: return null
    return if (isInOpaRange(d)) null else "invalid number: number too big"
}
