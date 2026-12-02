package rego4k.impure.go.zoneinfo

import java.io.DataInputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The zone abbreviations of Go's time zone database, for the layout element `MST` of Go's `time.Format`.
 *
 * Java's time zone data has no abbreviations. Java takes its names from CLDR, and they are not the names of Go:
 * `America/Sao_Paulo` is `BRT` in Java and `-03` in Go. Thus this object reads the TZif file of a zone from the
 * directories where Go's `time.LoadLocation` looks first, for example `/usr/share/zoneinfo`. If no directory has the
 * file, the abbreviation is null. (Go then uses the database that OPA has in its binary.)
 */
internal object ZoneAbbreviations {
    private val directories = listOfNotNull(System.getenv("ZONEINFO"), "/usr/share/zoneinfo", "/usr/share/lib/zoneinfo", "/usr/lib/locale/TZ", "/etc/zoneinfo")

    /** A zone of a TZif file: its local time types, its transitions, and the names of the TZ string after the last transition. */
    private class Zone(val types: List<Type>, val transitions: List<Transition>, val extend: Extend?)
    private class Type(val isDst: Boolean, val abbreviation: String)
    private class Transition(val at: Long, val type: Int)
    private class Extend(val stdName: String, val stdOffset: Int, val dstName: String?, val dstOffset: Int)

    private val zones = ConcurrentHashMap<String, Zone?>()

    /**
     * The abbreviation of the zone [name] at the Unix time [second], as Go's `Location.lookup` gives it, or null.
     * After the last transition, Go computes the rule of the TZ string. Java computes the same rule, so the name is the
     * name of the TZ string whose offset is the [offset] that Java gives.
     */
    fun of(name: String, second: Long, offset: Int): String? {
        val zone = zones.computeIfAbsent(name) { read(it) } ?: return null
        val transitions = zone.transitions
        if (transitions.isEmpty() || second < transitions[0].at) return zone.types[firstType(zone)].abbreviation
        val last = transitions.indexOfLast { it.at <= second }
        val extend = zone.extend
        if (last == transitions.size - 1 && extend != null) {
            return if (extend.dstName != null && offset == extend.dstOffset && offset != extend.stdOffset) extend.dstName else extend.stdName
        }
        return zone.types[transitions[last].type].abbreviation
    }

    /** Go's `lookupFirstZone`: the type of the time before the first transition. */
    private fun firstType(zone: Zone): Int {
        val types = zone.types
        val transitions = zone.transitions
        if (transitions.none { it.type == 0 }) return 0
        if (transitions.isNotEmpty() && types[transitions[0].type].isDst) {
            (transitions[0].type - 1 downTo 0).firstOrNull { !types[it].isDst }?.let { return it }
        }
        return types.indexOfFirst { !it.isDst }.takeIf { it >= 0 } ?: 0
    }

    private fun read(name: String): Zone? {
        val file = directories.map { File(it, name) }.firstOrNull { it.isFile } ?: return null
        return try { parse(file.readBytes()) } catch (e: java.io.IOException) { null }
    }

    /** The header of a TZif file: the version, and the numbers of the items of each kind. */
    private class Header(val version: Int, val isUtc: Int, val isStd: Int, val leaps: Int, val times: Int, val types: Int, val chars: Int) {
        /** The size of the data after the header, with times of [timeSize] bytes. */
        fun dataSize(timeSize: Int): Long = times * (timeSize + 1L) + types * 6L + chars + leaps * (timeSize + 4L) + isStd + isUtc
    }

    /** Go's `LoadLocationFromTZData`. A file of version 2 or later has a second part with 64-bit times, and a TZ string. */
    private fun parse(bytes: ByteArray): Zone? {
        val input = DataInputStream(bytes.inputStream())
        fun header(): Header? {
            val magic = ByteArray(4).also { input.readFully(it) }
            if (String(magic, Charsets.US_ASCII) != "TZif") return null
            val version = input.readUnsignedByte()
            input.skipNBytes(15)
            return Header(version, input.readInt(), input.readInt(), input.readInt(), input.readInt(), input.readInt(), input.readInt())
        }
        var h = header() ?: return null
        val wide = h.version >= '2'.code
        if (wide) {
            input.skipNBytes(h.dataSize(4)) // The first part, with 32-bit times.
            h = header() ?: return null
        }
        val at = LongArray(h.times) { if (wide) input.readLong() else input.readInt().toLong() }
        val indices = IntArray(h.times) { input.readUnsignedByte() }
        // Each type has a UTC offset (Java gives the offsets), isdst and the index of its name.
        val rawTypes = List(h.types) { input.skipNBytes(4); (input.readUnsignedByte() != 0) to input.readUnsignedByte() }
        val abbreviations = ByteArray(h.chars).also { input.readFully(it) }
        input.skipNBytes(h.leaps * (if (wide) 12L else 8L) + h.isStd + h.isUtc)
        val types = rawTypes.map { (isDst, index) ->
            val end = (index until h.chars).firstOrNull { abbreviations[it].toInt() == 0 } ?: h.chars
            Type(isDst, String(abbreviations, index, end - index, Charsets.US_ASCII))
        }
        val footer = if (wide) String(input.readAllBytes(), Charsets.US_ASCII).trim() else ""
        return Zone(types, at.indices.map { Transition(at[it], indices[it]) }, extend(footer))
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
