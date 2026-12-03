package rego4k.stdlib.go.x509.verification

import rego4k.stdlib.go.x509.certificates.Certificate
import rego4k.optins.Rego4kVolatile

/**
 * crypto/x509's `CertPool`: certificates in the order of [certificates], without the second copy of a certificate.
 * Go finds a copy by the SHA-224 of the DER. This pool compares the DER.
 */
@Rego4kVolatile class CertPool(certificates: List<Certificate>) {
    private val certificates: List<Certificate> = certificates.fold(ArrayList()) { pool, c ->
        pool.apply { if (none { it.raw.contentEquals(c.raw) }) add(c) }
    }

    fun contains(certificate: Certificate): Boolean = certificates.any { it.raw.contentEquals(certificate.raw) }

    /**
     * crypto/x509's `findPotentialParents`: the certificates with the issuer of [certificate] as their subject. First
     * come the parents with a subject key ID that is the authority key ID of the child. Then come the parents where
     * only one of the two IDs is present. Then come the other parents.
     */
    fun findPotentialParents(certificate: Certificate): List<Certificate> {
        // Go has nil for an absent ID, and nil is equal to an empty ID.
        fun subjectKeyId(c: Certificate) = c.extensions.subjectKeyId ?: ByteArray(0)
        val authorityKeyId = certificate.extensions.authorityKeyId ?: ByteArray(0)
        val (matching, other) = certificates.filter { it.rawSubject.contentEquals(certificate.rawIssuer) }
            .partition { subjectKeyId(it).contentEquals(authorityKeyId) }
        val (oneKeyId, mismatch) = other.partition { subjectKeyId(it).isEmpty() != authorityKeyId.isEmpty() }
        return matching + oneKeyId + mismatch
    }
}
