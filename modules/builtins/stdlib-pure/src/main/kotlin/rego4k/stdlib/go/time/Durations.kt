package rego4k.stdlib.go.time

import java.math.BigDecimal
import java.math.BigInteger
import rego4k.builtins.BuiltinException
import rego4k.stdlib.go.GoStrconv
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

// Go's `time.ParseDuration`, with the units that OPA adds.

/** The units `µs` (with U+00B5) and `μs` (with U+03BC), with one char for each UTF-8 byte, as [parseDuration] reads them. */
private val MICRO_SIGN_US = String("\u00b5s".toByteArray(), Charsets.ISO_8859_1)
private val GREEK_MU_US = String("\u03bcs".toByteArray(), Charsets.ISO_8859_1)

/**
 * Like Go's `time.ParseDuration`, with the added units d, w and y. As in Go, the parser reads bytes: here each char
 * of the work strings is one byte of [duration].
 */
@Rego4kVolatile fun parseDuration(duration: Str): BigInteger {
    val s0 = String(duration.bytes(), Charsets.ISO_8859_1)
    // OPA reads a duration with the units d, w or y with its own parser, and gives one message for each error.
    // Go's `time.ParseDuration` reads the other durations, and its messages quote with `time.quote`.
    val extended = s0.isEmpty() || s0.any { it in "dwy" }
    fun fail(goMessage: String): Nothing =
        throw BuiltinException(if (extended) "time: invalid duration ${GoStrconv.quote(duration.bytes())}" else goMessage)
    val invalid = "time: invalid duration ${timeQuote(s0)}"
    var s = s0
    if (s.isEmpty()) fail(invalid)
    var neg = false
    if (s[0] == '-' || s[0] == '+') { neg = s[0] == '-'; s = s.substring(1) }
    if (s == "0") return BigInteger.ZERO
    if (s.isEmpty()) fail(invalid)
    var total = BigDecimal.ZERO
    while (s.isNotEmpty()) {
        // As in Go, a number has digits, then an optional '.' and digits. The unit ends at the next '.' or digit.
        fun digitsFrom(start: Int): Int = (start until s.length).firstOrNull { s[it] !in '0'..'9' } ?: s.length
        var i = digitsFrom(0)
        if (i < s.length && s[i] == '.') i = digitsFrom(i + 1)
        val numStr = s.substring(0, i)
        if (numStr.isEmpty() || numStr == ".") fail(invalid)
        s = s.substring(i)
        var j = 0
        while (j < s.length && s[j] != '.' && s[j] !in '0'..'9') j++
        val unit = s.substring(0, j)
        s = s.substring(j)
        val mult: Long = when (unit) {
            "ns" -> 1L; "us", MICRO_SIGN_US, GREEK_MU_US -> 1_000L; "ms" -> 1_000_000L; "s" -> 1_000_000_000L
            "m" -> 60_000_000_000L; "h" -> 3_600_000_000_000L; "d" -> 86_400_000_000_000L
            "w" -> 604_800_000_000_000L; "y" -> 31_536_000_000_000_000L
            "" -> fail("time: missing unit in duration ${timeQuote(s0)}")
            else -> fail("time: unknown unit ${timeQuote(unit)} in duration ${timeQuote(s0)}")
        }
        total = total.add(BigDecimal(numStr).multiply(BigDecimal(mult)))
    }
    var r = total.setScale(0, java.math.RoundingMode.DOWN).toBigInteger()
    if (neg) r = r.negate()
    if (r > MAX_NS || r < MIN_NS) fail(invalid)
    return r
}
