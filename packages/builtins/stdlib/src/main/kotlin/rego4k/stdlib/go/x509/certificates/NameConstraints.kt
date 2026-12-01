package rego4k.stdlib.go.x509.certificates

import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.go.asn1.DerReader
import rego4k.stdlib.go.goString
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

/** The names of the permitted or the excluded subtrees. Each IP range is the JSON of Go's `net.IPNet`. */
internal class Subtrees(val dnsDomains: List<String>, val ipRanges: List<Value>, val emailAddresses: List<String>, val uriDomains: List<String>)

/** A name constraints extension. [unhandled] is true if a subtree has a kind of name that Go does not handle. */
internal class NameConstraints(val permitted: Subtrees, val excluded: Subtrees, val critical: Boolean, val unhandled: Boolean)

/** crypto/x509's `parseNameConstraintsExtension` (RFC 5280, 4.2.1.10). */
internal fun parseNameConstraints(value: ByteArray, critical: Boolean): NameConstraints {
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
        val ipRanges = ArrayList<Value>()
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
                    val valid = if ('@' in it) rfc2821Mailbox(it) else domainNameValid(it, true)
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
    val text = goString(data)
    if (text.any { it.code > 127 }) throw X509Error("x509: invalid constraint value: x509: ${GoFmt.goQuote(text)} cannot be encoded as an IA5String")
    return text
}

/** An IP range: 4 or 16 bytes of an address, then a mask of the same length that has ones, then zeros. */
private fun ipRange(data: ByteArray): Value {
    if (data.size != 8 && data.size != 32) throw X509Error("x509: IP constraint contained value of length ${data.size}")
    val ip = data.copyOfRange(0, data.size / 2)
    val mask = data.copyOfRange(data.size / 2, data.size)
    if (!validMask(mask)) throw X509Error("x509: IP constraint contained invalid mask ${mask.joinToString("") { "%02x".format(it) }}")
    if (ip.size == 16 && to4(ip) != null) throw X509Error("x509: IP constraint contained IPv4-mapped IPv6 address")
    return Obj.of("IP" to Str(ipString(ip)), "Mask" to bytesValue(mask))
}

/** crypto/x509's `isValidIPMask`: one bits, then zero bits. */
private fun validMask(mask: ByteArray): Boolean {
    val bits = mask.joinToString("") { Integer.toBinaryString(it.toInt() and 0xff).padStart(8, '0') }
    return !bits.contains("01")
}

/** The characters of an atom of RFC 2822, Section 3.2.4, and the period. */
private const val ATEXT = "!#$%&'*+-/=?^_`{|}~."

/**
 * crypto/x509's `parseRFC2821Mailbox`: true if [mailbox] is a local part, `@` and a domain. The local part is a quoted
 * string or atoms. The domain is valid for `domainNameValid` and has no `@`.
 */
private fun rfc2821Mailbox(mailbox: String): Boolean {
    if (mailbox.isEmpty()) return false
    val local = StringBuilder()
    var i = 0
    if (mailbox[0] == '"') {
        i = 1
        while (true) {
            if (i >= mailbox.length) return false
            val c = mailbox[i++].code
            when {
                c == '"'.code -> break
                c == '\\'.code -> {
                    if (i >= mailbox.length) return false
                    val next = mailbox[i].code
                    if (next == 11 || next == 12 || next in 1..9 || next in 14..127) local.append(mailbox[i++]) else return false
                }
                c == 11 || c == 12 || c == 32 || c == 33 || c == 127 || c in 1..8 || c in 14..31 || c in 35..91 || c in 93..126 -> local.append(c.toChar())
                else -> return false
            }
        }
    } else {
        while (i < mailbox.length) {
            var c = mailbox[i]
            if (c == '\\') {
                i++
                if (i >= mailbox.length) return false
                c = mailbox[i]
            } else if (!(c in '0'..'9' || c in 'a'..'z' || c in 'A'..'Z' || c in ATEXT)) {
                break
            }
            local.append(c)
            i++
        }
        if (local.isEmpty() || local.startsWith('.') || local.endsWith('.') || local.contains("..")) return false
    }
    if (i >= mailbox.length || mailbox[i] != '@') return false
    val domain = mailbox.substring(i + 1)
    return domainNameValid(domain, false) && '@' !in domain
}
