package rego4k.builtins.calls

import rego4k.builtins.Builtin
import rego4k.builtins.BuiltinException
import rego4k.builtins.BuiltinHalt
import rego4k.builtins.contexts.ImpureCalls
import rego4k.errors.RegoException
import rego4k.values.Value

/**
 * Gives the outcome of each call of an impure builtin from a record of [calls], and never calls the builtin. The
 * evaluation is deterministic, so the calls come in the order of the record. Use the [filters] of the recorder.
 *
 * If a call is not the next call of the record (another builtin, or other args after the filter), or if the record
 * has no more calls, the query stops with the error `replay_error`. After the query, [finish] checks that the query
 * made each call of the record.
 */
class CallReplay @JvmOverloads constructor(private val calls: List<RecordedCall>, private val filters: Map<String, CallFilter> = emptyMap()) : ImpureCalls {
    private var next = 0

    override fun call(builtin: Builtin.Impure, args: List<Value>, call: () -> List<Value>): List<Value> {
        val recorded = calls.getOrNull(next) ?: fail("the query calls ${builtin.name}, but the record has no more calls")
        val recordedArgs = (filters[builtin.name] ?: builtin.record).args(args)
        if (recorded.builtin != builtin.name || recorded.args != recordedArgs) {
            fail("call ${next + 1} of the record is ${recorded.builtin}${recorded.args}, but the query calls ${builtin.name}${recordedArgs ?: "(not recorded)"}")
        }
        next++
        return when (val outcome = recorded.outcome) {
            is Outcome.Result -> listOf(outcome.value)
            Outcome.Undefined -> emptyList()
            is Outcome.Failed -> throw BuiltinException("the call failed when it was recorded", outcome.isTypeError)
        }
    }

    /** Checks that the query made each call of the record. */
    fun finish() {
        if (next != calls.size) throw RegoException(ERROR, "the query made ${next} of the ${calls.size} calls of the record")
    }

    private fun fail(message: String): Nothing = throw BuiltinHalt(RegoException(ERROR, message))

    companion object {
        /** The error code of a call that a record does not have. OPA has no such error. */
        const val ERROR = "replay_error"
    }
}
