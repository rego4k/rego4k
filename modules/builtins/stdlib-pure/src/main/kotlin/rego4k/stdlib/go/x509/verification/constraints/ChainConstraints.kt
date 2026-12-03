package rego4k.stdlib.go.x509.verification.constraints

import rego4k.stdlib.go.net.parseAddrWithZone
import rego4k.stdlib.go.x509.certificates.Certificate
import rego4k.stdlib.go.x509.certificates.Mailbox
import rego4k.stdlib.go.x509.certificates.parseRfc2821Mailbox
import rego4k.stdlib.go.x509.domainNameValid
import rego4k.optins.Rego4kVolatile

/** The permitted and the excluded constraints of one kind of name. A null set has no effect. */
private class ConstraintPair<V>(val permitted: Constraints<V>?, val excluded: Constraints<V>?) {
    /** crypto/x509's `checkConstraints`: true if a permitted constraint matches (when there are any), and no excluded constraint. */
    fun allows(name: V): Boolean = permitted?.matches(name) != false && excluded?.matches(name) != true
}

/** crypto/x509's `chainConstraints`: the name constraints of one certificate of a chain. */
private class CertificateConstraints(certificate: Certificate) {
    private val constraints = certificate.extensions.nameConstraints!!
    private val ip = ConstraintPair(ipConstraints(constraints.permitted.ipRanges), ipConstraints(constraints.excluded.ipRanges))
    private val dns = ConstraintPair(dnsConstraints(constraints.permitted.dnsDomains, true), dnsConstraints(constraints.excluded.dnsDomains, false))
    private val uri = ConstraintPair(dnsConstraints(constraints.permitted.uriDomains, true), dnsConstraints(constraints.excluded.uriDomains, false))
    private val email =
        ConstraintPair(emailConstraints(constraints.permitted.emailAddresses, true), emailConstraints(constraints.excluded.emailAddresses, false))

    /** crypto/x509's `chainConstraints.check`: a name that is not a valid domain name is an error. */
    fun allows(dnsNames: List<String>, uriDomains: List<String>, emails: List<Mailbox>, ips: List<ByteArray>): Boolean =
        ips.all(ip::allows) &&
            dnsNames.all { domainNameValid(it, false) && dns.allows(it) } &&
            uriDomains.all { domainNameValid(it, false) && uri.allows(it) } &&
            emails.all { domainNameValid(it.domain, false) && email.allows(it) }
}

/**
 * crypto/x509's `checkChainConstraints`: true if the names of each certificate with a subject alternative name
 * extension obey the name constraints of each certificate after it in the [chain]. The chain has the leaf first.
 */
@Rego4kVolatile fun checkChainConstraints(chain: List<Certificate>): Boolean {
    val constrained = chain.withIndex().filter { it.value.extensions.nameConstraints != null }
        .map { (index, certificate) -> index to CertificateConstraints(certificate) }
    if (constrained.isEmpty()) return true
    for ((i, certificate) in chain.withIndex()) {
        val names = certificate.extensions.subjectAltNames ?: continue
        val applicable = constrained.filter { (index, _) -> index > i }.map { it.second }
        if (applicable.isEmpty()) return true
        val uriDomains = names.uris.map { uriDomain(it.host.value) ?: return false }
        val emails = names.emailAddresses.map { email -> parseRfc2821Mailbox(email)?.let { Mailbox(it.local, it.domain.lowercase()) } ?: return false }
        if (!applicable.all { it.allows(names.dnsNames, uriDomains, emails, names.ipAddresses) }) return false
    }
    return true
}

/**
 * The domain of a URI, as crypto/x509's `parseURIs` finds it in the [host] of the URI, or null for an error. The host
 * must not be empty and must not be an IP address. Go removes a port, but then does not change the case of the host.
 */
private fun uriDomain(host: String): String? {
    var domain = host.lowercase()
    if (domain.isEmpty()) return null
    if (':' in domain && !domain.endsWith("]")) domain = splitHostPort(host) ?: return null
    if (parseAddrWithZone(domain) != null || domain.startsWith("[") && domain.endsWith("]")) return null
    return domain
}

/** Go's `net.SplitHostPort`: the host of `host:port` or `[host]:port`, or null for an error. */
private fun splitHostPort(hostPort: String): String? {
    val i = hostPort.lastIndexOf(':')
    if (i < 0) return null
    val host: String
    var j = 0
    var k = 0
    if (hostPort[0] == '[') {
        val end = hostPort.indexOf(']')
        if (end < 0 || end + 1 != i) return null
        host = hostPort.substring(1, end)
        j = 1
        k = end + 1
    } else {
        host = hostPort.substring(0, i)
        if (':' in host) return null
    }
    if ('[' in hostPort.substring(j) || ']' in hostPort.substring(k)) return null
    return host
}
