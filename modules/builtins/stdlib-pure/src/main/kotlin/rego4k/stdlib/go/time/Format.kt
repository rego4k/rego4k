package rego4k.stdlib.go.time

import java.time.ZoneOffset
import java.time.ZonedDateTime
import rego4k.stdlib.go.zoneinfo.TimeZones
import rego4k.optins.Rego4kVolatile

// Go's `Time.Format`: the text of a time in a layout.

/** Go's `Time.Format` of [t] with the [layout]. The [zones] give the abbreviation of a zone. */
@Rego4kVolatile fun formatTime(t: ZonedDateTime, layout: String, zones: TimeZones): String {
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
                "MST" -> sb.append(zoneAbbreviation(t, zones))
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

/**
 * The abbreviation of the zone of [t], as Go's `Time.Format` gives it. If the [zones] give no abbreviation with
 * letters, the abbreviation is the offset, for example `-03` or `+0530`.
 */
private fun zoneAbbreviation(t: ZonedDateTime, zones: TimeZones): String {
    if (t.zone == ZoneOffset.UTC) return "UTC"
    zones.abbreviation(t)?.let { return it }
    val off = t.offset.totalSeconds
    return zoneOffset(off, if (off % 3600 == 0) "-07" else "-0700")
}
