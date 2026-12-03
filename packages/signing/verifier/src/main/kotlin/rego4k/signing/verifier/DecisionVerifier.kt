package rego4k.signing.verifier

import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.statements.Statement

/**
 * Verifies signed decisions with what it [trust]s: keys by key ID, or the certificates of authorities. To verify a decision:
 * 1. [verify] checks the signature of the envelope, and gives the decision.
 * 2. If the verifier has the policy, the input and the data, `Decision.reproduce` (`rego4k-signing-signer`)
 *    evaluates the query again at the timestamp of the decision, and compares the output.
 *
 * ```
 * val verifier = DecisionVerifier(Trust.Authorities(File("authority.pem").readText(), SignatureAlgorithm.ES256))
 * val decision = verifier.verify(envelope)
 * if (decision.output == Bool.TRUE && decision.principal == expected) accept()
 * ```
 */
class DecisionVerifier(private val trust: Trust) {
    /**
     * The decision in the DSSE [envelope]. The envelope must have the payload type of an in-toto Statement, and a
     * signature that the [trust] verifies at the timestamp of the decision. If not, this function throws a
     * [DecisionException] with the reason for each signature.
     */
    fun verify(envelope: String): Decision {
        val parsed = Envelope.parse(envelope)
        if (parsed.payloadType != Statement.PAYLOAD_TYPE) throw DecisionException("the payload type is not ${Statement.PAYLOAD_TYPE}")
        if (parsed.signatures.isEmpty()) throw DecisionException("the envelope has no signature")
        val decision = Decision.of(Statement.parse(String(parsed.payload)))
        val signed = parsed.pae()
        val reasons = parsed.signatures.map { signature ->
            try {
                trust.verify(signature, signed, decision.timestamp)
                return decision
            } catch (e: DecisionException) {
                e.message
            }
        }
        throw DecisionException("no signature of the envelope verifies: ${reasons.joinToString("; ")}")
    }
}
