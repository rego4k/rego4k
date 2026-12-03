package rego4k.httpsend.go

import java.math.BigDecimal
import java.math.BigInteger
import rego4k.optins.Rego4kVolatile

/** Go's `time.ParseDuration`, for the check of the `timeout` of `http.send`. */
@Rego4kVolatile object GoDuration {
    /**
     * Throws the error that Go's `time.ParseDuration` gives for [s], if it gives one. A duration is a sequence of
     * decimal numbers, each with a unit, for example `300ms` or `1h30m`. It can have a sign, and it must fit in an int64
     * of nanoseconds.
     */
    fun check(s: String) {
        val invalid = GoError("time: invalid duration ${GoStrconv.quote(s)}")
        val negative = s.startsWith('-')
        var rest = if (negative || s.startsWith('+')) s.substring(1) else s
        if (rest == "0") return
        if (rest.isEmpty()) throw invalid
        var nanos = BigDecimal.ZERO
        while (rest.isNotEmpty()) {
            if (rest[0] != '.' && rest[0] !in '0'..'9') throw invalid
            val whole = rest.takeWhile { it in '0'..'9' }
            rest = rest.substring(whole.length)
            var fraction = ""
            if (rest.startsWith('.')) {
                fraction = rest.substring(1).takeWhile { it in '0'..'9' }
                rest = rest.substring(1 + fraction.length)
            }
            if (whole.isEmpty() && fraction.isEmpty()) throw invalid
            val unit = rest.takeWhile { it != '.' && it !in '0'..'9' }
            if (unit.isEmpty()) throw GoError("time: missing unit in duration ${GoStrconv.quote(s)}")
            rest = rest.substring(unit.length)
            val unitNanos = UNITS[unit] ?: throw GoError("time: unknown unit ${GoStrconv.quote(unit)} in duration ${GoStrconv.quote(s)}")
            nanos += BigDecimal("${whole.ifEmpty { "0" }}.${fraction}0") * BigDecimal(unitNanos)
        }
        if (nanos.toBigInteger() > (if (negative) MIN_NEGATED else MAX)) throw invalid
    }

    private val UNITS = mapOf(
        "ns" to 1L, "us" to 1_000L, "µs" to 1_000L, "μs" to 1_000L, "ms" to 1_000_000L,
        "s" to 1_000_000_000L, "m" to 60_000_000_000L, "h" to 3_600_000_000_000L,
    )
    private val MAX = BigInteger.valueOf(Long.MAX_VALUE)
    private val MIN_NEGATED = MAX + BigInteger.ONE
}
