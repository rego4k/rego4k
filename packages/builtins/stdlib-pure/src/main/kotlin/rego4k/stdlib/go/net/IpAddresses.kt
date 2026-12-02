package rego4k.stdlib.go.net

// The IP addresses of Go's `net` package: an address has 4 or 16 bytes.

/** The first 12 bytes of an IPv4-mapped IPv6 address. */
internal val v4InV6Prefix = ByteArray(12) { if (it >= 10) 0xff.toByte() else 0 }

/** Go's `IP.To4`: the 4 bytes of an IPv4 address, also of an IPv4-mapped IPv6 address, or null. */
internal fun to4(ip: ByteArray): ByteArray? = when {
    ip.size == 4 -> ip
    ip.size == 16 && ip.copyOfRange(0, 12).contentEquals(v4InV6Prefix) -> ip.copyOfRange(12, 16)
    else -> null
}

/** Go's `IP.String`. It is public, because `net.lookup_ip_addr` in `rego4k-builtins-stdlib-impure` uses it. */
fun ipString(ip: ByteArray): String {
    to4(ip)?.let { b -> return b.joinToString(".") { (it.toInt() and 0xff).toString() } }
    val groups = IntArray(8) { ((ip[2 * it].toInt() and 0xff) shl 8) or (ip[2 * it + 1].toInt() and 0xff) }
    // The longest run of zero groups, with a length of 2 or more, becomes "::". The first run wins a tie.
    var bestStart = -1; var bestLen = 0
    var i = 0
    while (i < 8) {
        if (groups[i] == 0) {
            var j = i
            while (j < 8 && groups[j] == 0) j++
            if (j - i > bestLen && j - i >= 2) { bestStart = i; bestLen = j - i }
            i = j
        } else i++
    }
    val sb = StringBuilder()
    i = 0
    while (i < 8) {
        if (i == bestStart) { sb.append("::"); i += bestLen; continue }
        if (sb.isNotEmpty() && !sb.endsWith(":")) sb.append(':')
        sb.append(Integer.toHexString(groups[i]))
        i++
    }
    return sb.toString()
}

private fun parseV4(s: String): ByteArray? {
    val parts = s.split('.')
    if (parts.size != 4) return null
    val out = ByteArray(4)
    for ((i, p) in parts.withIndex()) {
        if (p.isEmpty() || p.length > 3 || !p.all { it in '0'..'9' }) return null
        if (p.length > 1 && p[0] == '0') return null
        val n = p.toInt()
        if (n > 255) return null
        out[i] = n.toByte()
    }
    return out
}

private fun parseV6(s: String): ByteArray? {
    if (s.isEmpty()) return null
    var str = s
    var tail: ByteArray? = null
    // An embedded IPv4 suffix
    val lastColon = str.lastIndexOf(':')
    if (lastColon >= 0 && str.substring(lastColon + 1).contains('.')) {
        tail = parseV4(str.substring(lastColon + 1)) ?: return null
        str = str.substring(0, lastColon + 1) + "0:0"
    }
    val dbl = str.indexOf("::")
    if (dbl >= 0 && str.indexOf("::", dbl + 1) >= 0) return null
    fun groups(p: String): List<Int>? {
        if (p.isEmpty()) return emptyList()
        return p.split(':').map { g ->
            if (g.isEmpty() || g.length > 4 || !g.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) return null
            g.toInt(16)
        }
    }
    val all: List<Int> = if (dbl >= 0) {
        val head = groups(str.substring(0, dbl)) ?: return null
        val rest = groups(str.substring(dbl + 2)) ?: return null
        if (head.size + rest.size > 7) return null
        head + List(8 - head.size - rest.size) { 0 } + rest
    } else groups(str)?.takeIf { it.size == 8 } ?: return null
    val out = ByteArray(16)
    all.forEachIndexed { i, g -> out[2 * i] = (g shr 8).toByte(); out[2 * i + 1] = g.toByte() }
    if (tail != null) System.arraycopy(tail, 0, out, 12, 4)
    return out
}

/**
 * Go's `netip.ParseAddr` without a zone: 4 bytes for IPv4, 16 bytes for IPv6. `net.ParseIP` and `net.ParseCIDR`
 * reject an address with a zone such as `%eth0`.
 */
internal fun parseAddr(s: String): ByteArray? = when {
    s.contains('%') -> null
    s.contains(':') -> parseV6(s)
    else -> parseV4(s)
}

/**
 * Go's `net.ParseIP`: the address with 16 bytes, or null. It is public, because `net.lookup_ip_addr` in
 * `rego4k-builtins-stdlib-impure` uses it.
 */
fun parseIp(s: String): ByteArray? = parseAddr(s)?.let { if (it.size == 4) v4InV6Prefix + it else it }
