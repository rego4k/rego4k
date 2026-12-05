package rego4k.signing.verifier.inclusions

import rego4k.builtins.calls.RecordedCall
import rego4k.values.Value

/**
 * The values that a signed decision includes, next to their SHA-256. A null value is not included. The default
 * includes no values: the decision has only the SHA-256 of each item.
 * - [input]: the input of the query.
 * - [data]: the data that the query got.
 * - [policySource]: the source of the policy.
 * - [calls]: the record of the calls of impure builtins (see `CallRecorder`).
 *
 * `Decision.of` computes the SHA-256 of each included value again, and compares it with the SHA-256 of the decision.
 * Thus a decision with values stays verifiable. `Decision.reproduce` uses an included value if the caller does not
 * give the item.
 */
data class IncludedValues(val input: Value? = null, val data: Value? = null, val policySource: PolicySource? = null, val calls: List<RecordedCall>? = null) {
    /** The items whose values are included. */
    val items: Set<Inclusion>
        get() = listOfNotNull(input?.let { Inclusion.INPUT }, data?.let { Inclusion.DATA }, policySource?.let { Inclusion.POLICY }, calls?.let { Inclusion.CALLS }).toSet()
}
