package rego4k.stdlib.go.x509.certificates

import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.go.asn1.DerReader
import rego4k.stdlib.go.asn1.Tags
import rego4k.stdlib.go.net.ipString
import rego4k.stdlib.go.net.parseIp
import rego4k.stdlib.go.net.to4
import rego4k.stdlib.go.x509.X509Error
import rego4k.stdlib.go.x509.bytesValue
import rego4k.stdlib.go.x509.domainNameValid
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/** Go's `net.IPNet`: an IP address and a mask of the same length, 4 or 16 bytes. */
@Rego4kVolatile class IpNet(val ip: ByteArray, val mask: ByteArray) {
    /** The JSON of Go's `net.IPNet`. */
    val value: Value get() = Obj.of("IP" to Str(ipString(ip)), "Mask" to bytesValue(mask))
}

/** The names of the permitted or the excluded subtrees. */
@Rego4kVolatile class Subtrees(val dnsDomains: List<String>, val ipRanges: List<IpNet>, val emailAddresses: List<String>, val uriDomains: List<String>)

/** A name constraints extension. [unhandled] is true if a subtree has a kind of name that Go does not handle. */
@Rego4kVolatile class NameConstraints(val permitted: Subtrees, val excluded: Subtrees, val critical: Boolean, val unhandled: Boolean)

/** crypto/x509's `parseNameConstraintsExtension` (RFC 5280, 4.2.1.10). */
@Rego4kVolatile fun parseNameConstraints(value: ByteArray, critical: Boolean): NameConstraints {
    fun invalid(): Nothing = throw X509Error("x509: invalid NameConstraints extension")
    val outer = DerReader(value)
    val toplevel = DerReader(outer.read(Tags.SEQUENCE) ?: invalid())
    if (!outer.isEmpty) invalid()
    val permitted = if (toplevel.peek(0xa0)) toplevel.read(0xa0) ?: invalid() else null
    val excluded = if (toplevel.peek(0xa1)) toplevel.read(0xa1) ?: invalid() else null
    if (!toplevel.isEmpty) invalid()
    if (permitted.orEmpty().isEmpty() && excluded.orEmpty().isEmpty()) throw X509Error("x509: empty name constraints extension")
    var unhandled = false
    fun subtrees(der: ByteArray?): Subtrees {
        val dnsDomains = ArrayList<String>()
        val ipRanges = ArrayList<IpNet>()
        val emailAddresses = ArrayList<String>()
        val uriDomains = ArrayList<String>()
        val subtrees = DerReader(der.orEmpty())
        while (!subtrees.isEmpty) {
            val base = subtrees.read(Tags.SEQUENCE)?.let { DerReader(it).readElement() } ?: invalid()
            val data = base.content
            when (base.tag) {
                0x82 -> dnsDomains += constraintText(data).also {
                    if (!domainNameValid(it, true)) throw X509Error("x509: failed to parse dnsName constraint ${GoFmt.goQuote(it)}")
                }
                0x87 -> ipRanges += ipRange(data)
                0x81 -> emailAddresses += constraintText(data).also {
                    val valid = if ('@' in it) parseRfc2821Mailbox(it) != null else domainNameValid(it, true)
                    if (!valid) throw X509Error("x509: failed to parse rfc822Name constraint ${GoFmt.goQuote(it)}")
                }
                0x86 -> uriDomains += constraintText(data).also {
                    if (parseIp(it) != null) throw X509Error("x509: failed to parse URI constraint ${GoFmt.goQuote(it)}: cannot be IP address")
                    if (!domainNameValid(it, true)) throw X509Error("x509: failed to parse URI constraint ${GoFmt.goQuote(it)}")
                }
                else -> unhandled = true
            }
        }
        return Subtrees(dnsDomains, ipRanges, emailAddresses, uriDomains)
    }
    return NameConstraints(subtrees(permitted), subtrees(excluded), critical, unhandled)
}

private fun ByteArray?.orEmpty() = this ?: ByteArray(0)

/** The text of a constraint: an IA5String. Go reads the bytes as UTF-8, and rejects a code point above 127. */
private fun constraintText(data: ByteArray): String {
    val text = Str(data).value
    if (text.any { it.code > 127 }) throw X509Error("x509: invalid constraint value: x509: ${GoFmt.goQuote(text)} cannot be encoded as an IA5String")
    return text
}

/** An IP range: 4 or 16 bytes of an address, then a mask of the same length that has ones, then zeros. */
private fun ipRange(data: ByteArray): IpNet {
    if (data.size != 8 && data.size != 32) throw X509Error("x509: IP constraint contained value of length ${data.size}")
    val ip = data.copyOfRange(0, data.size / 2)
    val mask = data.copyOfRange(data.size / 2, data.size)
    if (!validMask(mask)) throw X509Error("x509: IP constraint contained invalid mask ${mask.joinToString("") { "%02x".format(it) }}")
    if (ip.size == 16 && to4(ip) != null) throw X509Error("x509: IP constraint contained IPv4-mapped IPv6 address")
    return IpNet(ip, mask)
}

/** crypto/x509's `isValidIPMask`: one bits, then zero bits. */
private fun validMask(mask: ByteArray): Boolean {
    val bits = mask.joinToString("") { Integer.toBinaryString(it.toInt() and 0xff).padStart(8, '0') }
    return !bits.contains("01")
}
