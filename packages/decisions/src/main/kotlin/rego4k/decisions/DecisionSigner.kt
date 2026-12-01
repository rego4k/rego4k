package rego4k.decisions

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.bundles.hashing.RevisionHashTreatment
import rego4k.bundles.hashing.hash
import rego4k.decisions.envelopes.Envelope
import rego4k.decisions.errors.DecisionException
import rego4k.decisions.statements.Statement
import rego4k.signing.encodings.CanonicalJson
import rego4k.values.Value

/**
 * Evaluates queries of the policy in [bundle], and signs each decision with [key]. The signed decision is a DSSE
 * envelope that holds an in-toto Statement v1 (see [Decision]). Its signature has the key ID [keyId].
 * [rego] compiles the bundle one time, and gives the timestamp of each query from its `InstantSource`.
 *
 * If [pure] is true, the signer does not sign a decision whose query called an impure builtin. It throws a
 * [DecisionException]. A `Rego` with `pure = true` has no impure builtins, so its queries never call one.
 *
 * ```
 * val signer = DecisionSigner(bundle, Rego(Builtins.stdlib), "decisions-2026", Key(File("private_key.pem").readText(), SignatureAlgorithm.ES256))
 * val signed = signer.sign(Query.Entrypoint("authz/allow"), input, bundle.data(rego))
 * if (signed.decision.output == Bool.TRUE) audit.write(signed.envelope)
 * ```
 */
class DecisionSigner(bundle: Bundle, private val rego: Rego, private val keyId: String, private val key: Key, private val pure: Boolean = false) {
    private val compiled = bundle.compile(rego)
    private val policy = bundle.hash(RevisionHashTreatment.INCLUDED)

    /** Evaluates [query] with [input] and [data] at the timestamp of [rego], and signs the decision. */
    fun sign(query: Query, input: Value, data: Value): SignedDecision {
        val decision = Decision.decide(compiled, policy, query, input, data, rego.timestamps.instant())
        if (pure && decision.calledImpureBuiltin) {
            throw DecisionException("the query called an impure builtin, and a pure signer does not sign its decision")
        }
        val payload = CanonicalJson.write(decision.statement().toValue()).toByteArray()
        val unsigned = Envelope(Statement.PAYLOAD_TYPE, payload, emptyList())
        val envelope = Envelope(Statement.PAYLOAD_TYPE, payload, listOf(Envelope.Signature(keyId, key.sign(unsigned.pae()))))
        return SignedDecision(decision, envelope.json())
    }
}
