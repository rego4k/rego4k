package rego4k.stdlib.time

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.types.ArrayType
import java.time.LocalDate
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.go.GoTime

/**
 * The `time.*` builtins. They use the Go time layouts of [GoTime].
 * This object also has `test.sleep`. OPA uses it in its tests, and its documentation does not show it.
 */
internal object Time {
    val all = listOf(
        Builtin.Pure("time.now_ns", Type.function(result = "now" to ScalarType.NUMBER)) { Num(GoTime.unixNano(timestamp)) },
        Builtin.Pure("time.parse_ns", Type.function("layout" to ScalarType.STRING, "value" to ScalarType.STRING, result = "ns" to ScalarType.NUMBER)) { args ->
            val layout = args.str(0).let { GoTime.namedLayouts[it] ?: it }
            val ns = try { GoTime.parse(layout, args.strValue(1)) } catch (e: GoTime.ParseError) { throw BuiltinException(e.message!!) }
                catch (e: java.time.DateTimeException) { throw BuiltinException(e.message ?: "invalid time") }
            GoTime.checkRange(ns)
        },
        Builtin.Pure("time.parse_rfc3339_ns", Type.function("value" to ScalarType.STRING, result = "ns" to ScalarType.NUMBER)) { args ->
            val ns = try { GoTime.parse(GoTime.namedLayouts["RFC3339"]!!, args.strValue(0)) } catch (e: GoTime.ParseError) { throw BuiltinException(e.message!!) }
                catch (e: java.time.DateTimeException) { throw BuiltinException(e.message ?: "invalid time") }
            GoTime.checkRange(ns)
        },
        Builtin.Pure("time.parse_duration_ns", Type.function("duration" to ScalarType.STRING, result = "ns" to ScalarType.NUMBER)) { args -> Num(GoTime.parseDuration(args.strValue(0))) },
        Builtin.Pure("time.date", Type.function("x" to Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null)), result = "date" to ArrayType(listOf(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER), null))) { args ->
            val (t) = GoTime.timeArg(args[0])
            Arr(listOf(Num(t.year), Num(t.monthValue), Num(t.dayOfMonth)))
        },
        Builtin.Pure("time.clock", Type.function("x" to Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null)), result = "output" to ArrayType(listOf(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER), null))) { args ->
            val (t) = GoTime.timeArg(args[0])
            Arr(listOf(Num(t.hour), Num(t.minute), Num(t.second)))
        },
        Builtin.Pure("time.weekday", Type.function("x" to Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null)), result = "day" to ScalarType.STRING)) { args ->
            val (t) = GoTime.timeArg(args[0])
            Str(t.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.US))
        },
        Builtin.Pure("time.format", Type.function("x" to Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null), ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING, ScalarType.STRING), null)), result = "formatted timestamp" to ScalarType.STRING)) { args ->
            val (t, _, layout) = GoTime.timeArg(args[0])
            val l = layout?.takeIf { it.isNotEmpty() }?.let { GoTime.namedLayouts[it] ?: it } ?: GoTime.namedLayouts["RFC3339Nano"]!!
            Str(GoTime.format(t, l))
        },
        Builtin.Pure("time.add_date", Type.function("ns" to ScalarType.NUMBER, "years" to ScalarType.NUMBER, "months" to ScalarType.NUMBER, "days" to ScalarType.NUMBER, result = "output" to ScalarType.NUMBER)) { args ->
            val (t) = GoTime.timeArg(args[0])
            GoTime.addDate(t, args.int(1), args.int(2), args.int(3))
        },
        Builtin.Pure("time.diff", Type.function("ns1" to Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null)), "ns2" to Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null)), result = "output" to ArrayType(listOf(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER), null))) { args ->
            var (t1, n1) = GoTime.timeArg(args[0])
            var (t2, n2) = GoTime.timeArg(args[1])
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
        Builtin.Pure("test.sleep", Type.function(ScalarType.STRING, result = ScalarType.NULL)) { args ->
            val ns = GoTime.parseDuration(args.strValue(0))
            Thread.sleep(ns.toLong() / 1_000_000)
            Null
        },
    )
}
