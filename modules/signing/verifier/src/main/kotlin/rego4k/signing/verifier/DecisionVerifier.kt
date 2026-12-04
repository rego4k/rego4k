package rego4k.signing.verifier

import rego4k.encodings.JsonWriter
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.inputs.SignedInput
import rego4k.signing.verifier.statements.Statement

/**
 * Verifies signed decisions with what it [trust]s: keys by key ID, or the certificates of authorities. To verify a decision:
 * 1. [verify] checks the signature of the envelope, and gives the decision.
 * 2. If the decision holds a signed input and the verifier has the trust of the [upstreams], [verify] also checks the
 *    signed input. Then the decision proves the whole chain: the upstream signed this input, and this policy gave
 *    this output for it.
 * 3. If the verifier has the policy, the input and the data, or the decision includes their values,
 *    `Decision.reproduce` (`rego4k-signing-signer`) evaluates the query again at the timestamp of the decision, and
 *    compares the output.
 *
 * ```
 * val verifier = DecisionVerifier(Trust.Authorities(File("authority.pem").readText(), SignatureAlgorithm.ES256))
 * val decision = verifier.verify(envelope)
 * if (decision.output == Bool.TRUE && decision.principal == expected) accept()
 * ```
 *
 * A verifier with no [upstreams] ignores a signed input, as a verifier of an older version does.
 */
class DecisionVerifier @JvmOverloads constructor(private val trust: Trust, private val upstreams: Trust? = null) {
    /**
     * The decision in the DSSE [envelope]. The envelope must have the payload type of an in-toto Statement, and a
     * signature that the [trust] verifies at the timestamp of the decision. If the decision holds a signed input and
     * the verifier has [upstreams], a signature of the signed input must verify with the [upstreams] at its own
     * timestamp, and the signed input must be for the input digest and the entrypoint of the decision. Each value that
     * the decision includes must have the SHA-256 of its item (see [Decision.of]). If not, this function throws a
     * [DecisionException] with the reason.
     */
    fun verify(envelope: String): Decision {
        val parsed = Envelope.parse(envelope)
        val statement = Statement.of(parsed)
        val decision = Decision.of(statement)
        trust.signer(parsed, decision.timestamp)
        val signedInput = statement.predicate[Decision.SIGNED_INPUT]
        if (upstreams == null || signedInput == null) return decision
        return try {
            val verified = SignedInput.verify(JsonWriter.write(signedInput).toString(), upstreams)
            verified.checkFor(decision.input, decision.query)
            decision.copy(signedInput = verified)
        } catch (e: DecisionException) {
            throw DecisionException("the signed input of the decision is not valid: ${e.message}", e)
        }
    }
}
