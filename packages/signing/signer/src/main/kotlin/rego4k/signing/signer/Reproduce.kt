package rego4k.signing.signer

import rego4k.Rego
import rego4k.builtins.contexts.ZoneData
import rego4k.bundles.Bundle
import rego4k.signing.verifier.Decision
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.errors.DecisionException
import rego4k.values.Value

/**
 * Evaluates the query of this decision again and compares the output. If the decision cannot be reproduced, this
 * function throws a [DecisionException]. The checks are, in this order:
 * 1. The query did not call an impure builtin.
 * 2. If the query read the time zone data, this JVM has the same version of the data ([ZoneData.version]). The runtime
 *    cannot give other data again.
 * 3. The hash of [bundle] is the policy of the decision. The SHA-256 of [input] and of [data] are the digests of the decision.
 * 4. [rego] evaluates the query again with the provided values of the decision: the time, the local zone and the
 *    runtime that the query read. The time of a query that did not read it is the timestamp of the decision. The query calls no impure builtin, reads the same provided values, and gives
 *    the same output.
 *
 * Use a [rego] with the builtins of the engine that made the decision. A different version of rego4k can give a
 * different output, see [Decision.rego4kVersion].
 */
fun Decision.reproduce(bundle: Bundle, rego: Rego, input: Value, data: Value) {
    if (calledImpureBuiltin) throw DecisionException("the query called an impure builtin, so its output cannot be reproduced")
    provided.zoneData?.let { recorded ->
        if (recorded != ZoneData.version) {
            throw DecisionException("the query read the time zone data $recorded, but this JVM has the time zone data ${ZoneData.version}")
        }
    }
    if (bundle.policyHash() != policy) throw DecisionException("the bundle is not the policy of the decision")
    if (Sha256.of(input) != this.input) throw DecisionException("the input is not the input of the decision")
    if (Sha256.of(data) != this.data) throw DecisionException("the data is not the data of the decision")
    val again = bundle.compile(rego).decide(
        policy, this.bundle, query, input, data, principal, provided.time ?: timestamp, provided.localZone ?: rego.localZone, provided.runtime ?: rego.runtime,
    )
    if (again.calledImpureBuiltin) throw DecisionException("the query called an impure builtin when it was evaluated again")
    if (again.provided != provided) throw DecisionException("the query read other provided values when it was evaluated again")
    if (again.output != output) throw DecisionException("the output of the query is not the output of the decision")
}
