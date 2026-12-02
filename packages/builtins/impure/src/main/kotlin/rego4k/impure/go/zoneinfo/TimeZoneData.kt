package rego4k.impure.go.zoneinfo

import rego4k.builtins.BuiltinException
import rego4k.stdlib.go.zoneinfo.TimeZones
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The zones of the time zone data, `Local` (the zone of the JVM) and the zone abbreviations. The rules of the zones
 * come from the JVM, and the abbreviations come from the files of the host (see [ZoneAbbreviations]).
 */
internal object TimeZoneData : TimeZones {
    /** The zones of Go's time zone database that have a fixed offset and their own abbreviation. Java does not know them. */
    private val fixedZones = mapOf("EST" to ZoneOffset.ofHours(-5), "MST" to ZoneOffset.ofHours(-7), "HST" to ZoneOffset.ofHours(-10))

    /** Go rejects a name with `..` or a name that starts with a slash before it opens a file. The system call to open a file with a NUL byte in its name fails with "invalid argument". */
    override fun load(name: String): ZoneId = when {
        name == "" || name == "UTC" -> ZoneOffset.UTC
        name == "Local" -> ZoneId.systemDefault()
        ".." in name || name.startsWith('/') || name.startsWith('\\') -> throw BuiltinException("time: invalid location name")
        '\u0000' in name -> throw BuiltinException("invalid argument")
        else -> fixedZones[name] ?: try { ZoneId.of(name) } catch (e: Exception) { throw BuiltinException("unknown time zone $name") }
    }

    /**
     * rego4k uses UTC as the local zone of Go's `time.Parse`. UTC has no abbreviation other than `UTC`. Thus Go makes
     * a zone with the abbreviation and the offset 0.
     */
    override fun abbreviationOffset(abbreviation: String): Int = 0

    /**
     * The abbreviation in the time zone database of Go. If the system has no file for the zone, Java's name stands for
     * it, if that name has only letters.
     */
    override fun abbreviation(time: ZonedDateTime): String? {
        val zone = time.zone
        if (zone is ZoneOffset) return fixedZones.entries.first { it.value == zone }.key
        ZoneAbbreviations.of(zone.id, time.toEpochSecond(), time.offset.totalSeconds)?.let { return it }
        val letters = DateTimeFormatter.ofPattern("zzz", Locale.US).format(time)
        return letters.takeIf { name -> name.all { it.isLetter() } }
    }
}
