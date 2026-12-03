package rego4k.stdlib.go.time

import java.math.BigInteger
import java.time.Instant
import rego4k.builtins.BuiltinException
import rego4k.values.Num

// Times as Unix nanoseconds, in the range of an int64 as in Go.

internal val MIN_NS = BigInteger.valueOf(Long.MIN_VALUE)
internal val MAX_NS = BigInteger.valueOf(Long.MAX_VALUE)
internal val BILLION = BigInteger.valueOf(1_000_000_000)

/** Go's `t.UnixNano()`: the Unix time of [t] in nanoseconds. */
internal fun unixNano(t: Instant): BigInteger = BigInteger.valueOf(t.epochSecond).multiply(BILLION).add(BigInteger.valueOf(t.nano.toLong()))

internal fun checkRange(ns: BigInteger): Num {
    if (ns < MIN_NS || ns > MAX_NS) throw BuiltinException("time outside of valid range")
    return Num(ns)
}
