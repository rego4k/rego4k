package rego4k.demo.verifications

import rego4k.server.bundles.HostedPolicy
import rego4k.signing.encodings.CanonicalJson
import rego4k.signing.verifier.Decision
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.errors.DecisionException
import rego4k.values.Value

/**
 * The result of the verification of the DSSE [envelope] of a signed decision, for the [input] of the page. It also
 * gives the files and the command that verify the same envelope with cosign.
 */
sealed class Verification(val envelope: String, val input: Value) {
    /**
     * The [decision] verifies: its signature verifies with the trust of the verifier, at the timestamp of the decision.
     * The [signer] has the key ID and the certificate chain of the signature. The [digests] compare the digests of the
     * statement with the input of the page and with the bundle that the server hosts now.
     */
    class Valid(envelope: String, input: Value, val decision: Decision, val signer: Trust.Signer, val digests: List<DigestCheck>) : Verification(envelope, input)

    /** The envelope does not verify, for the [reason]. */
    class Invalid(envelope: String, input: Value, val reason: String) : Verification(envelope, input)

    /** The canonical JSON form of the [input]. cosign compares the SHA-256 of this text with the digest of the subject. */
    val canonicalInput: String get() = CanonicalJson.write(input)

    companion object {
        /**
         * Verifies the [envelope] with the [verifier] and the [trust] of the verifier, and compares its digests with the
         * [input] of the page and with the [policy] that the server hosts now, or null if the server hosts no such bundle.
         */
        fun of(envelope: String, input: Value, policy: HostedPolicy?, verifier: DecisionVerifier, trust: Trust): Verification = try {
            val decision = verifier.verify(envelope)
            val signer = trust.signer(Envelope.parse(envelope), decision.timestamp)
            val digests = listOf(
                DigestCheck("input", decision.input.hex, Sha256.of(input).hex, "the input on this page"),
                DigestCheck("data", decision.data.hex, policy?.data?.let { Sha256.of(it).hex }, "the data of the bundle"),
                DigestCheck("policy", decision.policy.hex, policy?.hash, "the bundle that the server hosts now"),
            )
            Valid(envelope, input, decision, signer, digests)
        } catch (e: DecisionException) {
            Invalid(envelope, input, e.message)
        }
    }
}

/**
 * A digest of a signed statement: the [digest] of the [name] in the statement, and the [expected] digest that the page
 * computes from the [source], or null if the page cannot compute it.
 */
class DigestCheck(val name: String, val digest: String, val expected: String?, val source: String) {
    /** True if the digest of the statement is the [expected] digest. */
    val matches: Boolean get() = digest == expected
}
