package rego4k.stdlib

import java.math.BigDecimal
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import rego4k.builtins.*
import rego4k.values.*

/** Layouts of the Go `time` package ("2006-01-02T15:04:05Z07:00"), to parse and format times. */
internal object GoTime {
    private val MIN_NS = BigInteger.valueOf(Long.MIN_VALUE)
    private val MAX_NS = BigInteger.valueOf(Long.MAX_VALUE)
    private val BILLION = BigInteger.valueOf(1_000_000_000)

    val namedLayouts = mapOf(
        "ANSIC" to "Mon Jan _2 15:04:05 2006",
        "UnixDate" to "Mon Jan _2 15:04:05 MST 2006",
        "RubyDate" to "Mon Jan 02 15:04:05 -0700 2006",
        "RFC822" to "02 Jan 06 15:04 MST",
        "RFC822Z" to "02 Jan 06 15:04 -0700",
        "RFC850" to "Monday, 02-Jan-06 15:04:05 MST",
        "RFC1123" to "Mon, 02 Jan 2006 15:04:05 MST",
        "RFC1123Z" to "Mon, 02 Jan 2006 15:04:05 -0700",
        "RFC3339" to "2006-01-02T15:04:05Z07:00",
        "RFC3339Nano" to "2006-01-02T15:04:05.999999999Z07:00",
        "Kitchen" to "3:04PM",
        "Stamp" to "Jan _2 15:04:05",
        "StampMilli" to "Jan _2 15:04:05.000",
        "StampMicro" to "Jan _2 15:04:05.000000",
        "StampNano" to "Jan _2 15:04:05.000000000",
        "DateTime" to "2006-01-02 15:04:05",
        "DateOnly" to "2006-01-02",
        "TimeOnly" to "15:04:05",
    )

    private val longMonths = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    private val longDays = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")

    // Chunk kinds
    sealed interface Chunk
    data class Lit(val s: String) : Chunk
    data class Std(val code: String, val digits: Int = 0) : Chunk // digits for fractional seconds

    fun chunks(layout: String): List<Chunk> {
        val out = ArrayList<Chunk>()
        val lit = StringBuilder()
        fun std(c: Std) { if (lit.isNotEmpty()) { out += Lit(lit.toString()); lit.clear() }; out += c }
        var i = 0
        val n = layout.length
        fun at(s: String) = layout.startsWith(s, i)
        while (i < n) {
            val c = layout[i]
            when {
                c == 'J' && at("January") -> { std(Std("January")); i += 7 }
                c == 'J' && at("Jan") -> { std(Std("Jan")); i += 3 }
                c == 'M' && at("Monday") -> { std(Std("Monday")); i += 6 }
                c == 'M' && at("Mon") -> { std(Std("Mon")); i += 3 }
                c == 'M' && at("MST") -> { std(Std("MST")); i += 3 }
                c == '0' && i + 1 < n && layout[i + 1] in '1'..'6' -> { std(Std("0" + layout[i + 1])); i += 2 }
                c == '0' && at("002") -> { std(Std("002")); i += 3 }
                c == '1' && i + 1 < n && layout[i + 1] == '5' -> { std(Std("15")); i += 2 }
                c == '1' -> { std(Std("1")); i += 1 }
                c == '2' && at("2006") -> { std(Std("2006")); i += 4 }
                c == '2' -> { std(Std("2")); i += 1 }
                c == '_' && at("_2006") -> { lit.append('_'); std(Std("2006")); i += 5 }
                c == '_' && at("__2") -> { std(Std("__2")); i += 3 }
                c == '_' && at("_2") -> { std(Std("_2")); i += 2 }
                c == '3' || c == '4' || c == '5' -> { std(Std(c.toString())); i += 1 }
                c == 'P' && at("PM") -> { std(Std("PM")); i += 2 }
                c == 'p' && at("pm") -> { std(Std("pm")); i += 2 }
                c == '-' && (at("-070000") || at("-07:00:00") || at("-0700") || at("-07:00") || at("-07")) -> {
                    val code = listOf("-070000", "-07:00:00", "-0700", "-07:00", "-07").first { at(it) }
                    std(Std(code)); i += code.length
                }
                c == 'Z' && (at("Z070000") || at("Z07:00:00") || at("Z0700") || at("Z07:00") || at("Z07")) -> {
                    val code = listOf("Z070000", "Z07:00:00", "Z0700", "Z07:00", "Z07").first { at(it) }
                    std(Std(code)); i += code.length
                }
                (c == '.' || c == ',') && i + 1 < n && (layout[i + 1] == '0' || layout[i + 1] == '9') -> {
                    val ch = layout[i + 1]
                    var j = i + 1
                    while (j < n && layout[j] == ch) j++
                    if (j < n && layout[j].isDigit()) { lit.append(c); i++ }
                    else { std(Std(if (ch == '0') "frac0" else "frac9", j - (i + 1))); i = j }
                }
                else -> { lit.append(c); i++ }
            }
        }
        if (lit.isNotEmpty()) out += Lit(lit.toString())
        return out
    }

