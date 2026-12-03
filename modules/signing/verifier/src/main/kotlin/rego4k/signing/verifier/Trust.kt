package rego4k.signing.verifier

import rego4k.signing.verifier.certificates.CertificateChain
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.algorithms.SignatureAlgorithm
import java.time.Instant

/** What a verifier trusts: [Keys] by key ID, or the certificates of [Authorities]. */
sealed interface Trust {
    /**
     * The signer of a signature that a trust verified: the [keyId] of the signature, and the [certificateChain] that
     * the trust verified, or null. [Keys] finds the key by the key ID, and does not examine a chain. Thus its signer
     * has no chain. [Authorities] verifies the chain, and the key ID has no effect.
     */
    class Signer(val keyId: String, val certificateChain: CertificateChain?)

    /**
     * Checks that [signature] signs [signed] (the PAE of the envelope) with a trusted key, at the [timestamp] of the
     * statement, and gives its signer. If not, this function throws a [DecisionException] with the reason.
     */
    fun verify(signature: Envelope.Signature, signed: ByteArray, timestamp: Instant): Signer

    /**
     * The signer of the first signature of [envelope] that this trust verifies at [timestamp]. If no signature
     * verifies, this function throws a [DecisionException] with the reason for each signature.
     */
    fun signer(envelope: Envelope, timestamp: Instant): Signer {
        if (envelope.signatures.isEmpty()) throw DecisionException("the envelope has no signature")
        val signed = envelope.pae()
        val reasons = envelope.signatures.map { signature ->
            try {
                return verify(signature, signed, timestamp)
            } catch (e: DecisionException) {
                e.message
            }
        }
        throw DecisionException("no signature of the envelope verifies: ${reasons.joinToString("; ")}")
    }

    /** The [keys] by key ID. The `keyid` of a signature selects the key. The verifier does not read a certificate chain. */
    class Keys(private val keys: Map<String, Key>) : Trust {
        override fun verify(signature: Envelope.Signature, signed: ByteArray, timestamp: Instant): Signer {
            val key = keys[signature.keyId] ?: throw DecisionException("the verifier has no key with the key ID ${signature.keyId}")
            if (!key.verifies(signed, signature.sig)) throw DecisionException("the signature does not verify with the key ${signature.keyId}")
            return Signer(signature.keyId, null)
        }
    }

    /**
     * The certificates of the authorities that the verifier trusts, as PEM text: one or more roots or intermediates.
     * A signature must hold the certificate chain of its key (`x5c`). The chain must lead to an authority at the
     * timestamp of the statement (see [CertificateChain.verify]). Then the public key of the leaf certificate, with
     * [algorithm], must verify the signature. The `keyid` has no effect.
     *
     * [algorithm] cannot be an `HS*` algorithm, because a certificate holds a public key, not a secret.
     */
    class Authorities(certificates: String, private val algorithm: SignatureAlgorithm) : Trust {
        private val authorities = CertificateChain.certificates(certificates)

        init {
            if (algorithm in SECRETS) throw DecisionException("a certificate holds a public key, so it cannot verify the secret algorithm $algorithm")
        }

        override fun verify(signature: Envelope.Signature, signed: ByteArray, timestamp: Instant): Signer {
            if (signature.certificates.isEmpty()) throw DecisionException("the signature has no certificate chain")
            val chain = CertificateChain.der(signature.certificates)
            chain.verify(authorities, timestamp)
            if (!Key(chain.leafPem(), algorithm).verifies(signed, signature.sig)) {
                throw DecisionException("the signature does not verify with the key of the certificate ${chain.leaf.subjectX500Principal.name}")
            }
            return Signer(signature.keyId, chain)
        }

        private companion object {
            val SECRETS = setOf(SignatureAlgorithm.HS256, SignatureAlgorithm.HS384, SignatureAlgorithm.HS512)
        }
    }
}
