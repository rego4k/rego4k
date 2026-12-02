package rego4k.impure.time

import rego4k.builtins.Builtin
import rego4k.impure.go.zoneinfo.TimeZoneData
import rego4k.stdlib.time.zonedTimeBuiltins

/**
 * The time builtins that read a zone, with the zones of the time zone data ([TimeZoneData]). They replace the pure
 * builtins of `Builtins.stdlib`, which know only UTC and the fixed offsets. They are impure, because the time zone data
 * changes, and because `Local` and the zone abbreviations depend on the host.
 */
internal object Time {
    val all = zonedTimeBuiltins(TimeZoneData) { name, type, description, fn -> Builtin.Impure(name, type, description = description) { args -> fn(args) } }
}
