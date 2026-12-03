package rego4k.stdlib.go.zoneinfo

import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The zones that the time builtins know, as Go's `time` package loads them. The rules of a named zone, of `Local` and of
 * a zone abbreviation come from the time zone data of the host, and they change when the data changes. UTC and a fixed
 * offset do not change. Thus only the time builtins with [FixedTimeZones] are pure.
 *
 * It is public, because the module `rego4k-builtins-stdlib-provided` has the zones of the time zone data. It gives them
 * to `clockBuiltins` in its `Clock`.
 */
interface TimeZones {
    /** Go's `time.LoadLocation`: the zone with the [name]. */
    fun load(name: String): ZoneId

    /**
     * The offset in seconds of a zone [abbreviation] other than `UTC`, for example `EST`, in a parsed time without a
     * numeric offset. The [second] is the Unix time of the parsed time in UTC. Go's `time.Parse` looks for the
     * abbreviation in the local zone of the host.
     */
    fun abbreviationOffset(abbreviation: String, second: Long): Int

    /**
     * The abbreviation of the zone of [time] for the layout element `MST` of Go's `time.Format`, for example `CET`, or
     * null if the zone has no abbreviation with letters. The zone of [time] is not UTC.
     */
    fun abbreviation(time: ZonedDateTime): String?
}
