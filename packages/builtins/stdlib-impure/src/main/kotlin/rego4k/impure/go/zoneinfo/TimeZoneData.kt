package rego4k.impure.go.zoneinfo

import rego4k.builtins.BuiltinException
import rego4k.stdlib.go.zoneinfo.TimeZones
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.zone.ZoneRulesProvider
import java.util.Locale

/**
 * The zones of the time zone data, `Local` (the zone of the JVM) and the zone abbreviations. The rules of the zones
 * come from the JVM, and the abbreviations come from the files of the host (see [ZoneAbbreviations]).
 */
internal object TimeZoneData : TimeZones {
    /** The zones of Go's time zone database that have a fixed offset and their own abbreviation. Java does not know them. */
    private val fixedZones = mapOf("EST" to ZoneOffset.ofHours(-5), "MST" to ZoneOffset.ofHours(-7), "HST" to ZoneOffset.ofHours(-10))

    /**
     * The zones of Java's time zone data that stand for the data in OPA's binary. Java also knows the `SystemV/`
     * zones, which the time zone database removed. `ZoneId.of` also reads names that are not zones, for example
     * `+02:00`, `GMT+2` and `Z`. Go does not know them.
     */
    private val javaZones = ZoneRulesProvider.getAvailableZoneIds().filterNot { it.startsWith("SystemV/") }.toSet()

    /** The links of the time zone database that Java does not have, with the zones that Java knows. */
    private val links = mapOf("ROC" to "Asia/Taipei", "GMT+0" to "GMT", "GMT-0" to "GMT")

    /** Go's `time.LoadLocation`. Go rejects a name with `..` or a name that starts with a slash before it opens a file. */
    override fun load(name: String): ZoneId = when {
        name == "" || name == "UTC" -> ZoneOffset.UTC
        name == "Local" -> ZoneId.systemDefault()
        ".." in name || name.startsWith('/') || name.startsWith('\\') -> throw BuiltinException("time: invalid location name")
        else -> fixedZones[name] ?: loadLocation(name)
    }

    /**
     * Go's `loadLocation`: a valid file of the host comes first, then the time zone data of OPA's binary. A file of the
     * host can be a link to a zone that Java knows, for example `localtime`. Java does not know the other files, for
     * example `Factory`.
     */
    private fun loadLocation(name: String): ZoneId {
        val unknown = BuiltinException("unknown time zone $name")
        return when (val search = ZoneFiles.search(name)) {
            is ZoneFiles.Search.Found -> javaZone(name) ?: javaZone(search.target) ?: throw unknown
            is ZoneFiles.Search.Missing -> javaZone(name) ?: throw search.error?.let { BuiltinException(it) } ?: unknown
        }
    }

    private fun javaZone(name: String): ZoneId? = (links[name] ?: name).takeIf { it in javaZones }?.let { ZoneId.of(it) }

    /**
     * Go's `time.Parse` looks for the abbreviation in the local zone of the host. rego4k uses the zone of the JVM as the
     * local zone. If the local zone does not have the abbreviation, the offset is 0.
     */
    override fun abbreviationOffset(abbreviation: String, second: Long): Int =
        ZoneAbbreviations.offset(ZoneId.systemDefault(), abbreviation, second) ?: 0

    /**
     * The abbreviation in the time zone database of Go. If the system has no file for the zone, Java's name stands for
     * it, if that name has only letters.
     */
    override fun abbreviation(time: ZonedDateTime): String? {
        val zone = time.zone
        fixedZones.entries.firstOrNull { it.value == zone }?.let { return it.key }
        ZoneAbbreviations.of(zone, time.toEpochSecond())?.let { return it }
        val letters = DateTimeFormatter.ofPattern("zzz", Locale.US).format(time)
        return letters.takeIf { name -> name.all { it.isLetter() } }
    }
}
