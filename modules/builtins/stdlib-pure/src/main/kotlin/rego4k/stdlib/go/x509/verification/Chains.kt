package rego4k.stdlib.go.x509.verification

import rego4k.stdlib.go.x509.certificates.Certificate
import java.time.Instant
import rego4k.optins.Rego4kVolatile

/** crypto/x509's `maxChainSignatureChecks`: the number of parents that one verification can examine. */
private const val MAX_CHAIN_SIGNATURE_CHECKS = 100

/** The kind of a certificate in a chain, for crypto/x509's `isValid`. */
@Rego4kVolatile enum class CertificateType { LEAF, INTERMEDIATE, ROOT }

/**
 * crypto/x509's `isValid`: true if the [certificate] has no unhandled critical extension, is valid at the [time],
 * and can be a certificate of the [type] after the [currentChain]. An intermediate must be a CA. The path length of
 * the certificate limits the intermediates under it.
 */
@Rego4kVolatile fun isValid(certificate: Certificate, type: CertificateType, currentChain: List<Certificate>, time: Instant): Boolean {
    val extensions = certificate.extensions
    if (extensions.unhandledCriticalExtensions.isNotEmpty()) return false
    if (currentChain.isNotEmpty() && !currentChain.last().rawIssuer.contentEquals(certificate.rawSubject)) return false
    if (time.isBefore(certificate.notBefore) || time.isAfter(certificate.notAfter)) return false
    if (type == CertificateType.INTERMEDIATE && (!extensions.basicConstraintsValid || !extensions.isCA)) return false
    val maxPathLen = extensions.maxPathLen
    return !(extensions.basicConstraintsValid && maxPathLen != null && maxPathLen >= 0 && currentChain.size - 1 > maxPathLen)
}

/**
 * crypto/x509's `alreadyInChain`: true if a certificate of the [chain] has the subject, the public key and the subject
 * alternative names of the [candidate]. As in Go, the search stops with false at the first certificate with the same
 * subject and key where only one of the two certificates has subject alternative names.
 */
private fun alreadyInChain(candidate: Certificate, chain: List<Certificate>): Boolean {
    val candidateNames = candidate.extensions.subjectAltNames?.raw
    for (c in chain) {
        if (!candidate.rawSubject.contentEquals(c.rawSubject) || !candidate.rawSubjectPublicKeyInfo.contentEquals(c.rawSubjectPublicKeyInfo)) continue
        val names = c.extensions.subjectAltNames?.raw
        if (candidateNames == null && names == null) return true
        if (candidateNames == null || names == null) return false
        if (candidateNames.contentEquals(names)) return true
    }
    return false
}

/**
 * crypto/x509's `buildChains`: the chains from the last certificate of [currentChain] to a root. Go examines the
 * parents in the roots, then the parents in the intermediates, each in the order of `findPotentialParents`. After
 * [MAX_CHAIN_SIGNATURE_CHECKS] parents in all, Go stops and keeps the chains that it found.
 */
@Rego4kVolatile class ChainBuilder(private val roots: CertPool, private val intermediates: CertPool, private val time: Instant) {
    private var signatureChecks = 0

    fun buildChains(currentChain: List<Certificate>): List<List<Certificate>> {
        val certificate = currentChain.last()
        val chains = ArrayList<List<Certificate>>()
        val candidates = roots.findPotentialParents(certificate).map { it to CertificateType.ROOT } +
            intermediates.findPotentialParents(certificate).map { it to CertificateType.INTERMEDIATE }
        for ((candidate, type) in candidates) {
            if (++signatureChecks > MAX_CHAIN_SIGNATURE_CHECKS) break
            if (candidate.publicKey == null || alreadyInChain(candidate, currentChain)) continue
            if (!checkSignatureFrom(certificate, candidate) || !isValid(candidate, type, currentChain, time)) continue
            when (type) {
                CertificateType.ROOT -> chains += currentChain + candidate
                else -> chains += buildChains(currentChain + candidate)
            }
        }
        return chains
    }
}
