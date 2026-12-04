package rego4k.builtins.contexts

import rego4k.ast.sources.Location
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.budgets.BudgetMeter
import rego4k.values.Value
import java.time.Instant
import java.time.ZoneId
import rego4k.optins.Rego4kVolatile

/**
 * The facilities that an impure builtin can use during one query (see [Builtin.Impure]): the provided values, a memo
 * and the location of the call. The engine makes one context for each query. A pure builtin gets the same context as
 * a [PureBuiltinContext], and a provided builtin gets it as a [ProvidedBuiltinContext].
 */
class BuiltinContext @Rego4kVolatile constructor(
    builtins: Builtins,
    time: Instant,
    localZone: ZoneId,
    runtime: Value,
    /** Makes each call of an impure builtin in the query. */
    @property:Rego4kVolatile val impureCalls: ImpureCalls,
    /** Gets the output of each call of `print` in the query. */
    @property:Rego4kVolatile val printHook: PrintHook,
    meter: BudgetMeter,
) : ProvidedBuiltinContext(builtins, time, localZone, runtime, meter) {
    /** A memo for builtins that must return the same value for the same args in one query, for example `rand.intn`. */
    val memo: MutableMap<Any, Value> = HashMap()

    /**
     * The location of the call that the engine evaluates now, or null outside a query. OPA puts it in some results,
     * for example in the error of `http.send` with `raise_error: false`. Only the engine sets it: the setter is internal,
     * because a builtin that sets it gives a wrong location to the builtins that it calls.
     */
    var location: Location? = null
        internal set
}
