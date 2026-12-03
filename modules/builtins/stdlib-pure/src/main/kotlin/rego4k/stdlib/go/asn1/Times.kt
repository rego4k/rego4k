package rego4k.stdlib.go.asn1

import java.time.YearMonth
import rego4k.optins.Rego4kVolatile

// The ASN.1 times as the RFC 3339 text of Go's `time.Time` in JSON. Go parses a time with a layout, and then requires
// that the time in the same layout is the original text. Thus the patterns accept only the text of that layout.

private val utcTimePattern = Regex("(\\d{2})(\\d{2})(\\d{2})(\\d{2})(\\d{2})(\\d{2})?(Z|[+-]\\d{4})")
private val generalizedTimePattern = Regex("(\\d{4})(\\d{2})(\\d{2})(\\d{2})(\\d{2})(\\d{2})(?:\\.(\\d{0,8}[1-9]))?(Z|[+-]\\d{4})")

/**
 * The content of a UTCTime (layout `060102150405Z0700`, or `0601021504Z0700` without seconds), or null if it is not valid.
 * A year below 50 is in the 21st century. encoding/asn1 and cryptobyte have the same rules.
 */
@Rego4kVolatile fun utcTime(content: ByteArray): String? {
    val m = utcTimePattern.matchEntire(String(content, Charsets.ISO_8859_1)) ?: return null
    val (yy, month, day, hour, minute, second, zone) = m.destructured
    val year = yy.toInt().let { if (it < 50) 2000 + it else 1900 + it }
    return rfc3339(year, month, day, hour, minute, second.ifEmpty { "00" }, "", zone)
}

/**
 * The content of a GeneralizedTime, or null if it is not valid. encoding/asn1 has the layout `20060102150405.999999999Z0700`.
 * cryptobyte has the layout `20060102150405Z0700`, so it does not accept a [fraction] of a second.
 */
@Rego4kVolatile fun generalizedTime(content: ByteArray, fraction: Boolean): String? {
    val m = generalizedTimePattern.matchEntire(String(content, Charsets.ISO_8859_1)) ?: return null
    val (year, month, day, hour, minute, second, digits, zone) = m.destructured
    if (digits.isNotEmpty() && !fraction) return null
    return rfc3339(year.toInt(), month, day, hour, minute, second, digits, zone)
}

private fun rfc3339(year: Int, month: String, day: String, hour: String, minute: String, second: String, fraction: String, zone: String): String? {
    if (month.toInt() !in 1..12 || day.toInt() !in 1..YearMonth.of(year, month.toInt()).lengthOfMonth()) return null
    if (hour.toInt() > 23 || minute.toInt() > 59 || second.toInt() > 59) return null
    val offset = if (zone == "Z") "Z" else {
        // Go writes an offset of zero as Z, so the text "+0000" is not the layout of its time.
        if (zone.substring(1).toInt() == 0 || zone.substring(1, 3).toInt() > 23 || zone.substring(3).toInt() > 59) return null
        "${zone.substring(0, 3)}:${zone.substring(3)}"
    }
    return "%04d-%s-%sT%s:%s:%s%s%s".format(year, month, day, hour, minute, second, if (fraction.isEmpty()) "" else ".$fraction", offset)
}
