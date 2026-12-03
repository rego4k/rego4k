package rego4k.provided.time

import rego4k.builtins.contexts.ProvidedBuiltinContext
import rego4k.provided.go.zoneinfo.TimeZoneData
import rego4k.stdlib.time.Clock
import java.time.Instant
import rego4k.optins.Rego4kVolatile

/** The clock of a provided builtin: the time of the query and the zones of the time zone data, from the [context]. */
@Rego4kVolatile class ProvidedClock(private val context: ProvidedBuiltinContext) : Clock {
    override fun now(): Instant = context.time

    override val zones = TimeZoneData(context)
}
