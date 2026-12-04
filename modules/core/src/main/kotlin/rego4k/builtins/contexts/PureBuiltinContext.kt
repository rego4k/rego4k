package rego4k.builtins.contexts

import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.budgets.Budget
import rego4k.budgets.BudgetMeter
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/**
 * The facilities that a pure builtin can use (see [Builtin.Pure]). It has only the builtins of the engine, because a
 * pure builtin depends only on its arguments. A provided builtin gets a [ProvidedBuiltinContext], and an impure builtin
 * gets a [BuiltinContext].
 */
open class PureBuiltinContext @Rego4kVolatile constructor(
    /** The builtins of the engine. A builtin can use another builtin with [call], for example `yaml.unmarshal`. */
    val builtins: Builtins,
    /**
     * The meter of the budget of the query (see [BudgetMeter]). A builtin that can make a large value from small
     * arguments spends a step for each item or character before it makes the value.
     */
    val meter: BudgetMeter = BudgetMeter(Budget.UNLIMITED),
) {
    /**
     * Calls the builtin [name] of the engine. Returns its first result, or null if it is undefined. From this context,
     * the builtin must be pure. The builtin must be in [builtins]. The caller declares it in [Builtin.calls], so that
     * [Builtins] can make sure that the caller can call it.
     */
    fun call(name: String, vararg args: Value): Value? {
        val builtin = builtins[name] ?: error("no builtin $name")
        return invoke(builtin, args.asList()).firstOrNull()
    }

    /** Calls [builtin] with this context. A pure builtin can call only a pure builtin. */
    @Rego4kVolatile open fun invoke(builtin: Builtin, args: List<Value>): List<Value> = when (builtin) {
        is Builtin.Pure -> builtin.impl(this, args)
        is Builtin.Provided, is Builtin.Impure -> error("the builtin ${builtin.name} is not pure. A pure builtin can call only pure builtins")
    }
}
