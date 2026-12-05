package rego4k.builtins.contexts

import rego4k.builtins.Builtin
import rego4k.values.Value

/**
 * Makes each call of an impure builtin in one query (see `Prepared.result`). The evaluator gives the [Builtin.Impure],
 * its arguments and `call`, the call of the builtin itself. `call` returns the results of the builtin: one value, or
 * none if the call is undefined. It throws the error of the builtin.
 *
 * [LIVE] calls each builtin. A debugger can record the results of the calls, and give them again in a replay, without
 * a new call. Then the replay gives the same steps:
 *
 * ```
 * val recorded = ArrayList<List<Value>>()
 * query.result(impureCalls = { _, _, call -> call().also(recorded::add) })
 * val replayed = recorded.iterator()
 * query.result(impureCalls = { _, _, _ -> replayed.next() })
 * ```
 */
fun interface ImpureCalls {
    fun call(builtin: Builtin.Impure, args: List<Value>, call: () -> List<Value>): List<Value>

    companion object {
        /** Calls each impure builtin. */
        @JvmField
        val LIVE = ImpureCalls { _, _, call -> call() }
    }
}
