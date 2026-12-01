package rego4k.builtins

import rego4k.ast.sources.Location
import rego4k.values.Value
import java.time.Instant

/**
 * The facilities that an impure builtin can use during one query (see [Builtin.Impure]). The engine makes one context
 * for each query. A pure builtin gets the same context as a [PureBuiltinContext].
 */
class BuiltinContext internal constructor(builtins: Builtins, timestamp: Instant) : PureBuiltinContext(builtins, timestamp) {
    /** A memo for builtins that must return the same value for the same args in one query, for example `rand.intn`. */
    val memo: MutableMap<Any, Value> = HashMap()

    /**
     * The location of the call that the engine evaluates now, or null outside a query. OPA puts it in some results,
     * for example in the error of `http.send` with `raise_error: false`.
     */
    var location: Location? = null
        internal set
}
