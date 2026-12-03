package rego4k.builtins.contexts

import java.time.ZoneId
import java.time.zone.ZoneRulesProvider

/**
 * The time zone data of the JVM (the tz database): the rules of the named zones. The data changes when the JVM gets a
 * new release of the database. For example, the rules of `America/Mexico_City` changed in 2022.
 *
 * A provided builtin gets the data from [ProvidedBuiltinContext.zoneData], so that the query records its [version].
 * The rules of each zone come from the JVM, so a `Rego` cannot replace them.
 */
object ZoneData {
    /** The version of the data, for example `2026e`, as the JVM gives it. */
    val version: String = ZoneRulesProvider.getVersions("UTC").lastKey()

    /** The IDs of the zones of the data, for example `Europe/Paris`. */
    val ids: Set<String> = ZoneRulesProvider.getAvailableZoneIds()

    /** The zone with the [id]. The [id] must be in [ids]. */
    fun zone(id: String): ZoneId {
        require(id in ids) { "the time zone data has no zone $id" }
        return ZoneId.of(id)
    }
}
