package rego4k.provided.go.zoneinfo

import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import rego4k.optins.Rego4kVolatile

/**
 * The zone abbreviations of Go's time zone database, for the layout element `MST` of Go's `time.Format` and of Go's
 * `time.Parse`.
 *
 * Java's time zone data has no abbreviations. Java takes its names from CLDR, and they are not the names of Go:
 * `America/Sao_Paulo` is `BRT` in Java and `-03` in Go. Thus this object reads the TZif file of a zone from the
 * files of the host ([ZoneFiles]). If the host has no valid file, the zone has no abbreviations here. (Go then uses
 * the database that OPA has in its binary.)
 */
@Rego4kVolatile object ZoneAbbreviations {
    /** The files of the zones that Java knows. Java knows a limited number of zones, so the cache stays small. */
    private val files = ConcurrentHashMap<String, Tzif?>()

    private fun tzif(zone: ZoneId): Tzif? =
        files.computeIfAbsent(zone.id) { (ZoneFiles.search(it) as? ZoneFiles.Search.Found)?.tzif }

    /** The abbreviation of the [zone] at the Unix time [second], as Go's `Location.lookup` gives it, or null. */
    fun of(zone: ZoneId, second: Long): String? = tzif(zone)?.abbreviation(second, offset(zone, second))

    /**
     * Go's `Location.lookupName`: the offset of the [abbreviation] in the [zone], for the time that has the Unix time
     * [second] in UTC, or null. Go prefers an abbreviation that is in effect at that time. For example, `EST` is the
     * standard time and the summer time of Sydney.
     */
    fun offset(zone: ZoneId, abbreviation: String, second: Long): Int? {
        val zones = tzif(zone)?.zones?.filter { it.name == abbreviation } ?: return null
        zones.forEach { z ->
            val at = second - z.offset
            if (of(zone, at) == z.name) return offset(zone, at)
        }
        return zones.firstOrNull()?.offset
    }

    private fun offset(zone: ZoneId, second: Long): Int = zone.rules.getOffset(Instant.ofEpochSecond(second)).totalSeconds
}
