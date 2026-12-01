package rego4k.stdlib.go.asn1

import java.time.YearMonth

// The ASN.1 times as the RFC 3339 text of Go's `time.Time` in JSON. Go parses a time with a layout, and then requires
// that the time in the same layout is the original text. Thus the patterns accept only the text of that layout.

private val utcTimePattern = Regex("(\\d{2})(\\d{2})(\\d{2})(\\d{2})(\\d{2})(\\d{2})?(Z|[+-]\\d{4})")
private val generalizedTimePattern = Regex("(\\d{4})(\\d{2})(\\d{2})(\\d{2})(\\d{2})(\\d{2})(?:\\.(\\d{0,8}[1-9]))?(Z|[+-]\\d{4})")

/**
 * The content of a UTCTime (layout `060102150405Z0700`), or null if it is not valid. A year below 50 is in the 21st century.
 * encoding/asn1 also accepts a time without seconds ([secondsOptional]), cryptobyte does not.
 */
internal fun utcTime(content: ByteArray, secondsOptional: Boolean): String? {
    val m = utcTimePattern.matchEntire(String(content, Charsets.ISO_8859_1)) ?: return null
    val (yy, month, day, hour, minute, second, zone) = m.destructured
    if (second.isEmpty() && !secondsOptional) return null
    val year = yy.toInt().let { if (it < 50) 2000 + it else 1900 + it }
    return rfc3339(year, month, day, hour, minute, second.ifEmpty { "00" }, "", zone)
}

/** The content of a GeneralizedTime (layout `20060102150405.999999999Z0700`), or null if it is not valid. */
internal fun generalizedTime(content: ByteArray): String? {
    val m = generalizedTimePattern.matchEntire(String(content, Charsets.ISO_8859_1)) ?: return null
    val (year, month, day, hour, minute, second, fraction, zone) = m.destructured
    return rfc3339(year.toInt(), month, day, hour, minute, second, fraction, zone)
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
