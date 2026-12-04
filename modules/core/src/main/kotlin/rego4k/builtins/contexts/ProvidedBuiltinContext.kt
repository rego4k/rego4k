package rego4k.builtins.contexts

import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.budgets.Budget
import rego4k.budgets.BudgetMeter
import rego4k.values.Value
import java.time.Instant
import java.time.ZoneId
import rego4k.optins.Rego4kVolatile

/**
 * The facilities that a provided builtin can use during one query (see [Builtin.Provided]): the values that the
 * runtime provides, and [call] for pure and provided builtins. The engine makes one context for each query.
 *
 * The context records each provided value that the query reads. `QueryResult.provided` gives the record. Thus a
 * builtin must read a provided value only through this context.
 */
open class ProvidedBuiltinContext @Rego4kVolatile constructor(
    builtins: Builtins,
    private val givenTime: Instant,
    private val givenLocalZone: ZoneId,
    private val givenRuntime: Value,
    meter: BudgetMeter = BudgetMeter(Budget.UNLIMITED),
) : PureBuiltinContext(builtins, meter) {
    /** The provided values that the query read. */
    @Rego4kVolatile var provided = ProvidedValues()
        private set

    /**
     * The time of the query, for example for `time.now_ns`. The engine reads it one time for each query, from the
     * `InstantSource` of `Rego`. Thus all calls in one query get the same value, as in OPA.
     */
    val time: Instant
        get() = givenTime.also { provided = provided.copy(time = it) }

    /**
     * The time zone data of the JVM, for a named zone such as `Europe/Paris`. Use only these rules for a named zone, so
     * that the query records the version of the data.
     */
    val zoneData: ZoneData
        get() = ZoneData.also { provided = provided.copy(zoneData = it.version) }

    /**
     * The local zone of the runtime, for example for `"Local"` in `time.clock`. The rules of the zone come from the time
     * zone data, so the query also records the version of the data.
     */
    val localZone: ZoneId
        get() = givenLocalZone.also { provided = provided.copy(localZone = it, zoneData = ZoneData.version) }

    /** The value of `opa.runtime`: a description of the runtime. */
    val runtime: Value
        get() = givenRuntime.also { provided = provided.copy(runtime = it) }

    /** Calls [builtin] with this context. A provided builtin can call a pure or a provided builtin. */
    override fun invoke(builtin: Builtin, args: List<Value>): List<Value> = when (builtin) {
        is Builtin.Pure -> builtin.impl(this, args)
        is Builtin.Provided -> builtin.impl(this, args)
        is Builtin.Impure -> error("the builtin ${builtin.name} is impure. A builtin can call only pure and provided builtins")
    }
}
