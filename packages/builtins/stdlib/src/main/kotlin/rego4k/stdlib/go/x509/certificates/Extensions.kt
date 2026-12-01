package rego4k.stdlib.go.x509.certificates

import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.go.GoUrl
import rego4k.stdlib.go.asn1.DerReader
import rego4k.stdlib.go.asn1.Tags
import rego4k.stdlib.go.asn1.orNull
import rego4k.stdlib.go.asn1.parseBitString
import rego4k.stdlib.go.asn1.parseBoolean
import rego4k.stdlib.go.asn1.parseInt64
import rego4k.stdlib.go.asn1.parseInteger
import rego4k.stdlib.go.asn1.parseOid
import rego4k.stdlib.go.goString
import rego4k.stdlib.go.x509.SubjectAltNames
import rego4k.stdlib.go.x509.X509Error
import rego4k.stdlib.go.x509.bytesValue
import rego4k.stdlib.go.x509.oidValue
import rego4k.stdlib.go.x509.parseSubjectAltNames
import rego4k.stdlib.go.x509.uriValue
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/** A list as JSON: null if it is empty, as Go's encoding/json writes a nil slice. */
internal fun list(values: List<Value>): Value = if (values.isEmpty()) Null else Arr(values)

private fun texts(values: List<String>): Value = list(values.map { Str(it) })

/** A `pkix.Extension`. */
private class Extension(val id: List<Int>, val critical: Boolean, val value: ByteArray)

private val authorityInfoAccess = listOf(1, 3, 6, 1, 5, 5, 7, 1, 1)
private val ocsp = listOf(1, 3, 6, 1, 5, 5, 7, 48, 1)
private val caIssuers = listOf(1, 3, 6, 1, 5, 5, 7, 48, 2)

/** Go's `ExtKeyUsage` of each OID, from `ExtKeyUsageAny` (0) to `ExtKeyUsageMicrosoftKernelCodeSigning` (13). */
private val extKeyUsages = listOf(
    "2.5.29.37.0", "1.3.6.1.5.5.7.3.1", "1.3.6.1.5.5.7.3.2", "1.3.6.1.5.5.7.3.3", "1.3.6.1.5.5.7.3.4", "1.3.6.1.5.5.7.3.5",
    "1.3.6.1.5.5.7.3.6", "1.3.6.1.5.5.7.3.7", "1.3.6.1.5.5.7.3.8", "1.3.6.1.5.5.7.3.9", "1.3.6.1.4.1.311.10.3.3", "2.16.840.1.113730.4.1",
    "1.3.6.1.4.1.311.2.1.22", "1.3.6.1.4.1.311.61.1.1",
).map { oid -> oid.split('.').map { it.toInt() } }

/**
 * The extensions of a certificate and the fields of Go's `x509.Certificate` that crypto/x509's `processExtensions` sets
 * from them, with the zero values of Go. Each function throws an [X509Error] with the message of Go.
 */
internal class Extensions {
    private val extensions = ArrayList<Extension>()
    private var keyUsage = 0
    private val unhandledCriticalExtensions = ArrayList<Value>()
    private val extKeyUsage = ArrayList<Value>()
    private val unknownExtKeyUsage = ArrayList<Value>()
    private var basicConstraintsValid = false
    private var isCA = false
    private var subjectKeyId: Value = Null
    private var authorityKeyId: Value = Null
    private val ocspServer = ArrayList<String>()
    private val issuingCertificateUrl = ArrayList<String>()
    private var subjectAltNames: SubjectAltNames? = null
    private var nameConstraints: NameConstraints? = null
    private val crlDistributionPoints = ArrayList<String>()
    private var policyIdentifiers: Value = Null
    private var policies: Value = Null

    // The value of each field with a flag `...Zero`, or null if the certificate does not set it.
    private var maxPathLen: Long? = null
    private var inhibitAnyPolicy: Long? = null
    private var inhibitPolicyMapping: Long? = null
    private var requireExplicitPolicy: Long? = null
    private val policyMappings = ArrayList<Value>()