    class ParseError(msg: String) : Exception(msg)

    /** Parses [value] with the Go [layout]. Returns nanoseconds since the epoch. */
    fun parse(layout: String, value: String): BigInteger {
        val cs = chunks(layout)
        var v = value
        var year = 1; var month = 1; var day = 1; var hour = 0; var min = 0; var sec = 0; var nsec = 0
        var yday = -1
        var pm = false; var am = false
        var offset: Int? = null
        fun bad(): Nothing = throw ParseError("cannot parse ${GoFmt.goQuote(value)} as ${GoFmt.goQuote(layout)}")
        fun num(fixed: Boolean, maxDigits: Int = 2): Int {
            var k = 0
            while (k < v.length && k < maxDigits && v[k] in '0'..'9') k++
            if (k == 0 || (fixed && k < maxDigits)) bad()
            val r = v.substring(0, k).toInt()
            v = v.substring(k)
            return r
        }
        fun lookup(names: List<String>, len: Int?): Int {
            for ((i, name) in names.withIndex()) {
                val nm = if (len != null) name.substring(0, len) else name
                if (v.length >= nm.length && v.substring(0, nm.length).equals(nm, ignoreCase = true)) { v = v.substring(nm.length); return i }
            }
            bad()
        }
        fun frac(digits: Int): Int {
            // `v` starts with '.' or ','. Take [digits] digits.
            val ds = v.substring(1, 1 + digits)
            if (!ds.all { it in '0'..'9' }) bad()
            v = v.substring(1 + digits)
            return (ds + "000000000").substring(0, 9).toInt()
        }
        for ((idx, c) in cs.withIndex()) {
            when (c) {
                is Lit -> { if (!v.startsWith(c.s)) bad(); v = v.substring(c.s.length) }
                is Std -> when (c.code) {
                    "06" -> { val y = num(true); year = if (y >= 69) 1900 + y else 2000 + y }
                    "2006" -> { if (v.length < 4 || !v.substring(0, 4).all { it in '0'..'9' }) bad(); year = v.substring(0, 4).toInt(); v = v.substring(4) }
                    "Jan" -> month = lookup(longMonths, 3) + 1
                    "January" -> month = lookup(longMonths, null) + 1
                    "01", "1" -> { month = num(c.code == "01"); if (month < 1 || month > 12) throw ParseError("month out of range") }
                    "Mon" -> lookup(longDays, 3)
                    "Monday" -> lookup(longDays, null)
                    "02", "2", "_2" -> { if (c.code == "_2" && v.startsWith(" ")) v = v.substring(1); day = num(c.code == "02") }
                    "002", "__2" -> { if (c.code == "__2") v = v.trimStart(' '); yday = num(c.code == "002", 3) }
                    "15" -> { hour = num(false); if (hour > 23) throw ParseError("hour out of range") }
                    "03", "3" -> { hour = num(c.code == "03"); if (hour > 12) throw ParseError("hour out of range") }
                    "04", "4" -> { min = num(c.code == "04"); if (min > 59) throw ParseError("minute out of range") }
                    "05", "5" -> {
                        sec = num(c.code == "05"); if (sec > 59) throw ParseError("second out of range")
                        // Accept fractional seconds after the seconds field, also if the layout does not have them.
                        val next = cs.getOrNull(idx + 1)
                        if (v.length >= 2 && (v[0] == '.' || v[0] == ',') && v[1].isDigit() && !(next is Std && next.code.startsWith("frac"))) {
                            var k = 1
                            while (k < v.length && v[k].isDigit()) k++
                            nsec = frac(minOf(k - 1, 9)).also { while (v.isNotEmpty() && v[0].isDigit()) v = v.substring(1) }
                        }
                    }
                    "PM" -> { if (v.startsWith("PM")) pm = true else if (v.startsWith("AM")) am = true else bad(); v = v.substring(2) }
                    "pm" -> { if (v.startsWith("pm")) pm = true else if (v.startsWith("am")) am = true else bad(); v = v.substring(2) }
                    "frac0" -> { if (v.length < 1 + c.digits || (v[0] != '.' && v[0] != ',')) bad(); nsec = frac(c.digits) }
                    "frac9" -> {
                        if (v.length >= 2 && (v[0] == '.' || v[0] == ',') && v[1].isDigit()) {
                            var k = 1
                            while (k < v.length && v[k].isDigit()) k++
                            val digits = k - 1
                            nsec = frac(minOf(digits, 9))
                            while (v.isNotEmpty() && v[0].isDigit()) v = v.substring(1)
                        }
                    }
                    "MST" -> {
                        if (v.startsWith("UTC")) { offset = 0; v = v.substring(3) }
                        else {
                            var k = 0
                            while (k < v.length && v[k].isUpperCase()) k++
                            if (k < 3) bad()
                            offset = 0
                            v = v.substring(k)
                        }
                    }
                    else -> { // Numeric zones
                        if (c.code.startsWith("Z") && v.startsWith("Z")) { offset = 0; v = v.substring(1) }
                        else {
                            if (v.isEmpty() || (v[0] != '+' && v[0] != '-')) bad()
                            val sign = if (v[0] == '-') -1 else 1
                            v = v.substring(1)
                            val colon = c.code.contains(':')
                            val hh = num(true)
                            var mm = 0; var ss = 0
                            if (c.code.length > 3) {
                                if (colon) { if (!v.startsWith(":")) bad(); v = v.substring(1) }
                                mm = num(true)
                                if (c.code.endsWith("0000") || c.code.endsWith(":00:00")) {
                                    if (colon) { if (!v.startsWith(":")) bad(); v = v.substring(1) }
                                    ss = num(true)
                                }
                            }
                            offset = sign * (hh * 3600 + mm * 60 + ss)
                        }
                    }
                }
            }
        }
        if (v.isNotEmpty()) throw ParseError("extra text: ${GoFmt.goQuote(v)}")
        if (pm && hour < 12) hour += 12 else if (am && hour == 12) hour = 0
        val date = if (yday >= 0) LocalDate.ofYearDay(year, yday) else {
            if (day < 1 || day > LocalDate.of(year, month, 1).lengthOfMonth()) throw ParseError("day out of range")
            LocalDate.of(year, month, day)
        }
        val ldt = LocalDateTime.of(date, java.time.LocalTime.of(hour, min, sec, nsec))
        val epochSec = ldt.toEpochSecond(ZoneOffset.ofTotalSeconds(offset ?: 0))
        return BigInteger.valueOf(epochSec).multiply(BILLION).add(BigInteger.valueOf(nsec.toLong()))
    }

