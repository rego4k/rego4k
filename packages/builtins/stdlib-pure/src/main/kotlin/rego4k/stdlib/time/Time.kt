package rego4k.stdlib.time

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.go.GoTime
import rego4k.stdlib.go.zoneinfo.FixedTimeZones

/**
 * The `time.*` builtins. They use the Go time layouts of [GoTime].
 * This object also has `test.sleep`. OPA uses it in its tests, and its documentation does not show it.
 *
 * The builtins are pure: they know only UTC and the fixed offsets of a timestamp text ([FixedTimeZones]). The module
 * `rego4k-builtins-stdlib-impure` replaces the builtins that read a zone (see [zonedTimeBuiltins]) with builtins that know the
 * zones of the time zone data.
 */
internal object Time {
    val all = zonedTimeBuiltins(FixedTimeZones) { name, type, description, fn -> Builtin.Pure(name, type, description = description) { args -> fn(args) } } + listOf(
        Builtin.Pure("time.now_ns", Type.function(result = "now" to ScalarType.NUMBER), description = "Returns the current time since epoch in nanoseconds.") { Num(GoTime.unixNano(timestamp)) },
        // The layout RFC3339 has only numeric zones, so the parse needs no time zone data.
        Builtin.Pure("time.parse_rfc3339_ns", Type.function("value" to ScalarType.STRING, result = "ns" to ScalarType.NUMBER), description = "Returns the time in nanoseconds parsed from the string in RFC3339 format. `undefined` if the result would be outside the valid time range that can fit within an `int64`.") { args ->
            parseTime(GoTime.namedLayouts["RFC3339"]!!, args.strValue(0), FixedTimeZones)
        },
        Builtin.Pure("time.parse_duration_ns", Type.function("duration" to ScalarType.STRING, result = "ns" to ScalarType.NUMBER), description = "Returns the duration in nanoseconds represented by a string.") { args -> Num(GoTime.parseDuration(args.strValue(0))) },
        Builtin.Pure("test.sleep", Type.function(ScalarType.STRING, result = ScalarType.NULL)) { args ->
            val ns = GoTime.parseDuration(args.strValue(0))
            Thread.sleep(ns.toLong() / 1_000_000)
            Null
        },
    )
}
