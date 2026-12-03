package rego4k.stdlib.time

import rego4k.builtins.*
import rego4k.stdlib.go.time.ParseError
import rego4k.stdlib.go.time.addDate
import rego4k.stdlib.go.time.checkRange
import rego4k.stdlib.go.time.formatTime
import rego4k.stdlib.go.time.namedLayouts
import rego4k.stdlib.go.time.parseTime
import rego4k.stdlib.go.zoneinfo.TimeZones
import rego4k.types.ArrayType
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.values.*
import java.time.LocalDate
import rego4k.optins.Rego4kVolatile

private val timeOperand = Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null))

/**
 * The time builtins that read a zone of the [Clock]: `time.parse_ns`, `time.date`, `time.clock`, `time.weekday`,
 * `time.format`, `time.add_date` and `time.diff`. See [rego4k.stdlib.clockBuiltins].
 */
@Rego4kVolatile fun <B : Builtin> zonedTimeBuiltins(builtin: ClockBuiltin<B>): List<B> = listOf(
    builtin("time.parse_ns", Type.function("layout" to ScalarType.STRING, "value" to ScalarType.STRING, result = "ns" to ScalarType.NUMBER), "Returns the time in nanoseconds parsed from the string in the given format. `undefined` if the result would be outside the valid time range that can fit within an `int64`.") { clock, args ->
        val layout = args.strValue(0).let { s -> namedLayouts[s.value]?.let(::Str) ?: s }
        parseNs(layout, args.strValue(1), clock.zones)
    },
    builtin("time.date", Type.function("x" to timeOperand, result = "date" to ArrayType(listOf(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER), null)), "Returns the `[year, month, day]` for the nanoseconds since epoch.") { clock, args ->
        val (t) = timeArg(args[0], clock.zones)
        Arr(listOf(Num(t.year), Num(t.monthValue), Num(t.dayOfMonth)))
    },
    builtin("time.clock", Type.function("x" to timeOperand, result = "output" to ArrayType(listOf(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER), null)), "Returns the `[hour, minute, second]` of the day for the nanoseconds since epoch.") { clock, args ->
        val (t) = timeArg(args[0], clock.zones)
        Arr(listOf(Num(t.hour), Num(t.minute), Num(t.second)))
    },
    builtin("time.weekday", Type.function("x" to timeOperand, result = "day" to ScalarType.STRING), "Returns the day of the week (Monday, Tuesday, ...) for the nanoseconds since epoch.") { clock, args ->
        val (t) = timeArg(args[0], clock.zones)
        Str(t.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.US))
    },
    builtin("time.format", Type.function("x" to Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null), ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING, ScalarType.STRING), null)), result = "formatted timestamp" to ScalarType.STRING), "Returns the formatted timestamp for the nanoseconds since epoch.") { clock, args ->
        val (t, _, layout) = timeArg(args[0], clock.zones)
        val l = layout?.takeIf { it.isNotEmpty() }?.let { namedLayouts[it] ?: it } ?: namedLayouts["RFC3339Nano"]!!
        Str(formatTime(t, l, clock.zones))
    },
    builtin("time.add_date", Type.function("ns" to ScalarType.NUMBER, "years" to ScalarType.NUMBER, "months" to ScalarType.NUMBER, "days" to ScalarType.NUMBER, result = "output" to ScalarType.NUMBER), "Returns the nanoseconds since epoch after adding years, months and days to nanoseconds. Month & day values outside their usual ranges after the operation and will be normalized - for example, October 32 would become November 1. `undefined` if the result would be outside the valid time range that can fit within an `int64`.") { clock, args ->
        val (t) = timeArg(args[0], clock.zones)
        addDate(t, args.int(1), args.int(2), args.int(3))
    },
    builtin("time.diff", Type.function("ns1" to timeOperand, "ns2" to timeOperand, result = "output" to ArrayType(listOf(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER), null)), "Returns the difference between two unix timestamps in nanoseconds (with optional timezone strings).") { clock, args ->
        var (t1, n1) = timeArg(args[0], clock.zones)
        var (t2, n2) = timeArg(args[1], clock.zones)
        if (n1 > n2) { val tt = t1; t1 = t2; t2 = tt }
        t2 = t2.withZoneSameInstant(t1.zone)
        var year = t2.year - t1.year
        var month = t2.monthValue - t1.monthValue
        var day = t2.dayOfMonth - t1.dayOfMonth
        var hour = t2.hour - t1.hour
        var min = t2.minute - t1.minute
        var sec = t2.second - t1.second
        if (sec < 0) { sec += 60; min-- }
        if (min < 0) { min += 60; hour-- }
        if (hour < 0) { hour += 24; day-- }
        if (day < 0) {
            day += LocalDate.of(t1.year, t1.monthValue, 1).lengthOfMonth()
            month--
        }
        if (month < 0) { month += 12; year-- }
        Arr(listOf(year, month, day, hour, min, sec).map { Num(it) })
    },
)

/** Go's `time.Parse` of [value] with the [layout], in Unix nanoseconds. */
@Rego4kVolatile fun parseNs(layout: Str, value: Str, zones: TimeZones): Num {
    val ns = try { parseTime(layout, value, zones) } catch (e: ParseError) { throw BuiltinException(e.message!!) }
        catch (e: java.time.DateTimeException) { throw BuiltinException(e.message ?: "invalid time") }
    return checkRange(ns)
}