    fun format(t: ZonedDateTime, layout: String): String {
        val sb = StringBuilder()
        for (c in chunks(layout)) {
            when (c) {
                is Lit -> sb.append(c.s)
                is Std -> when (c.code) {
                    "06" -> sb.append("%02d".format(Math.floorMod(t.year, 100)))
                    "2006" -> sb.append("%04d".format(t.year))
                    "Jan" -> sb.append(longMonths[t.monthValue - 1].substring(0, 3))
                    "January" -> sb.append(longMonths[t.monthValue - 1])
                    "01" -> sb.append("%02d".format(t.monthValue))
                    "1" -> sb.append(t.monthValue)
                    "Mon" -> sb.append(longDays[t.dayOfWeek.value % 7].substring(0, 3))
                    "Monday" -> sb.append(longDays[t.dayOfWeek.value % 7])
                    "02" -> sb.append("%02d".format(t.dayOfMonth))
                    "2" -> sb.append(t.dayOfMonth)
                    "_2" -> sb.append("%2d".format(t.dayOfMonth))
                    "002" -> sb.append("%03d".format(t.dayOfYear))
                    "__2" -> sb.append("%3d".format(t.dayOfYear))
                    "15" -> sb.append("%02d".format(t.hour))
                    "03" -> sb.append("%02d".format(if (t.hour % 12 == 0) 12 else t.hour % 12))
                    "3" -> sb.append(if (t.hour % 12 == 0) 12 else t.hour % 12)
                    "04" -> sb.append("%02d".format(t.minute))
                    "4" -> sb.append(t.minute)
                    "05" -> sb.append("%02d".format(t.second))
                    "5" -> sb.append(t.second)
                    "PM" -> sb.append(if (t.hour >= 12) "PM" else "AM")
                    "pm" -> sb.append(if (t.hour >= 12) "pm" else "am")
                    "frac0" -> sb.append('.').append("%09d".format(t.nano).substring(0, c.digits))
                    "frac9" -> {
                        val f = "%09d".format(t.nano).substring(0, c.digits).trimEnd('0')
                        if (f.isNotEmpty()) sb.append('.').append(f)
                    }
                    "MST" -> {
                        val off = t.offset.totalSeconds
                        val abbr = t.zone.let { z ->
                            if (z is ZoneOffset) null
                            else java.time.format.DateTimeFormatter.ofPattern("zzz", java.util.Locale.US).format(t).takeIf { it.all { ch -> ch.isLetter() } }
                        }
                        sb.append(abbr ?: if (off == 0) "UTC" else zoneOffset(off, "-0700"))
                    }
                    else -> {
                        val off = t.offset.totalSeconds
                        if (c.code.startsWith("Z") && off == 0) sb.append('Z')
                        else sb.append(zoneOffset(off, c.code.replace('Z', '-')))
                    }
                }
            }
        }
        return sb.toString()
    }

