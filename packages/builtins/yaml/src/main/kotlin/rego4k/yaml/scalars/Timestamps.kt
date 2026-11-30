package rego4k.yaml.scalars

import rego4k.yaml.golang.GoValue
import java.time.YearMonth

/**
 * The timestamp that [text] gives, as go-yaml parses it with Go's `time.Parse` and these layouts:
 * - `2006-1-2T15:4:5.999999999Z07:00`, also with a lower-case `t`,
 * - `2006-1-2 15:4:5.999999999`, in UTC,
 * - `2006-1-2`, in UTC.
 *
 * Month, day, hour, minute and second have one or two digits. The fraction of the second is optional, and it can
 * start with `.` or `,`. Returns null if [text] is not a timestamp.
 */
fun parseTimestamp(text: String): GoValue.Time? {
    if (text.length < 5 || text.take(4).any { it !in '0'..'9' } || text[4] != '-') return null
    return listOf('T', 't', ' ', null).firstNotNullOfOrNull { TimestampReader(text).read(it) }
}

/** Reads one layout of a timestamp. Each function returns null if the text does not fit. */
private class TimestampReader(val text: String) {
    var i = 4

    /** The layout with the [separator] of date and time, or only the date if [separator] is null. */
    fun read(separator: Char?): GoValue.Time? {
        val year = text.substring(0, 4).toInt()
        val month = field('-')?.takeIf { it in 1..12 } ?: return null
        val day = field('-')?.takeIf { it in 1..YearMonth.of(year, month).lengthOfMonth() } ?: return null
        val date = "%04d-%02d-%02dT".format(year, month, day)
        if (separator == null) return if (i == text.length) GoValue.Time(date + "00:00:00Z") else null
        val hour = field(separator)?.takeIf { it < 24 } ?: return null
        val minute = field(':')?.takeIf { it < 60 } ?: return null
        val second = field(':')?.takeIf { it < 60 } ?: return null
        val fraction = fraction()
        val zone = (if (separator == ' ') "Z" else zone()) ?: return null
        return if (i == text.length) GoValue.Time(date + "%02d:%02d:%02d".format(hour, minute, second) + fraction + zone) else null
    }

    /** The [separator], then one or two digits, as Go's `getnum` reads them. */
    fun field(separator: Char): Int? {
        if (i >= text.length || text[i] != separator || !digitAt(i + 1)) return null
        val start = i + 1
        i = if (digitAt(start + 1)) start + 2 else start + 1
        return text.substring(start, i).toInt()
    }

    /**
     * The fraction of the second in the form of `time.RFC3339Nano`: `.` and the digits without trailing zeros.
     * Go reads all the digits, but uses only the first nine.
     */
    fun fraction(): String {
        if (i >= text.length || text[i] !in ".," || !digitAt(i + 1)) return ""
        val start = i + 1
        i = start
        while (digitAt(i)) i++
        val digits = text.substring(start, minOf(i, start + 9)).trimEnd('0')
        return if (digits.isEmpty()) "" else ".$digits"
    }

    /** `Z`, or a sign, two digits of hours, `:` and two digits of minutes. A zero offset becomes `Z`. */
    fun zone(): String? {
        if (i < text.length && text[i] == 'Z') return "Z".also { i++ }
        if (i + 6 > text.length || text[i] !in "+-" || text[i + 3] != ':' || !listOf(1, 2, 4, 5).all { digitAt(i + it) }) return null
        val zone = text.substring(i, i + 6)
        if (zone.substring(1, 3).toInt() > 24 || zone.substring(4, 6).toInt() > 60) return null
        i += 6
        return if (zone.substring(1) == "00:00") "Z" else zone
    }

    private fun digitAt(index: Int) = index < text.length && text[index] in '0'..'9'
}
