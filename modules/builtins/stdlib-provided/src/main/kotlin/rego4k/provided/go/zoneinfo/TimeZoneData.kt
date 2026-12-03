package rego4k.provided.go.zoneinfo

import rego4k.builtins.BuiltinException
import rego4k.builtins.contexts.ProvidedBuiltinContext
import rego4k.stdlib.go.zoneinfo.TimeZones
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import rego4k.optins.Rego4kVolatile

/** The zones of Go's time zone database that have a fixed offset and their own abbreviation. Java does not know them. */
private val fixedZones = mapOf("EST" to ZoneOffset.ofHours(-5), "MST" to ZoneOffset.ofHours(-7), "HST" to ZoneOffset.ofHours(-10))

/** The links of the time zone database that Java does not have, with the zones that Java knows. */
private val links = mapOf("ROC" to "Asia/Taipei", "GMT+0" to "GMT", "GMT-0" to "GMT")

/**
 * The zones of the time zone data, `Local` (the local zone of the [context]) and the zone abbreviations. The rules of
 * the zones come from the `ZoneData` of the [context], and the abbreviations come from the files of the host (see
 * [ZoneAbbreviations]). Thus the query records the version of the data and the local zone that it reads.
 */
@Rego4kVolatile class TimeZoneData(private val context: ProvidedBuiltinContext) : TimeZones {

    /** Go's `time.LoadLocation`. Go rejects a name with `..` or a name that starts with a slash before it opens a file. */
    override fun load(name: String): ZoneId = when {
        name == "" || name == "UTC" -> ZoneOffset.UTC
        name == "Local" -> context.localZone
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

    /**
     * The zone of Java's time zone data that stands for the data in OPA's binary. Java also knows the `SystemV/` zones,
     * which the time zone database removed. Go does not know them.
     */
    private fun javaZone(name: String): ZoneId? {
        val id = links[name] ?: name
        val data = context.zoneData
        return if (id in data.ids && !id.startsWith("SystemV/")) data.zone(id) else null
    }

    /**
     * Go's `time.Parse` looks for the abbreviation in the local zone of the host. rego4k uses the local zone of the
     * [context]. If the local zone does not have the abbreviation, the offset is 0.
     */
    override fun abbreviationOffset(abbreviation: String, second: Long): Int =
        ZoneAbbreviations.offset(context.localZone, abbreviation, second) ?: 0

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
