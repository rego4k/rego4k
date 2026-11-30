package rego4k.stdlib.time

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.types.ArrayType
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.go.GoTime

/**
 * The `time.*` builtins. They use the Go time layouts of [GoTime].
 * This object also has `test.sleep`. OPA uses it in its tests, and its documentation does not show it.
 */
internal object Time {
    private fun intArg(args: List<Value>, i: Int): Long {
        val n = args.num(i)
        return n.toLongOrNull() ?: throw OperandTypeException("operand ${i + 1} must be integer number but got floating-point number")
    }

    val all = listOf(
        Builtin("time.now_ns", Type.function(result = ScalarType.NUMBER)) { Num(nowNanos) },
        Builtin("time.parse_ns", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.NUMBER)) { args ->
            val layout = args.str(0).let { GoTime.namedLayouts[it] ?: it }
            val ns = try { GoTime.parse(layout, args.str(1)) } catch (e: GoTime.ParseError) { throw BuiltinException(e.message!!) }
                catch (e: java.time.DateTimeException) { throw BuiltinException(e.message ?: "invalid time") }
            GoTime.checkRange(ns)
        },
        Builtin("time.parse_rfc3339_ns", Type.function(ScalarType.STRING, result = ScalarType.NUMBER)) { args ->
            val ns = try { GoTime.parse(GoTime.namedLayouts["RFC3339"]!!, args.str(0)) } catch (e: GoTime.ParseError) { throw BuiltinException(e.message!!) }
                catch (e: java.time.DateTimeException) { throw BuiltinException(e.message ?: "invalid time") }
            GoTime.checkRange(ns)
        },
        Builtin("time.parse_duration_ns", Type.function(ScalarType.STRING, result = ScalarType.NUMBER)) { args -> Num(GoTime.parseDuration(args.str(0))) },
        Builtin("time.date", Type.function(Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null)), result = ArrayType(listOf(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER), null))) { args ->
            val (t) = GoTime.timeArg(args[0])
            Arr(listOf(Num(t.year), Num(t.monthValue), Num(t.dayOfMonth)))
        },
        Builtin("time.clock", Type.function(Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null)), result = ArrayType(listOf(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER), null))) { args ->
            val (t) = GoTime.timeArg(args[0])
            Arr(listOf(Num(t.hour), Num(t.minute), Num(t.second)))
        },
        Builtin("time.weekday", Type.function(Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null)), result = ScalarType.STRING)) { args ->
            val (t) = GoTime.timeArg(args[0])
            Str(t.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.US))
        },
        Builtin("time.format", Type.function(Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null), ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING, ScalarType.STRING), null)), result = ScalarType.STRING)) { args ->
            val (t, _, layout) = GoTime.timeArg(args[0])
            val l = layout?.takeIf { it.isNotEmpty() }?.let { GoTime.namedLayouts[it] ?: it } ?: GoTime.namedLayouts["RFC3339Nano"]!!
            Str(GoTime.format(t, l))
        },
        Builtin("time.add_date", Type.function(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, result = ScalarType.NUMBER)) { args ->
            val (t) = GoTime.timeArg(args[0])
            val years = intArg(args, 1); val months = intArg(args, 2); val days = intArg(args, 3)
            // Go's `AddDate` normalises months and days that overflow (Jan 31 + 1 month = Mar 3).
            val m0 = t.monthValue - 1 + months
            val y = t.year + years + Math.floorDiv(m0, 12)
            val m = Math.floorMod(m0, 12) + 1
            val date = try { LocalDate.of(y.toInt(), m, 1).plusDays(t.dayOfMonth - 1 + days) }
                catch (e: java.time.DateTimeException) { throw BuiltinException("time outside of valid range") }
            val r = ZonedDateTime.of(date, t.toLocalTime(), ZoneOffset.UTC)
            GoTime.checkRange(GoTime.toNanos(r))
        },
        Builtin("time.diff", Type.function(Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null)), Type.anyOf(ScalarType.NUMBER, ArrayType(listOf(ScalarType.NUMBER, ScalarType.STRING), null)), result = ArrayType(listOf(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER), null))) { args ->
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
        Builtin("test.sleep", Type.function(ScalarType.STRING, result = ScalarType.NULL)) { args ->
            val ns = GoTime.parseDuration(args.str(0))
            Thread.sleep(ns.toLong() / 1_000_000)
            Null
        },
    )
}
