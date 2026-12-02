package rego4k.stdlib.time

import rego4k.builtins.*
import rego4k.stdlib.go.GoTime
import rego4k.stdlib.go.zoneinfo.TimeZones
import rego4k.types.ArrayType
import rego4k.types.FunctionType
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.values.*
import java.time.LocalDate

private val timeOperand = Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null))

/**
 * The time builtins that read a zone, with the [zones]: `time.parse_ns`, `time.date`, `time.clock`, `time.weekday`,
 * `time.format`, `time.add_date` and `time.diff`. [builtin] makes a builtin of the kind that the [zones] give, with its description.
 *
 * `Builtins.stdlib` has these builtins with UTC and the fixed offsets only, as pure builtins. This function is public,
 * because the module `rego4k-builtins-stdlib-impure` makes them with the time zone data, as impure builtins.
 */
fun <B : Builtin> zonedTimeBuiltins(zones: TimeZones, builtin: (String, FunctionType, String, (List<Value>) -> Value) -> B): List<B> = listOf(
    builtin("time.parse_ns", Type.function("layout" to ScalarType.STRING, "value" to ScalarType.STRING, result = "ns" to ScalarType.NUMBER), "Returns the time in nanoseconds parsed from the string in the given format. `undefined` if the result would be outside the valid time range that can fit within an `int64`.") { args ->
        val layout = args.str(0).let { GoTime.namedLayouts[it] ?: it }
        parseTime(layout, args.strValue(1), zones)
    },
    builtin("time.date", Type.function("x" to timeOperand, result = "date" to ArrayType(listOf(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER), null)), "Returns the `[year, month, day]` for the nanoseconds since epoch.") { args ->
        val (t) = GoTime.timeArg(args[0], zones)
        Arr(listOf(Num(t.year), Num(t.monthValue), Num(t.dayOfMonth)))
    },
    builtin("time.clock", Type.function("x" to timeOperand, result = "output" to ArrayType(listOf(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER), null)), "Returns the `[hour, minute, second]` of the day for the nanoseconds since epoch.") { args ->
        val (t) = GoTime.timeArg(args[0], zones)
        Arr(listOf(Num(t.hour), Num(t.minute), Num(t.second)))
    },
    builtin("time.weekday", Type.function("x" to timeOperand, result = "day" to ScalarType.STRING), "Returns the day of the week (Monday, Tuesday, ...) for the nanoseconds since epoch.") { args ->
        val (t) = GoTime.timeArg(args[0], zones)
        Str(t.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.US))
    },
    builtin("time.format", Type.function("x" to Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null), ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING, ScalarType.STRING), null)), result = "formatted timestamp" to ScalarType.STRING), "Returns the formatted timestamp for the nanoseconds since epoch.") { args ->
        val (t, _, layout) = GoTime.timeArg(args[0], zones)
        val l = layout?.takeIf { it.isNotEmpty() }?.let { GoTime.namedLayouts[it] ?: it } ?: GoTime.namedLayouts["RFC3339Nano"]!!
        Str(GoTime.format(t, l, zones))
    },
    builtin("time.add_date", Type.function("ns" to ScalarType.NUMBER, "years" to ScalarType.NUMBER, "months" to ScalarType.NUMBER, "days" to ScalarType.NUMBER, result = "output" to ScalarType.NUMBER), "Returns the nanoseconds since epoch after adding years, months and days to nanoseconds. Month & day values outside their usual ranges after the operation and will be normalized - for example, October 32 would become November 1. `undefined` if the result would be outside the valid time range that can fit within an `int64`.") { args ->
        val (t) = GoTime.timeArg(args[0], zones)
        GoTime.addDate(t, args.int(1), args.int(2), args.int(3))
    },
    builtin("time.diff", Type.function("ns1" to timeOperand, "ns2" to timeOperand, result = "output" to ArrayType(listOf(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER), null)), "Returns the difference between two unix timestamps in nanoseconds (with optional timezone strings).") { args ->
        var (t1, n1) = GoTime.timeArg(args[0], zones)
        var (t2, n2) = GoTime.timeArg(args[1], zones)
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
internal fun parseTime(layout: String, value: Str, zones: TimeZones): Num {
    val ns = try { GoTime.parse(layout, value, zones) } catch (e: GoTime.ParseError) { throw BuiltinException(e.message!!) }
        catch (e: java.time.DateTimeException) { throw BuiltinException(e.message ?: "invalid time") }
    return GoTime.checkRange(ns)
}
