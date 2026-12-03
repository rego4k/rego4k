package rego4k.stdlib.go.time

import rego4k.optins.Rego4kVolatile

// The layouts of Go's `time` package ("2006-01-02T15:04:05Z07:00"): their names and their parts.

/** The layout names that OPA accepts (`acceptedTimeFormats`). OPA does not know other names of Go, for example `Kitchen`. */
@Rego4kVolatile val namedLayouts = mapOf(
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

@Rego4kVolatile val longMonths = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
@Rego4kVolatile val longDays = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")

/** A part of a layout: literal text, or a std element such as "2006" (Go's `nextStdChunk`). */
@Rego4kVolatile sealed interface Chunk
@Rego4kVolatile data class Lit(val s: String) : Chunk
@Rego4kVolatile data class Std(val code: String, val digits: Int = 0, val separator: Char = '.') : Chunk // digits and separator for fractional seconds

private val numericZones = listOf("-070000", "-07:00:00", "-0700", "-07:00", "-07", "Z070000", "Z07:00:00", "Z0700", "Z07:00", "Z07")

/** Go's `nextStdChunk`: the literal prefix, the first std element (or null) and the rest of the layout. */
@Rego4kVolatile fun nextStdChunk(layout: String): Triple<String, Std?, String> {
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

@Rego4kVolatile fun chunks(layout: String): List<Chunk> {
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

/** The text of a std element in its layout, for an error message. A fraction has its separator and digits. */
@Rego4kVolatile fun layoutText(std: Std): String =
    if (std.code.startsWith("frac")) std.separator + (if (std.code == "frac0") "0" else "9").repeat(std.digits) else std.code
