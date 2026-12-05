package rego4k.builtins.calls

import rego4k.builtins.Builtin
import rego4k.builtins.BuiltinException
import rego4k.builtins.contexts.ImpureCalls
import rego4k.errors.RegoException
import rego4k.values.Value

/**
 * Makes each call of an impure builtin, and records it with the [CallFilter] of the builtin: the filter of [filters]
 * for its name, or its own (`Builtin.Impure.record`). The policy gets the filtered result. Use one recorder for one query.
 *
 * ```
 * val recorder = CallRecorder()
 * val result = prepared.result(input, impureCalls = recorder)
 * if (recorder.complete) audit.write(recorder.calls)
 * ```
 */
class CallRecorder(private val filters: Map<String, CallFilter> = emptyMap()) : ImpureCalls {
    private val recorded = ArrayList<RecordedCall>()

    /** The calls, in their order. */
    val calls: List<RecordedCall> get() = recorded

    /** False if the query made a call that no record may hold. Then the decision cannot be reproduced. */
    var complete = true
        private set

    /** The first read of a key that a filter removed, or null. Throw it after the query, because a builtin can catch it. */
    var failure: RegoException? = null
        private set

    override fun call(builtin: Builtin.Impure, args: List<Value>, call: () -> List<Value>): List<Value> {
        val filter = filters[builtin.name] ?: builtin.record
        val recordedArgs = filter.args(args) ?: return call().also { complete = false }
        val results = try {
            call()
        } catch (e: BuiltinException) {
            recorded += RecordedCall(builtin.name, recordedArgs, Outcome.Failed(e.isTypeError))
            throw e
        }
        val result = results.firstOrNull()?.let { filter.result(it, ::hide) }
        recorded += RecordedCall(builtin.name, recordedArgs, result?.let(Outcome::Result) ?: Outcome.Undefined)
        return listOfNotNull(result)
    }

    private fun hide(obj: rego4k.values.Obj, kept: Set<Value>) = HiddenKeys(obj, kept) { if (failure == null) failure = it }
}
