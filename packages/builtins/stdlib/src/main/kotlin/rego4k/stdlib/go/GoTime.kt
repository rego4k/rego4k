package rego4k.stdlib.go

import java.math.BigDecimal
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import rego4k.builtins.*
import rego4k.stdlib.go.zoneinfo.ZoneAbbreviations
import rego4k.values.*

/** Layouts of the Go `time` package ("2006-01-02T15:04:05Z07:00"), to parse and format times. */
internal object GoTime {
    private val MIN_NS = BigInteger.valueOf(Long.MIN_VALUE)
    private val MAX_NS = BigInteger.valueOf(Long.MAX_VALUE)
    private val BILLION = BigInteger.valueOf(1_000_000_000)

    /** The layout names that OPA accepts (`acceptedTimeFormats`). OPA does not know other names of Go, for example `Kitchen`. */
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
    )

    /** The zones of Go's time zone database that have a fixed offset and their own abbreviation. Java does not know them. */
    private val fixedZones = mapOf("EST" to ZoneOffset.ofHours(-5), "MST" to ZoneOffset.ofHours(-7), "HST" to ZoneOffset.ofHours(-10))

    private val longMonths = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    private val longDays = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")

    /** A part of a layout: literal text, or a std element such as "2006" (Go's `nextStdChunk`). */
    sealed interface Chunk
    data class Lit(val s: String) : Chunk
    data class Std(val code: String, val digits: Int = 0, val separator: Char = '.') : Chunk // digits and separator for fractional seconds

    private val numericZones = listOf("-070000", "-07:00:00", "-0700", "-07:00", "-07", "Z070000", "Z07:00:00", "Z0700", "Z07:00", "Z07")

    /** Go's `nextStdChunk`: the literal prefix, the first std element (or null) and the rest of the layout. */
    private fun nextStdChunk(layout: String): Triple<String, Std?, String> {
        fun at(i: Int, s: String) = layout.startsWith(s, i)
        fun startsWithLowerCase(i: Int) = i < layout.length && layout[i] in 'a'..'z'
        for (i in layout.indices) {
            fun std(code: String, length: Int, prefixEnd: Int = i) = Triple(layout.substring(0, prefixEnd), Std(code), layout.substring(i + length))
            when (layout[i]) {
                'J' -> if (at(i, "Jan")) {
                    if (at(i, "January")) return std("January", 7)
                    if (!startsWithLowerCase(i + 3)) return std("Jan", 3)
                }
                'M' -> {
                    if (at(i, "Mon")) {
                        if (at(i, "Monday")) return std("Monday", 6)
                        if (!startsWithLowerCase(i + 3)) return std("Mon", 3)
                    }
                    if (at(i, "MST")) return std("MST", 3)
                }
                '0' -> {
                    if (i + 1 < layout.length && layout[i + 1] in '1'..'6') return std("0" + layout[i + 1], 2)
                    if (at(i, "002")) return std("002", 3)
                }
                '1' -> return if (at(i, "15")) std("15", 2) else std("1", 1)
                '2' -> return if (at(i, "2006")) std("2006", 4) else std("2", 1)
                '_' -> {
                    if (at(i, "_2")) return if (at(i, "_2006")) std("2006", 5, prefixEnd = i + 1) else std("_2", 2)
                    if (at(i, "__2")) return std("__2", 3)
                }
                '3', '4', '5' -> return std(layout[i].toString(), 1)
                'P' -> if (at(i, "PM")) return std("PM", 2)
                'p' -> if (at(i, "pm")) return std("pm", 2)
                '-', 'Z' -> numericZones.firstOrNull { at(i, it) }?.let { return std(it, it.length) }
                '.', ',' -> if (i + 1 < layout.length && (layout[i + 1] == '0' || layout[i + 1] == '9')) {
                    val ch = layout[i + 1]
                    var j = i + 1
                    while (j < layout.length && layout[j] == ch) j++
                    if (!(j < layout.length && layout[j] in '0'..'9')) {
                        return Triple(layout.substring(0, i), Std(if (ch == '0') "frac0" else "frac9", j - (i + 1), layout[i]), layout.substring(j))
                    }
                }
            }
        }
        return Triple(layout, null, "")
    }

    fun chunks(layout: String): List<Chunk> {
        val out = ArrayList<Chunk>()
        var rest = layout
        while (rest.isNotEmpty()) {
            val (prefix, std, suffix) = nextStdChunk(rest)
            if (prefix.isNotEmpty()) out += Lit(prefix)
            if (std == null) break
            out += std
            rest = suffix
        }
        return out
    }

    /** An error of [parse], with the message of Go's `time.ParseError`. */
    class ParseError(message: String) : Exception(message)

    /**
     * Go's `time.quote`, on a Go string of UTF-8 bytes (one char for each byte): each byte that is not printable ASCII
     * becomes `\xNN`.
     */
    private fun timeQuote(bytes: String): String {
        val sb = StringBuilder("\"")
        for (c in bytes) when {
            c.code >= 0x80 || c < ' ' -> sb.append("\\x%02x".format(c.code))
            c == '"' || c == '\\' -> sb.append('\\').append(c)
            else -> sb.append(c)
        }
        return sb.append('"').toString()
    }

    private fun isDigit(s: String, i: Int) = i < s.length && s[i] in '0'..'9'

    /** Go's `time.atoi`: an optional sign and decimal digits, or an error (null). */
    private fun atoi(s: String): Int? {
        val digits = if (s.startsWith('-') || s.startsWith('+')) s.substring(1) else s
        if (!digits.all { it in '0'..'9' } || digits.length > 18) return null
        val x = if (digits.isEmpty()) 0 else digits.toInt()
        return if (s.startsWith('-')) -x else x
    }

    /**
     * Parses [value] with the Go [layout], as Go's `time.Parse` does with UTC as the local zone.
     * Returns nanoseconds since the epoch. As in Go, the parser reads bytes: here each char of the work strings is one
     * byte of the arguments. The bytes of [value] need not be UTF-8.
     */
    fun parse(layout: String, value: Str): BigInteger {
        val alayout = String(layout.toByteArray(), Charsets.ISO_8859_1)
        val avalue = String(value.bytes(), Charsets.ISO_8859_1)
        fun error(layoutElem: String, valueElem: String): Nothing = throw ParseError(
            "parsing time ${timeQuote(avalue)} as ${timeQuote(alayout)}: cannot parse ${timeQuote(valueElem)} as ${timeQuote(layoutElem)}"
        )
        fun error(message: String): Nothing = throw ParseError("parsing time ${timeQuote(avalue)}$message")

        var lay = alayout
        var v = avalue
        var year = 0; var month = -1; var day = -1; var yday = -1
        var hour = 0; var min = 0; var sec = 0; var nsec = 0
        var amSet = false; var pmSet = false
        var utc = false
        var zoneOffset: Int? = null
        class Bad : Exception()
        fun bad(): Nothing = throw Bad()
        fun getnum(fixed: Boolean): Int {
            if (!isDigit(v, 0)) bad()
            if (!isDigit(v, 1)) {
                if (fixed) bad()
                return (v[0] - '0').also { v = v.substring(1) }
            }
            return ((v[0] - '0') * 10 + (v[1] - '0')).also { v = v.substring(2) }
        }
        fun getnum3(fixed: Boolean): Int {
            var i = 0
            while (i < 3 && isDigit(v, i)) i++
            if (i == 0 || (fixed && i != 3)) bad()
            return v.substring(0, i).toInt().also { v = v.substring(i) }
        }
        fun lookup(names: List<String>): Int {
            for ((i, name) in names.withIndex()) {
                if (v.length >= name.length && matchIgnoringAsciiCase(v.substring(0, name.length), name)) {
                    v = v.substring(name.length)
                    return i
                }
            }
            bad()
        }
        /** Go's `parseNanoseconds`: [n] bytes of [v], a separator and digits. Returns the nanoseconds or a range error. */
        fun nanoseconds(n: Int): Int {
            if (v[0] != '.' && v[0] != ',') bad()
            val digits = v.substring(1, minOf(n, 10))
            v = v.substring(n)
            var ns = atoi(digits) ?: bad()
            if (ns < 0) error(": fractional second out of range")
            repeat(10 - minOf(n, 10)) { ns *= 10 }
            return ns
        }

        while (true) {
            val (prefix, std, suffix) = nextStdChunk(lay)
            val (rest, skipped) = skip(v, prefix)
            if (!skipped) error(prefix, rest)
            v = rest
            if (std == null) {
                if (v.isNotEmpty()) error(": extra text: ${timeQuote(v)}")
                break
            }
            lay = suffix
            val hold = v
            var rangeError = ""
            try {
                when (std.code) {
                    "06" -> {
                        if (v.length < 2) bad()
                        val y = atoi(v.substring(0, 2)) ?: bad()
                        v = v.substring(2)
                        year = if (y >= 69) y + 1900 else y + 2000
                    }
                    "2006" -> {
                        if (v.length < 4 || !isDigit(v, 0)) bad()
                        year = atoi(v.substring(0, 4)).also { v = v.substring(4) } ?: bad()
                    }
                    "Jan" -> month = lookup(longMonths.map { it.substring(0, 3) }) + 1
                    "January" -> month = lookup(longMonths) + 1
                    "1", "01" -> {
                        month = getnum(std.code == "01")
                        if (month <= 0 || month > 12) rangeError = "month"
                    }
                    "Mon" -> lookup(longDays.map { it.substring(0, 3) })
                    "Monday" -> lookup(longDays)
                    "2", "_2", "02" -> {
                        if (std.code == "_2" && v.startsWith(' ')) v = v.substring(1)
                        day = getnum(std.code == "02")
                    }
                    "__2", "002" -> {
                        repeat(2) { if (std.code == "__2" && v.startsWith(' ')) v = v.substring(1) }
                        yday = getnum3(std.code == "002")
                    }
                    "15" -> {
                        hour = getnum(false)
                        if (hour >= 24) rangeError = "hour"
                    }
                    "3", "03" -> {
                        hour = getnum(std.code == "03")
                        if (hour > 12) rangeError = "hour"
                    }
                    "4", "04" -> {
                        min = getnum(std.code == "04")
                        if (min >= 60) rangeError = "minute"
                    }
                    "5", "05" -> {
                        sec = getnum(std.code == "05")
                        if (sec >= 60) rangeError = "second"
                        else if (v.length >= 2 && (v[0] == '.' || v[0] == ',') && isDigit(v, 1) &&
                            nextStdChunk(lay).second?.code?.startsWith("frac") != true
                        ) {
                            var n = 2
                            while (n < v.length && isDigit(v, n)) n++
                            nsec = nanoseconds(n)
                        }
                    }
                    "PM", "pm" -> {
                        if (v.length < 2) bad()
                        val p = v.substring(0, 2)
                        v = v.substring(2)
                        when (p) {
                            std.code -> pmSet = true
                            if (std.code == "PM") "AM" else "am" -> amSet = true
                            else -> bad()
                        }
                    }
                    "MST" -> {
                        if (v.startsWith("UTC")) {
                            utc = true
                            v = v.substring(3)
                        } else {
                            val n = timeZoneLength(v)
                            if (n == 0) bad()
                            v = v.substring(n)
                        }
                    }
                    "frac0" -> {
                        val n = 1 + std.digits
                        if (v.length < n) bad()
                        nsec = nanoseconds(n)
                    }
                    "frac9" -> if (v.length >= 2 && (v[0] == '.' || v[0] == ',') && isDigit(v, 1)) {
                        var i = 0
                        while (i + 1 < v.length && isDigit(v, i + 1)) i++
                        nsec = nanoseconds(1 + i)
                    }
                    else -> { // The numeric zones, for example "-07:00" and "Z07:00".
                        if (std.code.startsWith("Z") && v.startsWith('Z')) {
                            v = v.substring(1)
                            utc = true
                        } else {
                            // The offset has a sign, 2 digits of hours, and maybe minutes and seconds, with or without colons.
                            val length = std.code.length
                            val colons = std.code.contains(':')
                            if (v.length < length) bad()
                            if (colons && (v[3] != ':' || (length == 9 && v[6] != ':'))) bad()
                            val digits = if (colons) v.substring(1, length).replace(":", "") else v.substring(1, length)
                            val sign = v[0]
                            v = v.substring(length)
                            fun two(i: Int) = digits.padEnd(6, '0').substring(i, i + 2).takeIf { it.all { c -> c in '0'..'9' } }?.toInt()
                            val hr = two(0)
                            val mm = if (hr == null) 0 else two(2)
                            val ss = if (hr == null || mm == null) 0 else two(4)
                            if ((hr ?: 0) > 24) rangeError = "time zone offset hour"
                            if ((mm ?: 0) > 60) rangeError = "time zone offset minute"
                            if ((ss ?: 0) > 60) rangeError = "time zone offset second"
                            if (rangeError.isEmpty()) {
                                if (hr == null || mm == null || ss == null) bad()
                                zoneOffset = ((hr * 60 + mm) * 60 + ss) * when (sign) {
                                    '+' -> 1
                                    '-' -> -1
                                    else -> bad()
                                }
                            }
                        }
                    }
                }
            } catch (e: Bad) {
                if (rangeError.isEmpty()) error(layoutText(std), hold)
            }
            if (rangeError.isNotEmpty()) error(": $rangeError out of range")
        }
        if (pmSet && hour < 12) hour += 12 else if (amSet && hour == 12) hour = 0
        if (yday >= 0) {
            var d = 0
            var m = 0
            var y = yday
            if (java.time.Year.isLeap(year.toLong())) {
                if (y == 31 + 29) { m = 2; d = 29 } else if (y > 31 + 29) y--
            }
            if (y < 1 || y > 365) error(": day-of-year out of range")
            if (m == 0) {
                val date = LocalDate.ofYearDay(2001, y) // A year that is not a leap year.
                m = date.monthValue
                d = date.dayOfMonth
            }
            if (month >= 0 && month != m) error(": day-of-year does not match month")
            month = m
            if (day >= 0 && day != d) error(": day-of-year does not match day")
            day = d
        } else {
            if (month < 0) month = 1
            if (day < 0) day = 1
        }
        if (day < 1 || day > java.time.YearMonth.of(year, month).lengthOfMonth()) error(": day out of range")
        // A zone name, for example "EST" or "GMT+3", only names the zone: the time stays the time in UTC, as in Go.
        val offset = if (utc) 0 else zoneOffset ?: 0
        val local = LocalDateTime.of(LocalDate.of(year, month, day), java.time.LocalTime.of(hour, min, sec, nsec))
        val epochSec = local.toEpochSecond(ZoneOffset.UTC) - offset
        return BigInteger.valueOf(epochSec).multiply(BILLION).add(BigInteger.valueOf(nsec.toLong()))
    }

    /** The text of a std element in its layout, for an error message. A fraction has its separator and digits. */
    private fun layoutText(std: Std): String =
        if (std.code.startsWith("frac")) std.separator + (if (std.code == "frac0") "0" else "9").repeat(std.digits) else std.code

    /**
     * Go's `skip`: removes the literal [prefix] from [value]. A run of spaces matches a run of spaces.
     * Returns the rest of the value, and false if the value does not match. Then the rest starts where the match failed.
     */
    private fun skip(value: String, prefix: String): Pair<String, Boolean> {
        var v = value
        var p = prefix
        while (p.isNotEmpty()) {
            if (p[0] == ' ') {
                if (v.isNotEmpty() && v[0] != ' ') return v to false
                p = p.trimStart(' ')
                v = v.trimStart(' ')
                continue
            }
            if (v.isEmpty() || v[0] != p[0]) return v to false
            p = p.substring(1)
            v = v.substring(1)
        }
        return v to true
    }

    /** Go's `match`: the strings are equal, without regard to the case of ASCII letters. */
    private fun matchIgnoringAsciiCase(a: String, b: String): Boolean = a.length == b.length && a.indices.all { i ->
        a[i] == b[i] || ((a[i].code or 0x20) == (b[i].code or 0x20) && (a[i].code or 0x20) in 'a'.code..'z'.code)
    }

    /** Go's `parseTimeZone`: the length of a zone abbreviation at the start of [value], or 0. */
    private fun timeZoneLength(value: String): Int {
        if (value.length < 3) return 0
        if (value.startsWith("ChST") || value.startsWith("MeST")) return 4
        if (value.startsWith("GMT")) return 3 + signedOffsetLength(value.substring(3))
        if (value[0] == '+' || value[0] == '-') return signedOffsetLength(value)
        var upper = 0
        while (upper < 6 && upper < value.length && value[upper] in 'A'..'Z') upper++
        return when (upper) {
            5 -> if (value[4] == 'T') 5 else 0
            4 -> if (value[3] == 'T' || value.startsWith("WITA")) 4 else 0
            3 -> 3
            else -> 0
        }
    }

    /** Go's `parseSignedOffset`: the length of a sign and at most 23 hours, or 0. */
    private fun signedOffsetLength(value: String): Int {
        if (value.isEmpty() || (value[0] != '-' && value[0] != '+')) return 0
        var i = 1
        while (i < value.length && value[i] in '0'..'9') i++
        if (i == 1) return 0
        val hours = value.substring(1, i).toBigInteger()
        return if (hours > BigInteger.valueOf(23)) 0 else i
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
                    // As in Go's `appendNano`, a layout with more than 9 digits gives 9 digits.
                    "frac0" -> sb.append(c.separator).append("%09d".format(t.nano).take(c.digits))
                    "frac9" -> {
                        val f = "%09d".format(t.nano).take(c.digits).trimEnd('0')
                        if (f.isNotEmpty()) sb.append(c.separator).append(f)
                    }
                    "MST" -> sb.append(zoneAbbreviation(t))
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

    /** Go's `t.UnixNano()`: the Unix time of [t] in nanoseconds. */
    fun unixNano(t: Instant): BigInteger = BigInteger.valueOf(t.epochSecond).multiply(BILLION).add(BigInteger.valueOf(t.nano.toLong()))

    fun checkRange(ns: BigInteger): Num {
        if (ns < MIN_NS || ns > MAX_NS) throw BuiltinException("time outside of valid range")
        return Num(ns)
    }

    /**
     * The abbreviation of the zone of [t], as the time zone database of Go gives it. If the system has no file for the
     * zone, Java's name stands for it. If that name has characters that are not letters, the abbreviation is the offset,
     * for example `-03` or `+0530`.
     */
    private fun zoneAbbreviation(t: ZonedDateTime): String {
        val zone = t.zone
        if (zone == ZoneOffset.UTC) return "UTC"
        if (zone is ZoneOffset) return fixedZones.entries.first { it.value == zone }.key
        ZoneAbbreviations.of(zone.id, t.toEpochSecond(), t.offset.totalSeconds)?.let { return it }
        val letters = java.time.format.DateTimeFormatter.ofPattern("zzz", java.util.Locale.US).format(t)
        if (letters.all { it.isLetter() }) return letters
        val off = t.offset.totalSeconds
        return zoneOffset(off, if (off % 3600 == 0) "-07" else "-0700")
    }

    /**
     * The zone of a name, as Go's `time.LoadLocation` gives it. `Local` is the zone of the JVM.
     * Go rejects a name with `..` or a name that starts with a slash before it opens a file. The system call to open a
     * file with a NUL byte in its name fails with "invalid argument".
     */
    fun zone(name: String): ZoneId = when {
        name == "" || name == "UTC" -> ZoneOffset.UTC
        name == "Local" -> ZoneId.systemDefault()
        ".." in name || name.startsWith('/') || name.startsWith('\\') -> throw BuiltinException("time: invalid location name")
        '\u0000' in name -> throw BuiltinException("invalid argument")
        else -> fixedZones[name] ?: try { ZoneId.of(name) } catch (e: Exception) { throw BuiltinException("unknown time zone $name") }
    }

    /**
     * A timestamp operand (OPA's `tzTime`): `ns`, `[ns, tz]` or `[ns, tz, layout]`, for each time builtin. As in OPA,
     * an error names operand 1, also for the second operand of `time.diff`, and the checks come in OPA's order.
     */
    fun timeArg(v: Value): Triple<ZonedDateTime, Long, String?> {
        fun wrongType(): Nothing = throw typeError(1, v, "either number (ns) or [number (ns), string (tz)]")
        val nsV: Num
        var zone: ZoneId = ZoneOffset.UTC
        var layout: String? = null
        when (v) {
            is Num -> nsV = v
            is Arr -> {
                if (v.size == 0) wrongType()
                nsV = v[0] as? Num ?: throw typeError(1, v[0], "number")
                if (v.size > 1) zone = zone((v[1] as? Str)?.value ?: throw typeError(1, v[1], "string"))
                if (v.size > 2) layout = (v[2] as? Str)?.value ?: throw typeError(1, v[2], "string")
            }
            else -> wrongType()
        }
        // OPA reads the timestamp as an exact int64, so a number with a fraction is "too big" too.
        val ns = nsV.toBigIntegerOrNull()
        if (ns == null || ns < MIN_NS || ns > MAX_NS) throw BuiltinException("timestamp too big")
        val l = ns.toLong()
        val inst = Instant.ofEpochSecond(Math.floorDiv(l, 1_000_000_000L), Math.floorMod(l, 1_000_000_000L))
        return Triple(ZonedDateTime.ofInstant(inst, zone), l, layout)
    }

    /**
     * Go's `t.AddDate(years, months, days)`, in Unix nanoseconds. Go's `time.Date` uses `int` arithmetic of 64 bits,
     * which wraps around on overflow. Thus a very large operand can give a time in the valid range, as in OPA.
     */
    fun addDate(t: ZonedDateTime, years: Long, months: Long, days: Long): Num {
        // Go's `norm`: the month overflows into the year.
        var year = t.year + years
        var month = t.monthValue + months - 1
        if (month < 0) { val n = (-month - 1) / 12 + 1; year -= n; month += n * 12 }
        if (month >= 12) { val n = month / 12; year += n; month -= n * 12 }
        val local = absoluteDays(year, month.toInt() + 1, t.dayOfMonth + days) * 86400 + t.toLocalTime().toSecondOfDay() + ABSOLUTE_TO_UNIX
        // Go finds the offset of the zone at the local time, and then at the UTC time that this offset gives.
        fun offsetAt(unix: Long) =
            t.zone.rules.getOffset(Instant.ofEpochSecond(unix.coerceIn(Instant.MIN.epochSecond, Instant.MAX.epochSecond))).totalSeconds
        val unix = local - offsetAt(local - offsetAt(local))
        return checkRange(BigInteger.valueOf(unix).multiply(BILLION).add(BigInteger.valueOf(t.nano.toLong())))
    }

    /** Go's `dateToAbsDays`: the days since the absolute epoch of Go, in unsigned arithmetic of 64 bits that wraps around. */
    private fun absoluteDays(year: Long, month: Int, day: Long): Long {
        val janFeb = if (month < 3) 1 else 0
        val y = year - janFeb + ABSOLUTE_YEARS
        val yearDay = (979 * (month + 12 * janFeb) - 2919) shr 5
        val centuryDays = java.lang.Long.divideUnsigned(146097 * java.lang.Long.divideUnsigned(y, 100), 4)
        val cyear = java.lang.Long.remainderUnsigned(y, 100)
        return centuryDays + (1461 * cyear / 4 + yearDay) + day - 1
    }

    /** The units `µs` (with U+00B5) and `μs` (with U+03BC), with one char for each UTF-8 byte, as [parseDuration] reads them. */
    private val MICRO_SIGN_US = String("\u00b5s".toByteArray(), Charsets.ISO_8859_1)
    private val GREEK_MU_US = String("\u03bcs".toByteArray(), Charsets.ISO_8859_1)

    /** The constants of Go's `time` package: the years from the absolute epoch, and the seconds from the absolute epoch to Unix time. */
    private const val ABSOLUTE_YEARS = 292277022400L
    private const val ABSOLUTE_TO_UNIX = -(106751990353932L + 306) * 86400 - 719162L * 86400

    /**
     * Like Go's `time.ParseDuration`, with the added units d, w and y. As in Go, the parser reads bytes: here each char
     * of the work strings is one byte of [duration].
     */
    fun parseDuration(duration: Str): BigInteger {
        val s0 = String(duration.bytes(), Charsets.ISO_8859_1)
        // OPA reads a duration with the units d, w or y with its own parser, and gives one message for each error.
        // Go's `time.ParseDuration` reads the other durations, and its messages quote with `time.quote`.
        val extended = s0.isEmpty() || s0.any { it in "dwy" }
        fun fail(goMessage: String): Nothing =
            throw BuiltinException(if (extended) "time: invalid duration ${GoStrconv.quote(duration.bytes())}" else goMessage)
        val invalid = "time: invalid duration ${timeQuote(s0)}"
        var s = s0
        if (s.isEmpty()) fail(invalid)
        var neg = false
        if (s[0] == '-' || s[0] == '+') { neg = s[0] == '-'; s = s.substring(1) }
        if (s == "0") return BigInteger.ZERO
        if (s.isEmpty()) fail(invalid)
        var total = BigDecimal.ZERO
        while (s.isNotEmpty()) {
            var i = 0
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            val numStr = s.substring(0, i)
            if (numStr.isEmpty() || numStr == ".") fail(invalid)
            s = s.substring(i)
            var j = 0
            while (j < s.length && !(s[j].isDigit() || s[j] == '.')) j++
            val unit = s.substring(0, j)
            s = s.substring(j)
            val mult: Long = when (unit) {
                "ns" -> 1L; "us", MICRO_SIGN_US, GREEK_MU_US -> 1_000L; "ms" -> 1_000_000L; "s" -> 1_000_000_000L
                "m" -> 60_000_000_000L; "h" -> 3_600_000_000_000L; "d" -> 86_400_000_000_000L
                "w" -> 604_800_000_000_000L; "y" -> 31_536_000_000_000_000L
                "" -> fail("time: missing unit in duration ${timeQuote(s0)}")
                else -> fail("time: unknown unit ${timeQuote(unit)} in duration ${timeQuote(s0)}")
            }
            total = total.add(BigDecimal(numStr).multiply(BigDecimal(mult)))
        }
        var r = total.setScale(0, java.math.RoundingMode.DOWN).toBigInteger()
        if (neg) r = r.negate()
        if (r > MAX_NS || r < MIN_NS) fail(invalid)
        return r
    }
}
