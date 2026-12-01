package rego4k.stdlib.go.x509

import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.go.GoUrl
import rego4k.stdlib.go.asn1.DerReader
import rego4k.stdlib.go.asn1.Tags
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/** The names of a subject alternative name extension, as JSON. Go's encoding/json gives the IP addresses and the URIs as text and objects. */
internal class SubjectAltNames(val dnsNames: List<Value>, val emailAddresses: List<Value>, val ipAddresses: List<Value>, val uris: List<Value>)

/** crypto/x509's `parseSANExtension`. It ignores the other kinds of names. It throws an [X509Error] with the message of Go. */
internal fun parseSubjectAltNames(der: ByteArray): SubjectAltNames {
    val dnsNames = ArrayList<Value>()
    val emailAddresses = ArrayList<Value>()
    val ipAddresses = ArrayList<Value>()
    val uris = ArrayList<Value>()
    val sans = DerReader(DerReader(der).read(Tags.SEQUENCE) ?: throw X509Error("x509: invalid subject alternative names"))
    while (!sans.isEmpty) {
        val san = sans.readElement() ?: throw X509Error("x509: invalid subject alternative name")
        val data = san.content
        // A name has a context-specific tag: [1] email, [2] DNS, [6] URI, [7] IP.
        when (san.tag xor 0x80) {
            1 -> emailAddresses += Str(ia5(data) ?: throw X509Error("x509: SAN rfc822Name is malformed"))
            2 -> dnsNames += Str(ia5(data) ?: throw X509Error("x509: SAN dNSName is malformed"))
            6 -> uris += uriValue(ia5(data) ?: throw X509Error("x509: SAN uniformResourceIdentifier is malformed"))
            7 -> ipAddresses += Str(when {
                data.size == 16 && data.copyOfRange(0, 12).contentEquals(v4InV6Prefix) -> throw X509Error("x509: SAN iPAddress contains IPv4-mapped IPv6 address")
                data.size == 16 -> ipv6(data)
                data.size == 4 -> data.joinToString(".") { (it.toInt() and 0xff).toString() }
                else -> throw X509Error("x509: cannot parse IP address of length ${data.size}")
            })
        }
    }
    return SubjectAltNames(dnsNames, emailAddresses, ipAddresses, uris)
}

/** The text of an IA5String: ASCII only. */
private fun ia5(data: ByteArray): String? = if (data.all { it >= 0 }) String(data, Charsets.US_ASCII) else null

private val v4InV6Prefix = ByteArray(12) { if (it >= 10) -1 else 0 }

/** Go's text of an IPv6 address: hexadecimal groups, and `::` for the first longest run of 2 or more zero groups. */
private fun ipv6(ip: ByteArray): String {
    val groups = (0 until 8).map { ((ip[2 * it].toInt() and 0xff) shl 8) or (ip[2 * it + 1].toInt() and 0xff) }
    var bestStart = -1
    var bestLength = 1
    var i = 0
    while (i < 8) {
        var j = i
        while (j < 8 && groups[j] == 0) j++
        if (j - i > bestLength) { bestStart = i; bestLength = j - i }
        i = j + 1
    }
    if (bestStart < 0) return groups.joinToString(":") { it.toString(16) }
    val head = groups.subList(0, bestStart).joinToString(":") { it.toString(16) }
    val tail = groups.subList(bestStart + bestLength, 8).joinToString(":") { it.toString(16) }
    return "$head::$tail"
}

/** The JSON of Go's `url.URL` of a URI, after the checks of crypto/x509. `User` is an object without fields, or null. */
private fun uriValue(uri: String): Value {
    val url = try { GoUrl.parse(uri) } catch (e: GoUrl.UrlError) { throw X509Error("x509: cannot parse URI ${GoFmt.goQuote(uri)}: ${e.message}") }
    if (url.host.isNotEmpty() && !domainNameValid(url.host)) throw X509Error("x509: cannot parse URI ${GoFmt.goQuote(uri)}: invalid domain")
    return Obj.of(
        "Scheme" to Str(url.scheme), "Opaque" to Str(url.opaque), "User" to if (url.hasUser) Obj.EMPTY else Null, "Host" to Str(url.host),
        "Path" to Str(url.path), "RawPath" to Str(url.rawPath), "OmitHost" to Bool(url.omitHost), "ForceQuery" to Bool(url.forceQuery),
        "RawQuery" to Str(url.rawQuery), "Fragment" to Str(url.fragment), "RawFragment" to Str(url.rawFragment),
    )
}

/**
 * crypto/x509's `domainNameValid` for a name that is not a constraint: no trailing period, no empty label, and only the
 * characters 33 to 126. Go does not check the lengths of the name and its labels.
 */
private fun domainNameValid(name: String): Boolean =
    !name.endsWith(".") && name.all { it.code in 33..126 } && name.split('.').none { it.isEmpty() }
