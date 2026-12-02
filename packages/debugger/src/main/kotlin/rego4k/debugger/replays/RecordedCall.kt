package rego4k.debugger.replays

import rego4k.builtins.BuiltinException
import rego4k.values.Value

/** The outcome of one call of the impure [builtin], for example `rand.intn`. A replay gives it again (see [Recorded]). */
sealed interface RecordedCall {
    val builtin: String

    /** The results of the call again: the [Result.value], or the [Error]. */
    fun replay(): List<Value>

    /** The call gave the [value], or it was undefined if the value is null. */
    data class Result(override val builtin: String, val value: Value?) : RecordedCall {
        override fun replay() = listOfNotNull(value)
    }

    /** The call gave a builtin error with the [message]. */
    data class Error(override val builtin: String, val message: String, val isTypeError: Boolean) : RecordedCall {
        override fun replay(): List<Value> = throw BuiltinException(message, isTypeError)
    }
}
