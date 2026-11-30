package rego4k.builtins

import rego4k.values.Value

/** The facilities that a builtin can use during one query. The engine makes one context for each query. */
class BuiltinContext internal constructor(
    /** The builtins of the engine. A builtin can use another builtin with [call], for example `yaml.unmarshal`. */
    val builtins: Builtins,
) {
    /** The wall clock time for `time.now_ns`. It does not change during one query. */
    val nowNanos: Long = System.currentTimeMillis() * 1_000_000

    /** A memo for builtins that must return the same value for the same args in one query, for example `rand.intn`. */
    val memo: MutableMap<Any, Value> = HashMap()

    /** Calls the builtin [name] of the engine. Returns its first result, or null if it is undefined. The builtin must be in [builtins]. */
    fun call(name: String, vararg args: Value): Value? =
        (builtins[name] ?: error("no builtin $name")).impl(this, args.asList()).firstOrNull()
}