    /** The URLs of the URIs of the subject alternative names. */
    val uris: List<GoUrl.Url> get() = subjectAltNames?.uris.orEmpty()

    /** Reads the SEQUENCE of the extensions of a certificate (crypto/x509's `parseExtension`), then processes them. */
    fun read(der: DerReader) {
        val ids = HashSet<List<Int>>()
        while (!der.isEmpty) {
            val extension = DerReader(der.read(Tags.SEQUENCE) ?: throw X509Error("x509: malformed extension"))
            val id = extension.read(Tags.OBJECT_IDENTIFIER)?.let { orNull { parseOid(it) } } ?: throw X509Error("x509: malformed extension OID field")
            val critical = if (extension.peek(Tags.BOOLEAN)) {
                extension.read(Tags.BOOLEAN)?.let { orNull { parseBoolean(it) } } ?: throw X509Error("x509: malformed extension critical field")
            } else false
            val value = extension.read(Tags.OCTET_STRING) ?: throw X509Error("x509: malformed extension value field")
            val text = id.joinToString(".")
            if (!ids.add(id)) throw X509Error("x509: certificate contains duplicate extension with OID ${GoFmt.goQuote(text)}")
            extensions += Extension(id, critical, value)
        }
        for (extension in extensions) {
            val unhandled = process(extension)
            if (extension.critical && unhandled) unhandledCriticalExtensions += oidValue(extension.id)
        }
    }

    /** crypto/x509's `processExtensions` for one extension. Returns true if crypto/x509 does not handle the extension. */
    private fun process(extension: Extension): Boolean {
        val id = extension.id
        val value = extension.value
        if (id == authorityInfoAccess) {
            readAuthorityInfoAccess(extension)
            return false
        }
        if (id.size != 4 || id[0] != 2 || id[1] != 5 || id[2] != 29) return true
        when (id[3]) {
            15 -> {
                val bits = DerReader(value).read(Tags.BIT_STRING)?.let { orNull { parseBitString(it) } } ?: throw X509Error("x509: invalid key usage")
                keyUsage = (0 until 9).filter { it < bits.bitLength && (bits.bytes[it / 8].toInt() shr (7 - it % 8)) and 1 != 0 }.sumOf { 1 shl it }
            }
            19 -> readBasicConstraints(value)
            17 -> {
                val names = parseSubjectAltNames(value)
                subjectAltNames = names
                return names.dnsNames.isEmpty() && names.emailAddresses.isEmpty() && names.ipAddresses.isEmpty() && names.uris.isEmpty()
            }
            30 -> return parseNameConstraints(value, extension.critical).also { nameConstraints = it }.unhandled
            31 -> readCrlDistributionPoints(value)
            35 -> {
                if (extension.critical) throw X509Error("x509: authority key identifier incorrectly marked critical")
                val akid = DerReader(DerReader(value).read(Tags.SEQUENCE) ?: throw X509Error("x509: invalid authority key identifier"))
                if (akid.peek(0x80)) authorityKeyId = bytesValue(akid.read(0x80) ?: throw X509Error("x509: invalid authority key identifier"))
            }
            36 -> readPolicyConstraints(value)
            37 -> {
                val usages = DerReader(DerReader(value).read(Tags.SEQUENCE) ?: throw X509Error("x509: invalid extended key usages"))
                while (!usages.isEmpty) {
                    val oid = usages.read(Tags.OBJECT_IDENTIFIER)?.let { orNull { parseOid(it) } } ?: throw X509Error("x509: invalid extended key usages")
                    val usage = extKeyUsages.indexOf(oid)
                    if (usage >= 0) extKeyUsage += Num(usage) else unknownExtKeyUsage += oidValue(oid)
                }
            }
            14 -> {
                if (extension.critical) throw X509Error("x509: subject key identifier incorrectly marked critical")
                subjectKeyId = bytesValue(DerReader(value).read(Tags.OCTET_STRING) ?: throw X509Error("x509: invalid subject key identifier"))
            }
            32 -> {
                val oids = parseCertificatePolicies(value)
                policies = list(oids.map { Str(oidText(it)) })
                policyIdentifiers = Arr(oids.mapNotNull { der -> orNull { parseOid(der) }?.let { oidValue(it) } })
            }
            33 -> {
                val mappings = DerReader(DerReader(value).read(Tags.SEQUENCE) ?: throw X509Error("x509: invalid policy mappings extension"))
                while (!mappings.isEmpty) {
                    val mapping = mappings.read(Tags.SEQUENCE)?.let { DerReader(it) }
                    val issuer = mapping?.read(Tags.OBJECT_IDENTIFIER)
                    val subject = mapping?.read(Tags.OBJECT_IDENTIFIER)
                    if (issuer == null || subject == null) throw X509Error("x509: invalid policy mappings extension")
                    policyMappings += Obj.of("IssuerDomainPolicy" to Str(oidText(issuer)), "SubjectDomainPolicy" to Str(oidText(subject)))
                }
            }
            54 -> inhibitAnyPolicy = DerReader(value).read(Tags.INTEGER)?.let { orNull { parseInt64(it) } } ?: throw X509Error("x509: invalid inhibit any policy extension")
            else -> return true
        }
        return false
    }

