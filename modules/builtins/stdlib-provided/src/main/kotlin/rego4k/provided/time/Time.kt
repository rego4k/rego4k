package rego4k.provided.time

import rego4k.builtins.Builtin
import rego4k.stdlib.clockBuiltins
import rego4k.optins.Rego4kVolatile

/**
 * The builtins that read the clock, with the time of the query and the time zone data of the [ProvidedClock]. They
 * replace the pure builtins of `Builtins.Pure.stdlib(regex)`, which know only UTC and the fixed offsets, and not the time of the
 * query. They are provided builtins: the query records the time, the version of the zone data and the local zone that
 * they read.
 */
object Time {
    @OptIn(Rego4kVolatile::class)
    val all = clockBuiltins { name, type, description, fn ->
        Builtin.Provided(name, type, description = description) { args -> fn(ProvidedClock(this), args) }
    }
}
