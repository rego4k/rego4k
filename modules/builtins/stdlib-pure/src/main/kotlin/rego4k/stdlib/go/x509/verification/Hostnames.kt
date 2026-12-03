package rego4k.stdlib.go.x509.verification

import rego4k.stdlib.go.net.parseAddrWithZone
import rego4k.stdlib.go.net.to16
import rego4k.stdlib.go.x509.certificates.Certificate
import rego4k.optins.Rego4kVolatile

/**
 * crypto/x509's `VerifyHostname`: true if the certificate is valid for the [host]. An IP address, also in brackets,
 * must be an IP address of the certificate. Else a DNS name of the certificate must match the host. A wildcard
 * `*` matches the first label. Go does not read the common name.
 */
@Rego4kVolatile fun verifyHostname(certificate: Certificate, host: String): Boolean {
    val names = certificate.extensions.subjectAltNames
    val candidateIp = if (host.length >= 3 && host.first() == '[' && host.last() == ']') host.substring(1, host.length - 1) else host
    parseAddrWithZone(candidateIp)?.let { ip ->
        return names?.ipAddresses.orEmpty().any { to16(it).contentEquals(to16(ip)) }
    }
    val candidateName = toLowerCaseAscii(host)
    val validCandidateName = validHostname(candidateName, isPattern = false)
    val hostParts = splitHostname(candidateName)
    return names?.dnsNames.orEmpty().any { match ->
        if (validCandidateName && validHostname(match, isPattern = true)) matchHostnames(match, hostParts) else matchExactly(match, candidateName)
    }
}

/** crypto/x509's `validHostname`: labels of letters, digits, `-` (not first) and `_`. A [isPattern] can start with the label `*`. */
private fun validHostname(name: String, isPattern: Boolean): Boolean {
    val host = if (isPattern) name else name.removeSuffix(".")
    if (host.isEmpty() || host == "*") return false
    return host.split('.').withIndex().all { (i, part) ->
        part.isNotEmpty() && (isPattern && i == 0 && part == "*" ||
            part.withIndex().all { (j, c) -> c in 'a'..'z' || c in '0'..'9' || c in 'A'..'Z' || c == '-' && j != 0 || c == '_' })
    }
}

private fun matchExactly(a: String, b: String): Boolean =
    a != "" && a != "." && b != "" && b != "." && toLowerCaseAscii(a) == toLowerCaseAscii(b)

private fun matchHostnames(pattern: String, hostParts: List<String>): Boolean {
    val lowerPattern = toLowerCaseAscii(pattern)
    if (lowerPattern.isEmpty() || hostParts.isEmpty()) return false
    val patternParts = lowerPattern.split('.')
    if (patternParts.size != hostParts.size) return false
    return patternParts.indices.all { i -> i == 0 && patternParts[i] == "*" || patternParts[i] == hostParts[i] }
}

private fun splitHostname(host: String): List<String> = toLowerCaseAscii(host.removeSuffix(".")).split('.')

private fun toLowerCaseAscii(s: String): String = String(CharArray(s.length) { s[it].let { c -> if (c in 'A'..'Z') c + 32 else c } })
