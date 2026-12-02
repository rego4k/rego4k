package rego4k.decisions

import rego4k.decisions.envelopes.Envelope
import rego4k.decisions.errors.DecisionException
import rego4k.decisions.statements.Statement

/**
 * Verifies signed decisions with the [keys], by key ID. To verify a decision:
 * 1. [verify] checks the signature of the envelope, and gives the decision.
 * 2. If the verifier has the policy, the input and the data, `Decision.reproduce` (`rego4k-decisions-signing`) evaluates the query again at the
 *    timestamp of the decision, and compares the output.
 *
 * ```
 * val verifier = DecisionVerifier(mapOf("decisions-2026" to Key(File("public_key.pem").readText(), SignatureAlgorithm.ES256)))
 * val decision = verifier.verify(envelope)
 * decision.reproduce(bundle, Rego(Builtins.stdlib), input, bundle.data(rego))
 * ```
 */
class DecisionVerifier(private val keys: Map<String, Key>) {
    /**
     * The decision in the DSSE [envelope]. The envelope must have the payload type of an in-toto Statement, and a
     * signature that one of the [keys] verifies. The key ID of the signature selects the key. If not, this function
     * throws a [DecisionException].
     */
    fun verify(envelope: String): Decision {
        val parsed = Envelope.parse(envelope)
        if (parsed.payloadType != Statement.PAYLOAD_TYPE) throw DecisionException("the payload type is not ${Statement.PAYLOAD_TYPE}")
        val signed = parsed.pae()
        if (parsed.signatures.none { keys[it.keyId]?.verifies(signed, it.sig) == true }) {
            throw DecisionException("no signature of the envelope verifies with a key of the verifier")
        }
        return Decision.of(Statement.parse(String(parsed.payload)))
    }
}
