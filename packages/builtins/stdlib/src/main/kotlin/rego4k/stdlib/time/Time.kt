package rego4k.stdlib.time

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.types.ArrayType
import rego4k.types.FunctionType
import java.time.LocalDate
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.go.GoTime
import rego4k.stdlib.go.TimeZones

/**
 * The `time.*` builtins. They use the Go time layouts of [GoTime].
 * This object also has `test.sleep`. OPA uses it in its tests, and its documentation does not show it.
 *
 * The builtins of [all] are pure: they know only UTC and the fixed offsets of a timestamp text ([TimeZones.FIXED]). The [impure]
 * builtins replace the builtins that read a zone, and they know the zones of the time zone data ([TimeZones.DATA]).
 */
internal object Time {
    private val timeOperand = Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null))

    /** The builtins that read a zone, with the [zones]. [builtin] makes a builtin of the kind that the [zones] give. */
    private fun zoned(zones: TimeZones, builtin: (String, FunctionType, (List<Value>) -> Value) -> Builtin) = listOf(
        builtin("time.parse_ns", Type.function("layout" to ScalarType.STRING, "value" to ScalarType.STRING, result = "ns" to ScalarType.NUMBER)) { args ->
            val layout = args.str(0).let { GoTime.namedLayouts[it] ?: it }
            parse(layout, args.strValue(1), zones)
        },
        builtin("time.date", Type.function("x" to timeOperand, result = "date" to ArrayType(listOf(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER), null))) { args ->
            val (t) = GoTime.timeArg(args[0], zones)
            Arr(listOf(Num(t.year), Num(t.monthValue), Num(t.dayOfMonth)))
        },
        builtin("time.clock", Type.function("x" to timeOperand, result = "output" to ArrayType(listOf(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER), null))) { args ->
            val (t) = GoTime.timeArg(args[0], zones)
            Arr(listOf(Num(t.hour), Num(t.minute), Num(t.second)))
        },
        builtin("time.weekday", Type.function("x" to timeOperand, result = "day" to ScalarType.STRING)) { args ->
            val (t) = GoTime.timeArg(args[0], zones)
            Str(t.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.US))
        },
        builtin("time.format", Type.function("x" to Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null), ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING, ScalarType.STRING), null)), result = "formatted timestamp" to ScalarType.STRING)) { args ->
            val (t, _, layout) = GoTime.timeArg(args[0], zones)
            val l = layout?.takeIf { it.isNotEmpty() }?.let { GoTime.namedLayouts[it] ?: it } ?: GoTime.namedLayouts["RFC3339Nano"]!!
            Str(GoTime.format(t, l))
        },
        builtin("time.add_date", Type.function("ns" to ScalarType.NUMBER, "years" to ScalarType.NUMBER, "months" to ScalarType.NUMBER, "days" to ScalarType.NUMBER, result = "output" to ScalarType.NUMBER)) { args ->
            val (t) = GoTime.timeArg(args[0], zones)
            GoTime.addDate(t, args.int(1), args.int(2), args.int(3))
        },
        builtin("time.diff", Type.function("ns1" to timeOperand, "ns2" to timeOperand, result = "output" to ArrayType(listOf(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER), null))) { args ->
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
    private fun parse(layout: String, value: Str, zones: TimeZones): Num {
        val ns = try { GoTime.parse(layout, value, zones) } catch (e: GoTime.ParseError) { throw BuiltinException(e.message!!) }
            catch (e: java.time.DateTimeException) { throw BuiltinException(e.message ?: "invalid time") }
        return GoTime.checkRange(ns)
    }

    val all = zoned(TimeZones.FIXED) { name, type, fn -> Builtin.Pure(name, type) { args -> fn(args) } } + listOf(
        Builtin.Pure("time.now_ns", Type.function(result = "now" to ScalarType.NUMBER)) { Num(GoTime.unixNano(timestamp)) },
        // The layout RFC3339 has only numeric zones, so the parse needs no time zone data.
        Builtin.Pure("time.parse_rfc3339_ns", Type.function("value" to ScalarType.STRING, result = "ns" to ScalarType.NUMBER)) { args ->
            parse(GoTime.namedLayouts["RFC3339"]!!, args.strValue(0), TimeZones.FIXED)
        },
        Builtin.Pure("time.parse_duration_ns", Type.function("duration" to ScalarType.STRING, result = "ns" to ScalarType.NUMBER)) { args -> Num(GoTime.parseDuration(args.strValue(0))) },
        Builtin.Pure("test.sleep", Type.function(ScalarType.STRING, result = ScalarType.NULL)) { args ->
            val ns = GoTime.parseDuration(args.strValue(0))
            Thread.sleep(ns.toLong() / 1_000_000)
            Null
        },
    )

    val impure = zoned(TimeZones.DATA) { name, type, fn -> Builtin.Impure(name, type) { args -> fn(args) } }
}
