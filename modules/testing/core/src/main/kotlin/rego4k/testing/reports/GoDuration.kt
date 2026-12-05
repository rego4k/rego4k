package rego4k.testing.reports

import kotlin.time.Duration
import kotlin.time.toKotlinDuration

/**
 * The text of a duration, as Go's `time.Duration.String` gives it: `0s`, `500ns`, `858.843µs`, `1.438225ms`, `2.5s`,
 * `1m0.5s` or `1h2m3s`. The fraction has no zeros at its end.
 */
object GoDuration {
    /** Formats a [java.time.Duration] as Go's `time.Duration.String`, for Java callers. */
    @JvmStatic
    fun text(duration: java.time.Duration): String = text(duration.toKotlinDuration())

    fun text(duration: Duration): String {
        val nanos = duration.inWholeNanoseconds
        if (nanos == 0L) return "0s"
        val sign = if (nanos < 0) "-" else ""
        val u = Math.abs(nanos)
        return sign + when {
            u < 1_000L -> "${u}ns"
            u < 1_000_000L -> fraction(u, 3) + "µs"
            u < 1_000_000_000L -> fraction(u, 6) + "ms"
            else -> {
                val seconds = fraction(u % 60_000_000_000L, 9) + "s"
                val minutes = u / 60_000_000_000L
                when {
                    minutes == 0L -> seconds
                    minutes < 60 -> "${minutes}m$seconds"
                    else -> "${minutes / 60}h${minutes % 60}m$seconds"
                }
            }
        }
    }

    /** [v] divided by 10 to the power [digits], with the digits of the fraction and no zeros at the end of the fraction. */
    private fun fraction(v: Long, digits: Int): String {
        val scale = (1..digits).fold(1L) { s, _ -> s * 10 }
        val fraction = (v % scale).toString().padStart(digits, '0').trimEnd('0')
        return (v / scale).toString() + if (fraction.isEmpty()) "" else ".$fraction"
    }
}
