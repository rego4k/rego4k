package rego4k.stdlib.go.net

import rego4k.stdlib.go.GoStrconv
import rego4k.optins.Rego4kVolatile

/** An error of Go's `netip.ParseAddr`, with Go's message, for example `ParseAddr("zz"): unable to parse IP`. */
@Rego4kVolatile class ParseAddrError(message: String) : Exception(message)

/**
 * Go's `netip.ParseAddr`: the 4 bytes of an IPv4 address, or the 16 bytes of an IPv6 address. An IPv6 address can
 * have a zone after a `%`. The function does not give the zone. [s] is a byte text: it has one char for each byte.
 */
@Rego4kVolatile fun parseAddr(s: String): ByteArray {
    for (c in s) {
        when (c) {
            '.' -> return ByteArray(4).also { parseIpv4Fields(s, 0, s.length, it, 0) }
            ':' -> return parseIpv6(s)
            '%' -> throw parseAddrError(s, "missing IPv6 address")
        }
    }
    throw parseAddrError(s, "unable to parse IP")
}

/** The error of [input] with Go's message: the [message], and the unparsed part [at] if it is not empty. */
private fun parseAddrError(input: String, message: String, at: String = ""): ParseAddrError {
    val text = "ParseAddr(${quote(input)}): $message"
    return ParseAddrError(if (at.isEmpty()) text else "$text (at ${quote(at)})")
}

private fun quote(s: String): String = GoStrconv.quote(s.toByteArray(Charsets.ISO_8859_1))

/** Go's `parseIPv4Fields`: reads the IPv4 address in [input] from [start] to [end] into [ip] at [offset]. */
private fun parseIpv4Fields(input: String, start: Int, end: Int, ip: ByteArray, offset: Int) {
    val s = input.substring(start, end)
    var value = 0
    var field = 0
    var digits = 0
    for ((i, c) in s.withIndex()) {
        when {
            c in '0'..'9' -> {
                if (digits == 1 && value == 0) throw parseAddrError(input, "IPv4 field has octet with leading zero")
                value = value * 10 + (c - '0')
                digits++
                if (value > 255) throw parseAddrError(input, "IPv4 field has value >255")
            }
            c == '.' -> {
                if (i == 0 || i == s.length - 1 || s[i - 1] == '.') {
                    throw parseAddrError(input, "IPv4 field must have at least one digit", s.substring(i))
                }
                if (field == 3) throw parseAddrError(input, "IPv4 address too long")
                ip[offset + field++] = value.toByte()
                value = 0
                digits = 0
            }
            else -> throw parseAddrError(input, "unexpected character", s.substring(i))
        }
    }
    if (field < 3) throw parseAddrError(input, "IPv4 address too short")
    ip[offset + 3] = value.toByte()
}

/** Go's `parseIPv6`, with the same order of checks, so that the first error is Go's error. */
private fun parseIpv6(input: String): ByteArray {
    var s = input
    val percent = s.indexOf('%')
    var zone = ""
    if (percent != -1) {
        zone = s.substring(percent + 1)
        s = s.substring(0, percent)
        if (zone.isEmpty()) throw parseAddrError(input, "zone must be a non-empty string")
    }
    val ip = ByteArray(16)
    var ellipsis = -1
    if (s.startsWith("::")) {
        ellipsis = 0
        s = s.substring(2)
        if (s.isEmpty()) return ip
    }
    var i = 0
    while (i < 16) {
        var off = 0
        var acc = 0
        while (off < s.length) {
            val digit = Character.digit(s[off], 16)
            if (digit < 0 || s[off].code >= 0x80) break
            acc = (acc shl 4) + digit
            if (off > 3) throw parseAddrError(input, "each group must have 4 or less digits", s)
            if (acc > 0xffff) throw parseAddrError(input, "IPv6 field has value >=2^16", s)
            off++
        }
        if (off == 0) throw parseAddrError(input, "each colon-separated field must have at least one digit", s)
        if (off < s.length && s[off] == '.') {
            if (ellipsis < 0 && i != 12) throw parseAddrError(input, "embedded IPv4 address must replace the final 2 fields of the address", s)
            if (i + 4 > 16) throw parseAddrError(input, "too many hex fields to fit an embedded IPv4 at the end of the address", s)
            val end = if (zone.isEmpty()) input.length else input.length - zone.length - 1
            parseIpv4Fields(input, end - s.length, end, ip, i)
            s = ""
            i += 4
            break
        }
        ip[i] = (acc shr 8).toByte()
        ip[i + 1] = acc.toByte()
        i += 2
        s = s.substring(off)
        if (s.isEmpty()) break
        if (s[0] != ':') throw parseAddrError(input, "unexpected character, want colon", s)
        if (s.length == 1) throw parseAddrError(input, "colon must be followed by more characters", s)
        s = s.substring(1)
        if (s[0] == ':') {
            if (ellipsis >= 0) throw parseAddrError(input, "multiple :: in address", s)
            ellipsis = i
            s = s.substring(1)
            if (s.isEmpty()) break
        }
    }
    if (s.isNotEmpty()) throw parseAddrError(input, "trailing garbage after address", s)
    if (i < 16) {
        if (ellipsis < 0) throw parseAddrError(input, "address string too short")
        val n = 16 - i
        for (j in i - 1 downTo ellipsis) ip[j + n] = ip[j]
        ip.fill(0, ellipsis, ellipsis + n)
    } else if (ellipsis >= 0) {
        throw parseAddrError(input, "the :: must expand to at least one field of zeros")
    }
    return ip
}