    /** RFC 5280, 4.2.1.9. A path length must be an integer from 0 to 2^63 - 1. Go sets -1 for no path length. */
    private fun readBasicConstraints(value: ByteArray) {
        fun invalid(): Nothing = throw X509Error("x509: invalid basic constraints")
        val der = DerReader(DerReader(value).read(Tags.SEQUENCE) ?: invalid())
        isCA = if (der.peek(Tags.BOOLEAN)) der.read(Tags.BOOLEAN)?.let { orNull { parseBoolean(it) } } ?: invalid() else false
        maxPathLen = if (der.peek(Tags.INTEGER)) {
            val length = der.read(Tags.INTEGER)?.let { orNull { parseInteger(it) } } ?: invalid()
            if (length.signum() < 0 || length.bitLength() > 63) invalid()
            length.toLong()
        } else -1
        basicConstraintsValid = true
    }

    /** RFC 5280, 4.2.1.13. Go keeps only the URIs of the full name of each distribution point. */
    private fun readCrlDistributionPoints(value: ByteArray) {
        fun invalid(): Nothing = throw X509Error("x509: invalid CRL distribution point")
        val points = DerReader(DerReader(value).read(Tags.SEQUENCE) ?: throw X509Error("x509: invalid CRL distribution points"))
        while (!points.isEmpty) {
            val point = DerReader(points.read(Tags.SEQUENCE) ?: invalid())
            if (!point.peek(0xa0)) continue
            val name = DerReader(point.read(0xa0) ?: invalid())
            val fullName = DerReader(name.read(0xa0) ?: invalid())
            while (fullName.peek(0x86)) crlDistributionPoints += goString(fullName.read(0x86) ?: invalid())
        }
    }

    /** RFC 5280, 4.2.1.11. Each field is an int64 with an implicit tag. */
    private fun readPolicyConstraints(value: ByteArray) {
        fun invalid(): Nothing = throw X509Error("x509: invalid policy constraints extension")
        val der = DerReader(DerReader(value).read(Tags.SEQUENCE) ?: invalid())
        if (der.peek(0x80)) requireExplicitPolicy = der.read(0x80)?.let { orNull { parseInt64(it) } } ?: invalid()
        if (der.peek(0x81)) inhibitPolicyMapping = der.read(0x81)?.let { orNull { parseInt64(it) } } ?: invalid()
    }

