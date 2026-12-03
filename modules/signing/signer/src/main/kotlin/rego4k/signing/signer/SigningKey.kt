package rego4k.signing.signer

import rego4k.signing.encodings.CanonicalJson
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.certificates.CertificateChain
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.statements.Statement

/**
 * The key that signs decisions or inputs: the private [key], the [keyId] that names it, and the certificate chain of its public
 * key as PEM text, or null. The chain starts with the certificate of the key. The certificates of the authorities that
 * issued it follow, and the root can be left out. Each signature holds the chain (`x5c`), so that a verifier needs only
 * the certificate of a trusted authority (see `Trust.Authorities`). If the first certificate of the chain does not have
 * the public key of [key], the constructor throws a [DecisionException].
 *
 * ```
 * SigningKey("decisions-2026", Key(File("leaf.key").readText(), SignatureAlgorithm.ES256), File("chain.pem").readText())
 * ```
 */
class SigningKey(val keyId: String, val key: Key, certificateChain: String?) {
    /** The DER form of each certificate of the chain, or no certificates. */
    val certificates: List<ByteArray> = certificateChain?.let { pem ->
        val chain = CertificateChain.pem(pem)
        val probe = "rego4k".toByteArray()
        if (!Key(chain.leafPem(), key.algorithm).verifies(probe, key.sign(probe))) {
            throw DecisionException("the certificate chain does not start with the certificate of the key")
        }
        chain.der()
    }.orEmpty()

    /**
     * The JSON text of a DSSE envelope that signs [statement]. The payload is the canonical JSON form of the statement.
     * The signature covers its PAE, and has the [keyId] and the [certificates].
     */
    fun sign(statement: Statement): String {
        val unsigned = Envelope(Statement.PAYLOAD_TYPE, CanonicalJson.write(statement.toValue()).toByteArray(), emptyList())
        return Envelope(unsigned.payloadType, unsigned.payload, listOf(Envelope.Signature(keyId, key.sign(unsigned.pae()), certificates))).json()
    }
}
