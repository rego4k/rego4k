package rego4k.stdlib.go.time

import java.math.BigInteger
import java.time.Instant
import java.time.ZonedDateTime
import rego4k.values.Num
import rego4k.optins.Rego4kVolatile

// Go's `Time.AddDate`, with the date arithmetic of Go's `time` package.

/**
 * Go's `t.AddDate(years, months, days)`, in Unix nanoseconds. Go's `time.Date` uses `int` arithmetic of 64 bits,
 * which wraps around on overflow. Thus a very large operand can give a time in the valid range, as in OPA.
 */
@Rego4kVolatile fun addDate(t: ZonedDateTime, years: Long, months: Long, days: Long): Num {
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

/** The constants of Go's `time` package: the years from the absolute epoch, and the seconds from the absolute epoch to Unix time. */
private const val ABSOLUTE_YEARS = 292277022400L
private const val ABSOLUTE_TO_UNIX = -(106751990353932L + 306) * 86400 - 719162L * 86400
