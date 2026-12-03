package rego4k.stdlib.go.time

import java.math.BigInteger
import java.time.Instant
import rego4k.builtins.BuiltinException
import rego4k.values.Num
import rego4k.optins.Rego4kVolatile

// Times as Unix nanoseconds, in the range of an int64 as in Go.

@Rego4kVolatile val MIN_NS = BigInteger.valueOf(Long.MIN_VALUE)
@Rego4kVolatile val MAX_NS = BigInteger.valueOf(Long.MAX_VALUE)
@Rego4kVolatile val BILLION = BigInteger.valueOf(1_000_000_000)

/** Go's `t.UnixNano()`: the Unix time of [t] in nanoseconds. */
@Rego4kVolatile fun unixNano(t: Instant): BigInteger = BigInteger.valueOf(t.epochSecond).multiply(BILLION).add(BigInteger.valueOf(t.nano.toLong()))

@Rego4kVolatile fun checkRange(ns: BigInteger): Num {
    if (ns < MIN_NS || ns > MAX_NS) throw BuiltinException("time outside of valid range")
    return Num(ns)
}
