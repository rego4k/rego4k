package rego4k.provided.go.zoneinfo

import java.nio.ByteBuffer
import rego4k.optins.Rego4kVolatile

/**
 * A zone of a TZif file, as Go's `LoadLocationFromTZData` reads it: its local time types ([zones]), its [transitions],
 * and the names of the TZ string after the last transition ([extend]). Java gives the offsets of a time. This class
 * gives the abbreviations, which Java does not have.
 */
@Rego4kVolatile class Tzif(val zones: List<Zone>, private val transitions: List<Transition>, private val extend: Extend?) {
    class Zone(val offset: Int, val isDst: Boolean, val name: String)
    class Transition(val at: Long, val zone: Int)
    class Extend(val stdName: String, val stdOffset: Int, val dstName: String?, val dstOffset: Int)

    /**
     * The abbreviation at the Unix time [second], as Go's `Location.lookup` gives it. After the last transition, Go
     * computes the rule of the TZ string. Java computes the same rule, so the name is the name of the TZ string whose
     * offset is the [offset] that Java gives.
     */
    fun abbreviation(second: Long, offset: Int): String {
        if (transitions.isEmpty() || second < transitions[0].at) return zones[firstZone()].name
        val last = transitions.indexOfLast { it.at <= second }
        if (last == transitions.size - 1 && extend != null) {
            return if (extend.dstName != null && offset == extend.dstOffset && offset != extend.stdOffset) extend.dstName else extend.stdName
        }
        return zones[transitions[last].zone].name
    }

    /** Go's `lookupFirstZone`: the zone of the time before the first transition. */
    private fun firstZone(): Int {
        if (transitions.none { it.zone == 0 }) return 0
        if (transitions.isNotEmpty() && zones[transitions[0].zone].isDst) {
            (transitions[0].zone - 1 downTo 0).firstOrNull { !zones[it].isDst }?.let { return it }
        }
        return zones.indexOfFirst { !it.isDst }.takeIf { it >= 0 } ?: 0
    }

    companion object {
        /** Go's `LoadLocationFromTZData`, without the location. Null if the data is malformed (Go's `errBadData`). */
        fun parse(bytes: ByteArray): Tzif? {
            val data = ByteBuffer.wrap(bytes)
            fun read(n: Long): ByteBuffer? {
                if (n > data.remaining()) return null
                return data.slice(data.position(), n.toInt()).also { data.position(data.position() + n.toInt()) }
            }
            fun counts(): Counts? {
                val values = LongArray(6) { read(4)?.int?.toUInt()?.toLong() ?: return null }
                return Counts(values[0], values[1], values[2], values[3], values[4], values[5])
            }
            if (read(4)?.let { String(ByteArray(4).also(it::get), Charsets.ISO_8859_1) } != "TZif") return null
            val version = when (read(16)?.get(0)?.toInt()?.toChar() ?: return null) {
                '\u0000' -> 1
                '2' -> 2
                '3' -> 3
                else -> return null
            }
            var n = counts() ?: return null
            val wide = version > 1
            if (wide) {
                read(n.size(4) + 4 + 16) ?: return null // The data with 32-bit times, and the second header.
                n = counts() ?: return null
            }
            val timeSize = if (wide) 8 else 4
            val times = read(n.times * timeSize) ?: return null
            val indices = read(n.times) ?: return null
            val zoneData = read(n.zones * 6) ?: return null
            val abbreviations = read(n.chars)?.let { ByteArray(it.remaining()).also(it::get) } ?: return null
            read(n.leaps * (timeSize + 4) + n.isStd + n.isUtc) ?: return null
            val rest = String(ByteArray(data.remaining()).also(data::get), Charsets.ISO_8859_1)
            val tz = if (rest.length > 2 && rest.first() == '\n' && rest.last() == '\n') rest.substring(1, rest.length - 1) else ""
            if (n.zones == 0L) return null
            val zones = List(n.zones.toInt()) {
                val offset = zoneData.int
                val isDst = zoneData.get().toInt() != 0
                val index = zoneData.get().toUByte().toInt()
                if (index >= abbreviations.size) return null
                val end = (index until abbreviations.size).firstOrNull { abbreviations[it].toInt() == 0 } ?: abbreviations.size
                Zone(offset, isDst, String(abbreviations, index, end - index, Charsets.ISO_8859_1))
            }
            val transitions = List(n.times.toInt()) {
                val at = if (wide) times.long else times.int.toLong()
                val zone = indices.get().toUByte().toInt()
                if (zone >= zones.size) return null
                Transition(at, zone)
            }
            return Tzif(zones, transitions, extend(tz))
        }

        /** The numbers of the items of each kind in a TZif header. */
        private class Counts(val isUtc: Long, val isStd: Long, val leaps: Long, val times: Long, val zones: Long, val chars: Long) {
            /** The size of the data after the header, with times of [timeSize] bytes. */
            fun size(timeSize: Int): Long = times * (timeSize + 1) + zones * 6 + chars + leaps * (timeSize + 4) + isStd + isUtc
        }

        /** The names and the offsets of a POSIX TZ string, for example `EST5EDT,M3.2.0,M11.1.0` or `<-03>3`. */
        private fun extend(tz: String): Extend? {
            var i = 0
            fun name(): String? {
                if (i < tz.length && tz[i] == '<') {
                    val end = tz.indexOf('>', i)
                    if (end < 0) return null
                    return tz.substring(i + 1, end).also { i = end + 1 }
                }
                val start = i
                while (i < tz.length && tz[i].isLetter()) i++
                return if (i - start >= 3) tz.substring(start, i) else null
            }
            fun offset(): Int? {
                val sign = if (i < tz.length && tz[i] in "+-") (if (tz[i++] == '-') -1 else 1) else 1
                val parts = Regex("""\d{1,3}(:\d{1,2}){0,2}""").find(tz, i)?.takeIf { it.range.first == i } ?: return null
                i = parts.range.last + 1
                val (h, m, s) = (parts.value.split(':').map { it.toInt() } + listOf(0, 0)).take(3)
                return -sign * (h * 3600 + m * 60 + s) // POSIX gives the time to add to the local time to get UTC.
            }
            val stdName = name() ?: return null
            val stdOffset = offset() ?: return null
            if (i >= tz.length || tz[i] == ',') return Extend(stdName, stdOffset, null, stdOffset)
            val dstName = name() ?: return null
            val dstOffset = if (i < tz.length && tz[i] != ',') offset() ?: return null else stdOffset + 3600
            return Extend(stdName, stdOffset, dstName, dstOffset)
        }
    }
}
