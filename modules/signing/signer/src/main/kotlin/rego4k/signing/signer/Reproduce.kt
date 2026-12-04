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
 * function throws a [DecisionException].
 *
 * The caller gives the [bundle], the [input] and the [data], or null for an item whose value the decision includes
 * (see [Decision.included]). Then the function uses the included value. If the bundle is null, the function compiles
 * the included source of the policy. A decision that includes all three items reproduces itself:
 * `decision.reproduce(null, rego, null, null)`. `Decision.of` checked the SHA-256 of each included value when it read
 * the decision.
 *
 * The checks are, in this order:
 * 1. The query did not call an impure builtin.
 * 2. If the query read the time zone data, this JVM has the same version of the data ([ZoneData.version]). The runtime
 *    cannot give other data again.
 * 3. The hash of [bundle] is the policy of the decision. The SHA-256 of [input] and of [data] are the digests of the
 *    decision. If an item is null and the decision does not include its value, the check fails.
 * 4. [rego] evaluates the query again with the provided values of the decision: the time, the local zone and the
 *    runtime that the query read. The time of a query that did not read it is the timestamp of the decision. The query calls no impure builtin, reads the same provided values, and gives
 *    the same output.
 *
 * Use a [rego] with the builtins of the engine that made the decision. A different version of rego4k can give a
 * different output, see [Decision.rego4kVersion].
 */
fun Decision.reproduce(bundle: Bundle?, rego: Rego, input: Value?, data: Value?) {
    if (calledImpureBuiltin) throw DecisionException("the query called an impure builtin, so its output cannot be reproduced")
    provided.zoneData?.let { recorded ->
        if (recorded != ZoneData.version) {
            throw DecisionException("the query read the time zone data $recorded, but this JVM has the time zone data ${ZoneData.version}")
        }
    }
    val policyBundle = when {
        bundle != null -> bundle.also { if (it.policyHash() != policy) throw DecisionException("the bundle is not the policy of the decision") }
        else -> included.policySource?.bundle() ?: throw DecisionException("the decision does not include the policy source, so give the bundle")
    }
    val inputValue = when {
        input != null -> input.also { if (Sha256.of(it) != this.input) throw DecisionException("the input is not the input of the decision") }
        else -> included.input ?: throw DecisionException("the decision does not include the input, so give the input")
    }
    val dataValue = when {
        data != null -> data.also { if (Sha256.of(it) != this.data) throw DecisionException("the data is not the data of the decision") }
        else -> included.data ?: throw DecisionException("the decision does not include the data, so give the data")
    }
    val again = policyBundle.compile(rego).decide(
        policy, this.bundle, policySource, query, inputValue, dataValue, principal, provided.time ?: timestamp, provided.localZone ?: rego.localZone, provided.runtime ?: rego.runtime,
    )
    if (again.calledImpureBuiltin) throw DecisionException("the query called an impure builtin when it was evaluated again")
    if (again.provided != provided) throw DecisionException("the query read other provided values when it was evaluated again")
    if (again.output != output) throw DecisionException("the output of the query is not the output of the decision")
}
