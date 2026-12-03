package rego4k.stdlib.go.time

import java.math.BigDecimal
import java.math.BigInteger
import rego4k.builtins.BuiltinException
import rego4k.stdlib.go.GoStrconv
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

// Go's `time.ParseDuration`, and OPA's parser of durations with the units that OPA adds.

/**
 * The nanoseconds of each unit of Go's `time.ParseDuration`. The units with U+00B5 and U+03BC (micro) have one char
 * for each UTF-8 byte, as [nanoseconds] reads them.
 */
private val GO_UNITS = mapOf(
    "ns" to 1L, "us" to 1_000L, String("\u00b5s".toByteArray(), Charsets.ISO_8859_1) to 1_000L,
    String("\u03bcs".toByteArray(), Charsets.ISO_8859_1) to 1_000L, "ms" to 1_000_000L, "s" to 1_000_000_000L,
    "m" to 60_000_000_000L, "h" to 3_600_000_000_000L,
)

/** The units of Go, and the units d, w and y that OPA adds. */
private val OPA_UNITS = GO_UNITS + mapOf("d" to 86_400_000_000_000L, "w" to 604_800_000_000_000L, "y" to 31_536_000_000_000_000L)

/**
 * Like Go's `time.ParseDuration`, with the added units d, w and y. OPA reads a duration with the units d, w or y with
 * its own parser, and gives one message for each error. Go reads the other durations.
 */
@Rego4kVolatile fun parseDuration(duration: Str): BigInteger {
    val s = String(duration.bytes(), Charsets.ISO_8859_1)
    if (s.isNotEmpty() && s.none { it in "dwy" }) return parseGoDuration(duration)
    return nanoseconds(s, OPA_UNITS) { throw BuiltinException("time: invalid duration ${GoStrconv.quote(duration.bytes())}") }
}

/**
 * Like Go's `time.ParseDuration`: the nanoseconds of [duration], an int64. If Go gives an error, this function throws a
 * [BuiltinException] with Go's message. The messages quote with Go's `time.quote`, for example `"1\xc3\xa9"`.
 */
@Rego4kVolatile fun parseGoDuration(duration: Str): BigInteger =
    nanoseconds(String(duration.bytes(), Charsets.ISO_8859_1), GO_UNITS) { throw BuiltinException(it) }

/**
 * The nanoseconds of the duration [s0] with the [units]. As in Go, the parser reads bytes: here each char of [s0] is
 * one byte of the duration. If the duration is not valid, this function calls [fail] with Go's message.
 */
private fun nanoseconds(s0: String, units: Map<String, Long>, fail: (String) -> Nothing): BigInteger {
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
        if (unit.isEmpty()) fail("time: missing unit in duration ${timeQuote(s0)}")
        val mult = units[unit] ?: fail("time: unknown unit ${timeQuote(unit)} in duration ${timeQuote(s0)}")
        total = total.add(BigDecimal(numStr).multiply(BigDecimal(mult)))
    }
    var r = total.setScale(0, java.math.RoundingMode.DOWN).toBigInteger()
    if (neg) r = r.negate()
    if (r > MAX_NS || r < MIN_NS) fail(invalid)
    return r
}