    /** RFC 5280, 4.2.2.1. The extension must not be critical. Go keeps the URIs of the OCSP servers and of the CA issuers. */
    private fun readAuthorityInfoAccess(extension: Extension) {
        fun invalid(): Nothing = throw X509Error("x509: invalid authority info access")
        if (extension.critical) throw X509Error("x509: authority info access incorrectly marked critical")
        val accesses = DerReader(DerReader(extension.value).read(Tags.SEQUENCE) ?: invalid())
        while (!accesses.isEmpty) {
            val access = DerReader(accesses.read(Tags.SEQUENCE) ?: invalid())
            val method = access.read(Tags.OBJECT_IDENTIFIER)?.let { orNull { parseOid(it) } } ?: invalid()
            if (!access.peek(0x86)) continue
            val uri = goString(access.read(0x86) ?: invalid())
            when (method) {
                ocsp -> ocspServer += uri
                caIssuers -> issuingCertificateUrl += uri
            }
        }
    }

    /** The JSON of the fields of Go's `x509.Certificate` that the extensions set. */
    fun fields(): List<Pair<String, Value>> {
        val names = subjectAltNames
        val constraints = nameConstraints
        return listOf(
            "KeyUsage" to Num(keyUsage),
            "Extensions" to list(extensions.map { Obj.of("Id" to oidValue(it.id), "Critical" to Bool(it.critical), "Value" to bytesValue(it.value)) }),
            "ExtraExtensions" to Null, "UnhandledCriticalExtensions" to list(unhandledCriticalExtensions),
            "ExtKeyUsage" to list(extKeyUsage), "UnknownExtKeyUsage" to list(unknownExtKeyUsage),
            "BasicConstraintsValid" to Bool(basicConstraintsValid), "IsCA" to Bool(isCA),
            "MaxPathLen" to Num(maxPathLen ?: 0), "MaxPathLenZero" to Bool(maxPathLen == 0L),
            "SubjectKeyId" to subjectKeyId, "AuthorityKeyId" to authorityKeyId,
            "OCSPServer" to texts(ocspServer), "IssuingCertificateURL" to texts(issuingCertificateUrl),
            "DNSNames" to list(names?.dnsNames.orEmpty()), "EmailAddresses" to list(names?.emailAddresses.orEmpty()),
            "IPAddresses" to list(names?.ipAddresses.orEmpty()), "URIs" to list(uris.map(::uriValue)),
            "PermittedDNSDomainsCritical" to Bool(constraints?.critical ?: false),
            "PermittedDNSDomains" to texts(constraints?.permitted?.dnsDomains.orEmpty()),
            "ExcludedDNSDomains" to texts(constraints?.excluded?.dnsDomains.orEmpty()),
            "PermittedIPRanges" to list(constraints?.permitted?.ipRanges.orEmpty()),
            "ExcludedIPRanges" to list(constraints?.excluded?.ipRanges.orEmpty()),
            "PermittedEmailAddresses" to texts(constraints?.permitted?.emailAddresses.orEmpty()),
            "ExcludedEmailAddresses" to texts(constraints?.excluded?.emailAddresses.orEmpty()),
            "PermittedURIDomains" to texts(constraints?.permitted?.uriDomains.orEmpty()),
            "ExcludedURIDomains" to texts(constraints?.excluded?.uriDomains.orEmpty()),
            "CRLDistributionPoints" to texts(crlDistributionPoints),
            "PolicyIdentifiers" to policyIdentifiers, "Policies" to policies,
            "InhibitAnyPolicy" to Num(inhibitAnyPolicy ?: 0), "InhibitAnyPolicyZero" to Bool(inhibitAnyPolicy == 0L),
            "InhibitPolicyMapping" to Num(inhibitPolicyMapping ?: 0), "InhibitPolicyMappingZero" to Bool(inhibitPolicyMapping == 0L),
            "RequireExplicitPolicy" to Num(requireExplicitPolicy ?: 0), "RequireExplicitPolicyZero" to Bool(requireExplicitPolicy == 0L),
            "PolicyMappings" to list(policyMappings),
        )
    }
}
