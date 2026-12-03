package rego4k.stdlib.go.time

import java.math.BigInteger
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import rego4k.stdlib.go.zoneinfo.TimeZones
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

// Go's `time.Parse`: a time from a text and a layout.

/** An error of [parseTime], with the message of Go's `time.ParseError`. */
@Rego4kVolatile class ParseError(message: String) : Exception(message)

/**
 * Go's `time.quote`, on a Go string of UTF-8 bytes (one char for each byte): each byte that is not printable ASCII
 * becomes `\xNN`.
 */
@Rego4kVolatile fun timeQuote(bytes: String): String {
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
 * Parses [value] with the Go [layout], as Go's `time.Parse` does. The [zones] give the offset of a zone abbreviation.
 * Returns nanoseconds since the epoch. As in Go, the parser reads bytes: here each char of the work strings is one
 * byte of the arguments. The bytes of [layout] and [value] need not be UTF-8.
 */
@Rego4kVolatile fun parseTime(layout: Str, value: Str, zones: TimeZones): BigInteger {
    val alayout = String(layout.bytes(), Charsets.ISO_8859_1)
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
    var zoneName: String? = null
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
                        zoneName = v.substring(0, n)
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
    // As in Go, UTC comes first, then a numeric offset, then a zone abbreviation, for example "EST" or "GMT+3".
    val local = LocalDateTime.of(LocalDate.of(year, month, day), java.time.LocalTime.of(hour, min, sec, nsec)).toEpochSecond(ZoneOffset.UTC)
    val offset = if (utc) 0 else zoneOffset ?: zoneName?.let { zones.abbreviationOffset(it, local) } ?: 0
    val epochSec = local - offset
    return BigInteger.valueOf(epochSec).multiply(BILLION).add(BigInteger.valueOf(nsec.toLong()))
}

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
