package rego4k.stdlib.time

import kotlin.time.Duration.Companion.nanoseconds
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.go.time.namedLayouts
import rego4k.stdlib.go.time.parseDuration
import rego4k.stdlib.go.time.unixNano
import rego4k.stdlib.go.zoneinfo.FixedTimeZones
import rego4k.optins.Rego4kVolatile

/**
 * The `time.*` builtins that do not read the [Clock]. They use the ports of Go's `time` package in `go/time`. The builtins that read
 * the clock are in [clockBuiltins].
 * This object also has `test.sleep`. OPA uses it in its tests, and its documentation does not show it.
 */
object Time {
    /** The builtins that read the [Clock]: `time.now_ns`, and the builtins that read a zone ([zonedTimeBuiltins]). */
    @Rego4kVolatile fun <B : Builtin> clockBuiltins(builtin: ClockBuiltin<B>): List<B> =
        listOf(builtin("time.now_ns", Type.function(result = "now" to ScalarType.NUMBER), "Returns the current time since epoch in nanoseconds.") { clock, _ -> Num(unixNano(clock.now())) }) +
            zonedTimeBuiltins(builtin)

    val all = listOf(
        // The layout RFC3339 has only numeric zones, so the parse needs no time zone data.
        Builtin.Pure("time.parse_rfc3339_ns", Type.function("value" to ScalarType.STRING, result = "ns" to ScalarType.NUMBER), description = "Returns the time in nanoseconds parsed from the string in RFC3339 format. `undefined` if the result would be outside the valid time range that can fit within an `int64`.") { args ->
            parseNs(Str(namedLayouts["RFC3339"]!!), args.strValue(0), FixedTimeZones)
        },
        Builtin.Pure("time.parse_duration_ns", Type.function("duration" to ScalarType.STRING, result = "ns" to ScalarType.NUMBER), description = "Returns the duration in nanoseconds represented by a string.") { args -> Num(parseDuration(args.strValue(0))) },
        Builtin.Pure("test.sleep", Type.function(ScalarType.STRING, result = ScalarType.NULL)) { args ->
            val ns = parseDuration(args.strValue(0))
            // If the sleep is longer than the time that is left in the budget of the query, the sleep ends just after
            // the end of the budget. Then the meter stops the query.
            val remaining = meter.remaining
            if (ns.toLong().nanoseconds <= remaining) Thread.sleep(ns.toLong() / 1_000_000)
            else {
                Thread.sleep(remaining.inWholeMilliseconds + 1)
                meter.examine()
            }
            Null
        },
    )
}