    private fun zoneOffset(off: Int, code: String): String {
        val sign = if (off < 0) '-' else '+'
        val a = Math.abs(off)
        val hh = "%02d".format(a / 3600)
        val mm = "%02d".format((a % 3600) / 60)
        val ss = "%02d".format(a % 60)
        return when (code) {
            "-07" -> "$sign$hh"
            "-0700" -> "$sign$hh$mm"
            "-07:00" -> "$sign$hh:$mm"
            "-070000" -> "$sign$hh$mm$ss"
            "-07:00:00" -> "$sign$hh:$mm:$ss"
            else -> "$sign$hh$mm"
        }
    }

    fun checkRange(ns: BigInteger): Num {
        if (ns < MIN_NS || ns > MAX_NS) throw BuiltinException("time outside of valid range")
        return Num(ns)
    }

    fun zone(name: String): ZoneId = when (name) {
        "", "UTC" -> ZoneOffset.UTC
        "Local" -> ZoneId.systemDefault()
        else -> try { ZoneId.of(name) } catch (e: Exception) { throw BuiltinException("unknown time zone $name") }
    }

    /** A timestamp operand: `ns` or `[ns, tz]`. If [allowLayout] is true, it can also be `[ns, tz, layout]`. */
    fun timeArg(v: Value, pos: Int, allowLayout: Boolean = false): Triple<ZonedDateTime, Long, String?> {
        val (nsV, tz, layout) = when (v) {
            is Num -> Triple(v, "", null)
            is Arr -> {
                if (v.size < 1 || v.size > (if (allowLayout) 3 else 2)) throw OperandTypeException("operand $pos must be an array of length ${if (allowLayout) "2 or 3" else "2"}")
                Triple(v[0] as? Num ?: throw typeError(pos, v[0], "number"),
                    (v.items.getOrNull(1) as? Str)?.value ?: if (v.size > 1) throw typeError(pos, v[1], "string") else "",
                    (v.items.getOrNull(2) as? Str)?.value)
            }
            else -> throw typeError(pos, v, "number", "array")
        }
        val ns = nsV.value.setScale(0, java.math.RoundingMode.DOWN).toBigInteger()
        if (ns < MIN_NS || ns > MAX_NS) throw BuiltinException("timestamp too big")
        val l = ns.toLong()
        val inst = Instant.ofEpochSecond(Math.floorDiv(l, 1_000_000_000L), Math.floorMod(l, 1_000_000_000L))
        return Triple(ZonedDateTime.ofInstant(inst, zone(tz)), l, layout)
    }

    fun toNanos(t: ZonedDateTime): BigInteger =
        BigInteger.valueOf(t.toEpochSecond()).multiply(BILLION).add(BigInteger.valueOf(t.nano.toLong()))

