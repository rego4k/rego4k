package rego4k.signing.verifier.certificates

import rego4k.signing.verifier.errors.DecisionException
import java.security.GeneralSecurityException
import java.security.cert.CertPathBuilder
import java.security.cert.CertStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.CollectionCertStoreParameters
import java.security.cert.PKIXBuilderParameters
import java.security.cert.TrustAnchor
import java.security.cert.X509CertSelector
import java.security.cert.X509Certificate
import java.time.Instant
import java.util.Base64
import java.util.Date

/**
 * A certificate chain: the [leaf] certificate of a key, then the certificates of the authorities that issued it, as in
 * the `x5c` header of a JWS (RFC 7515). The chain can end with a root certificate, or before it.
 */
class CertificateChain(val certificates: List<X509Certificate>) {
    init {
        if (certificates.isEmpty()) throw DecisionException("a certificate chain has no certificates")
    }

    /** The certificate of the key. */
    val leaf: X509Certificate get() = certificates.first()

    /** The DER form of each certificate, as the `x5c` of a signature holds them. */
    fun der(): List<ByteArray> = certificates.map { it.encoded }

    /** The PEM form of the [leaf], to verify a signature with its public key. */
    fun leafPem(): String = "-----BEGIN CERTIFICATE-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(leaf.encoded) +
        "\n-----END CERTIFICATE-----\n"

    /**
     * Checks that the [leaf] can sign at [timestamp], and that the chain leads to one of the [authorities] at [timestamp].
     * If not, this function throws a [DecisionException]. The checks are:
     * 1. The key usage of the leaf, if it has one, has `digitalSignature`.
     * 2. The extended key usage of the leaf, if it has one, has `codeSigning` or `anyExtendedKeyUsage`, as cosign
     *    requires. Thus a certificate for a TLS server cannot sign a decision.
     * 3. The JDK builds a certification path (PKIX, RFC 5280) from the leaf to an authority, with the certificates of
     *    the chain. Each certificate of the path must be valid at [timestamp]. Each authority in the path must be a CA
     *    with the key usage `keyCertSign`. The check does not examine revocation.
     *
     * An authority can be a root or an intermediate certificate. A trusted authority is valid at each time.
     */
    fun verify(authorities: List<X509Certificate>, timestamp: Instant) {
        val leaf = leaf
        // The JDK parses a certificate extension only when the code reads it. Thus a corrupt extension of a tampered
        // certificate throws here, not where `der` makes the chain. The catch gives a DecisionException, not a crash.
        val name = runCatching { leaf.subjectX500Principal.name }.getOrDefault("a certificate")
        try {
            if (leaf.keyUsage?.get(DIGITAL_SIGNATURE) == false) throw DecisionException("the key usage of the certificate $name has no digitalSignature")
            val extended = leaf.extendedKeyUsage
            if (extended != null && CODE_SIGNING !in extended && ANY_EXTENDED_KEY_USAGE !in extended) {
                throw DecisionException("the extended key usage of the certificate $name has no codeSigning")
            }
            val parameters = PKIXBuilderParameters(authorities.map { TrustAnchor(it, null) }.toSet(), X509CertSelector().apply { certificate = leaf }).apply {
                date = Date.from(timestamp)
                isRevocationEnabled = false
                addCertStore(CertStore.getInstance("Collection", CollectionCertStoreParameters(certificates)))
            }
            CertPathBuilder.getInstance("PKIX").build(parameters)
        } catch (e: GeneralSecurityException) {
            throw DecisionException("the certificate chain of $name does not lead to a trusted authority at $timestamp: ${e.message}", e)
        }
    }

    companion object {
        private const val DIGITAL_SIGNATURE = 0
        private const val CODE_SIGNING = "1.3.6.1.5.5.7.3.3"
        private const val ANY_EXTENDED_KEY_USAGE = "2.5.29.37.0"

        /** The chain in the PEM [text]: one or more `CERTIFICATE` blocks, the leaf first. */
        fun pem(text: String): CertificateChain = CertificateChain(certificates(text))

        /** The chain of the DER [certificates], the leaf first. */
        fun der(certificates: List<ByteArray>): CertificateChain =
            CertificateChain(read { factory -> certificates.map { factory.generateCertificate(it.inputStream()) as X509Certificate } })

        /** The certificates in the PEM [text]: one or more `CERTIFICATE` blocks. */
        fun certificates(text: String): List<X509Certificate> =
            read { factory -> factory.generateCertificates(text.byteInputStream()).map { it as X509Certificate } }

        private fun read(certificates: (CertificateFactory) -> List<X509Certificate>): List<X509Certificate> = try {
            certificates(CertificateFactory.getInstance("X.509"))
        } catch (e: CertificateException) {
            throw DecisionException("a certificate is not valid: ${e.message}", e)
        }
    }
}
