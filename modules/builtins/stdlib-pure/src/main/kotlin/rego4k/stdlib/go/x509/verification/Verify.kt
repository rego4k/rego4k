package rego4k.stdlib.go.x509.verification

import rego4k.stdlib.go.x509.certificates.Certificate
import rego4k.stdlib.go.x509.verification.constraints.checkChainConstraints
import java.security.MessageDigest
import java.time.Instant
import rego4k.optins.Rego4kVolatile

/** Go's `ExtKeyUsageAny`. */
private const val EXT_KEY_USAGE_ANY = 0

/** Go's `ExtKeyUsageServerAuth`. */
private const val EXT_KEY_USAGE_SERVER_AUTH = 1

/**
 * The fields of Go's `x509.VerifyOptions` that OPA sets: the host name for the leaf (no check if it is empty), the
 * time of the verification, and the extended key usages (Go's `ExtKeyUsage` values) that the chain must allow.
 * Go 1.27 does not use `MaxConstraintComparisions`.
 */
@Rego4kVolatile class VerifyOptions(val dnsName: String, val currentTime: Instant, val keyUsages: List<Int>)

/**
 * crypto/x509's `Certificate.Verify` of Go 1.27.4 on Linux: the chains from the [leaf] to a certificate of the [roots],
 * through the [intermediates]. Each chain has the leaf first. The list is empty if Go gives an error.
 */
@Rego4kVolatile fun verify(leaf: Certificate, roots: CertPool, intermediates: CertPool, options: VerifyOptions): List<List<Certificate>> {
    if (!isValid(leaf, CertificateType.LEAF, emptyList(), options.currentTime)) return emptyList()
    if (options.dnsName.isNotEmpty() && !verifyHostname(leaf, options.dnsName)) return emptyList()
    val candidateChains = if (roots.contains(leaf)) listOf(listOf(leaf)) else ChainBuilder(roots, intermediates, options.currentTime).buildChains(listOf(leaf))
    val anyKeyUsage = EXT_KEY_USAGE_ANY in options.keyUsages
    val keyUsages = options.keyUsages.ifEmpty { listOf(EXT_KEY_USAGE_SERVER_AUTH) }
    return candidateChains.filter { chain ->
        policiesValid(chain) && (anyKeyUsage || checkChainForKeyUsage(chain, keyUsages)) && checkChainConstraints(chain) &&
            !containsDistrustedSpkiHash(chain)
    }
}

/**
 * crypto/x509's `checkChainForKeyUsage`: true if one of the [keyUsages] is in the extended key usages of each
 * certificate of the [chain]. A certificate without extended key usages, or with the usage "any", allows each usage.
 */
private fun checkChainForKeyUsage(chain: List<Certificate>, keyUsages: List<Int>): Boolean {
    val remaining = keyUsages.toMutableList()
    for (cert in chain.asReversed()) {
        val usages = cert.extensions.extKeyUsage
        if (usages.isEmpty() && cert.extensions.unknownExtKeyUsage.isEmpty() || EXT_KEY_USAGE_ANY in usages) continue
        remaining.retainAll(usages)
        if (remaining.isEmpty()) return false
    }
    return true
}

/** The SHA-256 hashes of the public keys that Go distrusts (`distrustedSPKIHashes`). */
private val distrustedSpkiHashes = setOf(
    "ebed6475c2c2d80fcb199f3fe8dd6e6b3ce60b77eb15d4e42c3dec0c6f5b5105", "49dd353dc2b919a3770645117d0e60c16115e7d1bc259eefe734b00ea434fe5f",
    "e0254c7fcdc265e2f0f8a428dabb75ab4ae039b4872d62f5ee57f0877d5a8a41", "5c0660a2b164910d8ff589c18e14552e9e0ec237dcefe2cb736d41a4811f81a0",
    "43bffa19d6ef651451f6841e019931e96f6f2eaeff28ab4b6f1ce4576de2717b", "63ecefee431d49523bc1136c4e72d0206a477086caf606cd5cf025686c109cf8",
    "ec4ffa1ad0ac88081314b7aaffef6a91f97cd57291bb5ba686c5415f5eb4f6b6", "92c063d67e8f14db71d288e11266ffdaf69cbf115f7bab14f3bc2f68d25e0e30",
)

private fun containsDistrustedSpkiHash(chain: List<Certificate>): Boolean = chain.any { c ->
    MessageDigest.getInstance("SHA-256").digest(c.rawSubjectPublicKeyInfo).joinToString("") { "%02x".format(it) } in distrustedSpkiHashes
}
