package rego4k.stdlib.time

import rego4k.stdlib.go.zoneinfo.TimeZones
import rego4k.types.FunctionType
import rego4k.values.Value
import java.time.Instant

/**
 * What a builtin reads from the runtime to know the time: the time of the query, and the zones. `Builtins.stdlib.pure(regex)` has
 * only UTC and the fixed offsets ([FixedClock]). The module `rego4k-builtins-stdlib-provided` gives the time of the
 * query and the time zone data.
 */
interface Clock {
    /** The time of the query, for example for `time.now_ns`. */
    fun now(): Instant

    /** The zones that the `time.*` builtins know. */
    val zones: TimeZones
}

/**
 * Makes a builtin of the kind [B] that reads a [Clock], from the name, the type, the description and the function of the
 * builtin. See [rego4k.stdlib.clockBuiltins].
 */
typealias ClockBuiltin<B> = (name: String, type: FunctionType, description: String, fn: (Clock, List<Value>) -> Value) -> B
