package rego4k.decisions

import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.algorithms.SignatureEncoding

/**
 * A key that signs or verifies decisions, with the same algorithms and key formats as bundle signing.
 * [text] is a PEM key or certificate (see `Pem`), or the secret for an `HS*` algorithm. To sign, it is a private key or
 * a secret. To verify, it is a public key, a certificate, a private key or a secret.
 *
 * An ECDSA signature has the DER form, as in cosign and the other DSSE tools. It does not have the JWS form.
 */
data class Key(val text: String, val algorithm: SignatureAlgorithm) {
    internal fun sign(data: ByteArray): ByteArray = algorithm.sign(text, data, SignatureEncoding.DER)

    internal fun verifies(data: ByteArray, signature: ByteArray): Boolean = algorithm.verify(text, data, signature, SignatureEncoding.DER)
}
