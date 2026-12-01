package rego4k.builtins

import rego4k.values.Value
import java.time.Instant

/**
 * The facilities that a pure builtin can use during one query (see [Builtin.Pure]). It has only the inputs of a pure
 * builtin: the [timestamp] of the query, and the pure builtins of the engine. An impure builtin gets a [BuiltinContext].
 */
open class PureBuiltinContext internal constructor(
    /** The builtins of the engine. A builtin can use a pure builtin with [call], for example `yaml.unmarshal`. */
    val builtins: Builtins,
    /**
     * The timestamp of the query, for example for `time.now_ns`. The engine reads it one time for each query, from the
     * `InstantSource` of `Rego`. Thus all calls in one query get the same value, as in OPA.
     */
    val timestamp: Instant,
) {
    /**
     * Calls the pure builtin [name] of the engine. Returns its first result, or null if it is undefined.
     * The builtin must be in [builtins]. The caller declares it in [Builtin.calls], so [Builtins] can make sure that it is pure.
     */
    fun call(name: String, vararg args: Value): Value? {
        val builtin = builtins[name] ?: error("no builtin $name")
        check(builtin is Builtin.Pure) { "the builtin $name is impure. A builtin can call only pure builtins" }
        return builtin.impl(this, args.asList()).firstOrNull()
    }
}
