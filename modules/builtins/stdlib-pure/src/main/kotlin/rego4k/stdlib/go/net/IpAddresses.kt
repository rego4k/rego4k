package rego4k.stdlib.go.net

import rego4k.optins.Rego4kVolatile

// The IP addresses of Go's `net` package: an address has 4 or 16 bytes.

/**
 * The first 12 bytes of an IPv4-mapped IPv6 address. It is internal, because it is a mutable array: a change from
 * outside breaks each IPv4-mapped address.
 */
internal val v4InV6Prefix = ByteArray(12) { if (it >= 10) 0xff.toByte() else 0 }

/** Go's `IP.To4`: the 4 bytes of an IPv4 address, also of an IPv4-mapped IPv6 address, or null. */
@Rego4kVolatile fun to4(ip: ByteArray): ByteArray? = when {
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

/**
 * Go's `netip.ParseAddr` for an address without a zone, as `net.ParseIP` and `net.ParseCIDR` read it: 4 bytes for IPv4,
 * 16 bytes for IPv6, or null. These functions reject an address with a zone such as `%eth0`.
 */
@Rego4kVolatile fun parseAddrWithoutZone(s: String): ByteArray? =
    if (s.contains('%')) null else try { parseAddr(s) } catch (e: ParseAddrError) { null }

/**
 * Go's `netip.ParseAddr`, or null. Only an IPv6 address can have a zone, for example `fe80::1%eth0`. The result does
 * not have the zone.
 */
@Rego4kVolatile fun parseAddrWithZone(s: String): ByteArray? = try { parseAddr(s) } catch (e: ParseAddrError) { null }

/** Go's `IP.To16`: the 16 bytes of an address of 4 or 16 bytes. */
@Rego4kVolatile fun to16(ip: ByteArray): ByteArray = if (ip.size == 4) v4InV6Prefix + ip else ip

/**
 * Go's `net.ParseIP`: the address with 16 bytes, or null. It is public, because `net.lookup_ip_addr` in
 * `rego4k-builtins-stdlib-impure` uses it.
 */
fun parseIp(s: String): ByteArray? = parseAddrWithoutZone(s)?.let(::to16)
