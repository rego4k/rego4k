package rego4k.stdlib.go.x509.verification.constraints

import rego4k.stdlib.go.x509.certificates.IpNet
import rego4k.stdlib.go.x509.certificates.Mailbox
import rego4k.stdlib.go.x509.certificates.parseRfc2821Mailbox
import rego4k.optins.Rego4kVolatile

/** A set of constraints of one kind of name. */
@Rego4kVolatile fun interface Constraints<V> {
    /** True if a constraint of the set matches the [name]. */
    fun matches(name: V): Boolean
}

/**
 * crypto/x509's `nameConstraintsSet`: the constraints in the order of [compare], without a constraint that the
 * constraint before it [covers]. A search does a binary search, then tests the constraint before the position.
 */
private class SortedConstraints<T>(constraints: List<T>, compare: Comparator<T>, covers: (T, T) -> Boolean) {
    val set: List<T> = constraints.sortedWith(compare).fold(ArrayList()) { kept, c ->
        kept.apply { if (isEmpty() || !covers(last(), c)) add(c) }
    }

    fun <V> search(name: V, compare: (T, V) -> Int, matches: (T, V) -> Boolean): Boolean {
        // Go's `slices.BinarySearchFunc`: the first position with a constraint that is not below the name.
        var low = 0
        var high = set.size
        while (low < high) {
            val middle = (low + high) / 2
            if (compare(set[middle], name) < 0) low = middle + 1 else high = middle
        }
        if (low < set.size && compare(set[low], name) == 0) return true
        return matches(set[maxOf(low - 1, 0)], name)
    }
}

/** Go's `bytes.Compare`. */
private fun compareBytes(a: ByteArray, b: ByteArray): Int {
    for (i in 0 until minOf(a.size, b.size)) {
        val c = (a[i].toInt() and 0xff).compareTo(b[i].toInt() and 0xff)
        if (c != 0) return c
    }
    return a.size.compareTo(b.size)
}

/** Go's `IPNet.Contains` for a network and an address of 4 or 16 bytes, without IPv4-mapped IPv6 addresses. */
private fun IpNet.contains(address: ByteArray): Boolean =
    address.size == ip.size && address.indices.all { i -> ip[i].toInt() and mask[i].toInt() == address[i].toInt() and mask[i].toInt() }

/** crypto/x509's `newIPNetConstraints`: a sorted set of the IPv4 networks, and one of the IPv6 networks. */
@Rego4kVolatile fun ipConstraints(networks: List<IpNet>): Constraints<ByteArray>? {
    if (networks.isEmpty()) return null
    fun set(networks: List<IpNet>) = networks.takeIf { it.isNotEmpty() }?.let { list ->
        SortedConstraints(list, { a, b -> compareBytes(a.ip, b.ip).takeIf { it != 0 } ?: compareBytes(a.mask, b.mask) }) { a, b ->
            val broadcast = ByteArray(b.ip.size) { (b.ip[it].toInt() or b.mask[it].toInt().inv()).toByte() }
            a.contains(b.ip) && a.contains(broadcast)
        }
    }
    val masked = networks.map { n -> IpNet(ByteArray(n.ip.size) { (n.ip[it].toInt() and n.mask[it].toInt()).toByte() }, n.mask) }
    val v4 = set(masked.filter { it.ip.size == 4 })
    val v6 = set(masked.filter { it.ip.size == 16 })
    return Constraints { address ->
        (if (address.size == 4) v4 else v6)?.search(address, { c, a -> compareBytes(c.ip, a) }) { c, a -> c.contains(a) } ?: false
    }
}

/**
 * crypto/x509's `dnsHasSuffix`: true if [name] is the [constraint], or ends with it after a period, without case.
 * The constraints and the names have only ASCII characters.
 */
private fun dnsHasSuffix(constraint: String, name: String): Boolean {
    if (constraint.length > name.length || !name.endsWith(constraint, ignoreCase = true)) return false
    return constraint[0] == '.' || name.length == constraint.length || name[name.length - constraint.length - 1] == '.'
}

/** crypto/x509's `dnsCompare`: a comparison of the reversed names, without case. A period is below all characters. */
private fun dnsCompare(a: String, b: String): Int {
    fun key(c: Char): Int = if (c == '.') 0 else if (c in 'A'..'Z') c.code + 32 else c.code
    var i = a.length - 1
    var j = b.length - 1
    while (i >= 0 && j >= 0) {
        val c = key(a[i]).compareTo(key(b[j]))
        if (c != 0) return c
        i--
        j--
    }
    return i.compareTo(j)
}

/** crypto/x509's `trimFirstLabel`: the name from its first period, or empty. */
private fun trimFirstLabel(name: String): String = name.indexOf('.').let { if (it < 0) "" else name.substring(it) }

/**
 * crypto/x509's `newDNSConstraints`. An empty constraint matches all names. An excluded constraint also matches a
 * wildcard name that has the parent domain of the constraint.
 */
@Rego4kVolatile fun dnsConstraints(constraints: List<String>, permitted: Boolean): Constraints<String>? {
    if (constraints.isEmpty()) return null
    if (constraints.any { it.isEmpty() }) return Constraints { true }
    val set = SortedConstraints(constraints, ::dnsCompare, ::dnsHasSuffix)
    val parentDomains = if (permitted) emptySet() else set.set.map { trimFirstLabel(it.lowercase()) }.filter { it.isNotEmpty() }.toSet()
    return Constraints { name ->
        set.search(name, ::dnsCompare, ::dnsHasSuffix) || name.startsWith('*') && trimFirstLabel(name.lowercase()) in parentDomains
    }
}

/** crypto/x509's `newEmailConstraints`: a constraint with `@` is one mailbox, else it is a domain. */
@Rego4kVolatile fun emailConstraints(constraints: List<String>, permitted: Boolean): Constraints<Mailbox>? {
    if (constraints.isEmpty()) return null
    val (mailboxes, domains) = constraints.partition { '@' in it }
    val fullEmails = mailboxes.mapNotNull { parseRfc2821Mailbox(it) }.map { it.local to it.domain.lowercase() }.toSet()
    val domainConstraints = dnsConstraints(domains, permitted)
    return Constraints { mailbox -> (mailbox.local to mailbox.domain) in fullEmails || domainConstraints?.matches(mailbox.domain) ?: false }
}
