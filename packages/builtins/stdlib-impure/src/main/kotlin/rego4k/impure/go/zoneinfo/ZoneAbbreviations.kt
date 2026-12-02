package rego4k.impure.go.zoneinfo

import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * The zone abbreviations of Go's time zone database, for the layout element `MST` of Go's `time.Format`.
 *
 * Java's time zone data has no abbreviations. Java takes its names from CLDR, and they are not the names of Go:
 * `America/Sao_Paulo` is `BRT` in Java and `-03` in Go. Thus this object reads the TZif file of a zone from the
 * files of the host ([ZoneFiles]). If the host has no valid file, the zone has no abbreviations here. (Go then uses
 * the database that OPA has in its binary.)
 */
internal object ZoneAbbreviations {
    /** The files of the zones that Java knows. Java knows a limited number of zones, so the cache stays small. */
    private val files = ConcurrentHashMap<String, Tzif?>()

    private fun tzif(zone: ZoneId): Tzif? =
        files.computeIfAbsent(zone.id) { (ZoneFiles.search(it) as? ZoneFiles.Search.Found)?.tzif }

    /** The abbreviation of the [zone] at the Unix time [second], as Go's `Location.lookup` gives it, or null. */
    fun of(zone: ZoneId, second: Long): String? = tzif(zone)?.abbreviation(second, offset(zone, second))

    private fun offset(zone: ZoneId, second: Long): Int = zone.rules.getOffset(Instant.ofEpochSecond(second)).totalSeconds
}
