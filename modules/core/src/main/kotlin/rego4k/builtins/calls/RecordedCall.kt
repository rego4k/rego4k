package rego4k.builtins.calls

import rego4k.values.Value

/**
 * One call of an impure builtin in a record: the [builtin], the parts of its [args] that a [CallFilter] allows, and its
 * [outcome]. A replay of the record gives the outcome again, so a decision that made the call can be reproduced.
 */
data class RecordedCall(val builtin: String, val args: List<Value>, val outcome: Outcome)

/** What a call of an impure builtin gave. */
sealed interface Outcome {
    /** The [value] that the policy got, with only the parts that the [CallFilter] allows. */
    data class Result(val value: Value) : Outcome

    /** The call gave no value. */
    data object Undefined : Outcome

    /**
     * The call failed. The record does not hold the message, because a message can hold a secret, for example the
     * query of a URL. A query with strict errors stops, so it gives no decision. Without strict errors, the call is undefined.
     */
    data class Failed(val isTypeError: Boolean) : Outcome
}
