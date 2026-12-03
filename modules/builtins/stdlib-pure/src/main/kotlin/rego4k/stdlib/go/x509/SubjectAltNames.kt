package rego4k.stdlib.go.x509

import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.go.GoUrl
import rego4k.stdlib.go.asn1.DerReader
import rego4k.stdlib.go.asn1.Tags
import rego4k.stdlib.go.net.ipString
import rego4k.stdlib.go.net.to4
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/** The names of a subject alternative name extension, with the [raw] value of the extension. An IP address has 4 or 16 bytes. */
@Rego4kVolatile class SubjectAltNames(
    val raw: ByteArray, val dnsNames: List<String>, val emailAddresses: List<String>, val ipAddresses: List<ByteArray>, val uris: List<GoUrl.Url>,
)

/** The JSON of the fields `DNSNames`, `EmailAddresses`, `IPAddresses` and `URIs` of Go for the [names], or for no names. */
@Rego4kVolatile fun subjectAltNameFields(names: SubjectAltNames?): List<Pair<String, Value>> = listOf(
    "DNSNames" to list(names?.dnsNames.orEmpty().map(::Str)), "EmailAddresses" to list(names?.emailAddresses.orEmpty().map(::Str)),
    "IPAddresses" to list(names?.ipAddresses.orEmpty().map { Str(ipString(it)) }), "URIs" to list(names?.uris.orEmpty().map(::uriValue)),
)

/** crypto/x509's `parseSANExtension`. It ignores the other kinds of names. It throws an [X509Error] with the message of Go. */
@Rego4kVolatile fun parseSubjectAltNames(der: ByteArray): SubjectAltNames {
    val dnsNames = ArrayList<String>()
    val emailAddresses = ArrayList<String>()
    val ipAddresses = ArrayList<ByteArray>()
    val uris = ArrayList<GoUrl.Url>()
    val sans = DerReader(DerReader(der).read(Tags.SEQUENCE) ?: throw X509Error("x509: invalid subject alternative names"))
    while (!sans.isEmpty) {
        val san = sans.readElement() ?: throw X509Error("x509: invalid subject alternative name")
        val data = san.content
        // A name has a context-specific tag: [1] email, [2] DNS, [6] URI, [7] IP.
        when (san.tag xor 0x80) {
            1 -> emailAddresses += ia5(data) ?: throw X509Error("x509: SAN rfc822Name is malformed")
            2 -> dnsNames += ia5(data) ?: throw X509Error("x509: SAN dNSName is malformed")
            6 -> uris += parseUri(ia5(data) ?: throw X509Error("x509: SAN uniformResourceIdentifier is malformed"))
            7 -> ipAddresses += when {
                data.size == 16 && to4(data) != null -> throw X509Error("x509: SAN iPAddress contains IPv4-mapped IPv6 address")
                data.size == 16 || data.size == 4 -> data
                else -> throw X509Error("x509: cannot parse IP address of length ${data.size}")
            }
        }
    }
    return SubjectAltNames(der, dnsNames, emailAddresses, ipAddresses, uris)
}

/** The text of an IA5String: ASCII only. */
private fun ia5(data: ByteArray): String? = if (data.all { it >= 0 }) String(data, Charsets.US_ASCII) else null

/** The URL of a URI, with the checks of crypto/x509. */
private fun parseUri(uri: String): GoUrl.Url {
    val url = try { GoUrl.parse(Str(uri)) } catch (e: GoUrl.UrlError) { throw X509Error("x509: cannot parse URI ${GoFmt.goQuote(uri)}: ${e.message}") }
    if (url.host.value.isNotEmpty() && !domainNameValid(url.host.value, false)) throw X509Error("x509: cannot parse URI ${GoFmt.goQuote(uri)}: invalid domain")
    return url
}

/** The JSON of Go's `url.URL`. `User` is an object without fields, or null. */
@Rego4kVolatile fun uriValue(url: GoUrl.Url): Value =
    Obj.of(
        "Scheme" to url.scheme, "Opaque" to url.opaque, "User" to if (url.hasUser) Obj.EMPTY else Null, "Host" to url.host,
        "Path" to url.path, "RawPath" to url.rawPath, "OmitHost" to Bool(url.omitHost), "ForceQuery" to Bool(url.forceQuery),
        "RawQuery" to url.rawQuery, "Fragment" to url.fragment, "RawFragment" to url.rawFragment,
    )

/**
 * crypto/x509's `domainNameValid`: an empty name, or a name without a trailing period, without an empty label, and with only
 * the characters 33 to 126. A [constraint] can start with a period. Go does not check the lengths of the name and its labels.
 */
@Rego4kVolatile fun domainNameValid(name: String, constraint: Boolean): Boolean {
    if (name.isEmpty()) return true
    val labels = (if (constraint) name.removePrefix(".") else name).split('.')
    return !name.endsWith(".") && name.all { it.code in 33..126 } && labels.none { it.isEmpty() }
}
