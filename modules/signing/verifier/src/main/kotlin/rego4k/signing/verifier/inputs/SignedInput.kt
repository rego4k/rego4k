package rego4k.signing.verifier.inputs

import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.statements.Statement

/**
 * An input that an upstream system signed, after a verifier checked the signature with [verify]:
 * - [claim]: what the upstream said about the input.
 * - [signer]: the key ID of the signature that verified, and its certificate chain if the trust verified one. With
 *   `Trust.Keys`, the key ID names the upstream. With `Trust.Authorities`, the subject of the leaf certificate names it.
 * - [envelope]: the JSON text of the DSSE envelope. A signed decision holds it, so that a verifier can check it again.
 */
class SignedInput(val claim: InputClaim, val signer: Trust.Signer, val envelope: String) {
    /**
     * Checks that this signed input is for the [input] digest and the [query] of a decision. If not, this function
     * throws a [DecisionException].
     */
    fun checkFor(input: Sha256, query: Query) {
        if (claim.input != input) throw DecisionException("the SHA-256 of the input is $input, but the signed input is for the input ${claim.input}")
        if (claim.entrypoint != query) {
            val what = when (query) {
                is Query.Entrypoint -> "the entrypoint '${query.path}'"
                is Query.Text -> "a query"
            }
            throw DecisionException("the signed input is for the entrypoint '${claim.entrypoint.path}', not for $what")
        }
    }

    companion object {
        /**
         * The signed input in the DSSE [envelope], if a signature verifies with the [upstreams] at the timestamp of the
         * claim. If not, this function throws a [DecisionException] with the reason. It does not examine the time, the
         * entrypoint or the id: the receiver of the input decides what it accepts.
         */
        @JvmStatic
        fun verify(envelope: String, upstreams: Trust): SignedInput {
            val parsed = Envelope.parse(envelope)
            val claim = InputClaim.of(Statement.of(parsed))
            return SignedInput(claim, upstreams.signer(parsed, claim.timestamp), envelope)
        }
    }
}