    /** Like Go's `time.ParseDuration`, with the added units d, w and y. */
    fun parseDuration(s0: String): BigInteger {
        var s = s0
        if (s.isEmpty()) throw BuiltinException("time: invalid duration ${GoFmt.goQuote(s0)}")
        var neg = false
        if (s[0] == '-' || s[0] == '+') { neg = s[0] == '-'; s = s.substring(1) }
        if (s == "0") return BigInteger.ZERO
        if (s.isEmpty()) throw BuiltinException("time: invalid duration ${GoFmt.goQuote(s0)}")
        var total = BigDecimal.ZERO
        while (s.isNotEmpty()) {
            var i = 0
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            val numStr = s.substring(0, i)
            if (numStr.isEmpty() || numStr == ".") throw BuiltinException("time: invalid duration ${GoFmt.goQuote(s0)}")
            s = s.substring(i)
            var j = 0
            while (j < s.length && !(s[j].isDigit() || s[j] == '.')) j++
            val unit = s.substring(0, j)
            s = s.substring(j)
            val mult: Long = when (unit) {
                "ns" -> 1L; "us", "µs", "μs" -> 1_000L; "ms" -> 1_000_000L; "s" -> 1_000_000_000L
                "m" -> 60_000_000_000L; "h" -> 3_600_000_000_000L; "d" -> 86_400_000_000_000L
                "w" -> 604_800_000_000_000L; "y" -> 31_536_000_000_000_000L
                "" -> throw BuiltinException("time: missing unit in duration ${GoFmt.goQuote(s0)}")
                else -> throw BuiltinException("time: unknown unit ${GoFmt.goQuote(unit)} in duration ${GoFmt.goQuote(s0)}")
            }
            total = total.add(BigDecimal(numStr).multiply(BigDecimal(mult)))
        }
        var r = total.setScale(0, java.math.RoundingMode.DOWN).toBigInteger()
        if (neg) r = r.negate()
        if (r > MAX_NS || r < MIN_NS) throw BuiltinException("time: invalid duration ${GoFmt.goQuote(s0)}")
        return r
    }
}

internal object TimeBuiltins {
    private fun intArg(args: List<Value>, i: Int): Long {
        val n = args.num(i)
        return n.toLongOrNull() ?: throw OperandTypeException("operand ${i + 1} must be integer number but got floating-point number")
    }

    val all = listOf(
        Builtin("time.parse_ns", 2) { args ->
            val layout = args.str(0).let { GoTime.namedLayouts[it] ?: it }
            val ns = try { GoTime.parse(layout, args.str(1)) } catch (e: GoTime.ParseError) { throw BuiltinException("parsing time ${e.message}") }
                catch (e: java.time.DateTimeException) { throw BuiltinException(e.message ?: "invalid time") }
            GoTime.checkRange(ns)
        },
        Builtin("time.parse_rfc3339_ns", 1) { args ->
            val ns = try { GoTime.parse(GoTime.namedLayouts["RFC3339"]!!, args.str(0)) } catch (e: GoTime.ParseError) { throw BuiltinException("parsing time ${e.message}") }
                catch (e: java.time.DateTimeException) { throw BuiltinException(e.message ?: "invalid time") }
            GoTime.checkRange(ns)
        },
        Builtin("time.parse_duration_ns", 1) { args -> Num(GoTime.parseDuration(args.str(0))) },
        Builtin("time.date", 1) { args ->
            val (t) = GoTime.timeArg(args[0], 1)
            Arr(listOf(Num(t.year), Num(t.monthValue), Num(t.dayOfMonth)))
        },
        Builtin("time.clock", 1) { args ->
            val (t) = GoTime.timeArg(args[0], 1)
            Arr(listOf(Num(t.hour), Num(t.minute), Num(t.second)))
        },
        Builtin("time.weekday", 1) { args ->
            val (t) = GoTime.timeArg(args[0], 1)
            Str(t.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.US))
        },
        Builtin("time.format", 1) { args ->
            val (t, _, layout) = GoTime.timeArg(args[0], 1, allowLayout = true)
            val l = layout?.let { GoTime.namedLayouts[it] ?: it } ?: GoTime.namedLayouts["RFC3339Nano"]!!
            Str(GoTime.format(t, l))
        },
        Builtin("time.add_date", 4) { args ->
            val ns = args.num(0).toLongOrNull() ?: throw BuiltinException("timestamp too big")
            val years = intArg(args, 1); val months = intArg(args, 2); val days = intArg(args, 3)
            val inst = Instant.ofEpochSecond(Math.floorDiv(ns, 1_000_000_000L), Math.floorMod(ns, 1_000_000_000L))
            val t = ZonedDateTime.ofInstant(inst, ZoneOffset.UTC)
            // Go's `AddDate` normalises months and days that overflow (Jan 31 + 1 month = Mar 3).
            val m0 = t.monthValue - 1 + months
            val y = t.year + years + Math.floorDiv(m0, 12)
            val m = Math.floorMod(m0, 12) + 1
            val date = try { LocalDate.of(y.toInt(), m, 1).plusDays(t.dayOfMonth - 1 + days) }
                catch (e: java.time.DateTimeException) { throw BuiltinException("time outside of valid range") }
            val r = ZonedDateTime.of(date, t.toLocalTime(), ZoneOffset.UTC)
            GoTime.checkRange(GoTime.toNanos(r))
        },
        Builtin("time.diff", 2) { args ->
            var (t1, n1) = GoTime.timeArg(args[0], 1)
            var (t2, n2) = GoTime.timeArg(args[1], 2)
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
}
