package rego4k.signing.verifier

import rego4k.signing.verifier.certificates.CertificateChain
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.algorithms.SignatureAlgorithm
import java.time.Instant

/** What a [DecisionVerifier] trusts: [Keys] by key ID, or the certificates of [Authorities]. */
sealed interface Trust {
    /**
     * Checks that [signature] signs [signed] (the PAE of the envelope) with a trusted key, at the [timestamp] of the
     * decision. If not, this function throws a [DecisionException] with the reason.
     */
    fun verify(signature: Envelope.Signature, signed: ByteArray, timestamp: Instant)

    /** The [keys] by key ID. The `keyid` of a signature selects the key. The verifier does not read a certificate chain. */
    class Keys(private val keys: Map<String, Key>) : Trust {
        override fun verify(signature: Envelope.Signature, signed: ByteArray, timestamp: Instant) {
            val key = keys[signature.keyId] ?: throw DecisionException("the verifier has no key with the key ID ${signature.keyId}")
            if (!key.verifies(signed, signature.sig)) throw DecisionException("the signature does not verify with the key ${signature.keyId}")
        }
    }

    /**
     * The certificates of the authorities that the verifier trusts, as PEM text: one or more roots or intermediates.
     * A signature must hold the certificate chain of its key (`x5c`). The chain must lead to an authority at the
     * timestamp of the decision (see [CertificateChain.verify]). Then the public key of the leaf certificate, with
     * [algorithm], must verify the signature. The `keyid` has no effect.
     *
     * [algorithm] cannot be an `HS*` algorithm, because a certificate holds a public key, not a secret.
     */
    class Authorities(certificates: String, private val algorithm: SignatureAlgorithm) : Trust {
        private val authorities = CertificateChain.certificates(certificates)

        init {
            if (algorithm in SECRETS) throw DecisionException("a certificate holds a public key, so it cannot verify the secret algorithm $algorithm")
        }

        override fun verify(signature: Envelope.Signature, signed: ByteArray, timestamp: Instant) {
            if (signature.certificates.isEmpty()) throw DecisionException("the signature has no certificate chain")
            val chain = CertificateChain.der(signature.certificates)
            chain.verify(authorities, timestamp)
            if (!Key(chain.leafPem(), algorithm).verifies(signed, signature.sig)) {
                throw DecisionException("the signature does not verify with the key of the certificate ${chain.leaf.subjectX500Principal.name}")
            }
        }

        private companion object {
            val SECRETS = setOf(SignatureAlgorithm.HS256, SignatureAlgorithm.HS384, SignatureAlgorithm.HS512)
        }
    }
}
