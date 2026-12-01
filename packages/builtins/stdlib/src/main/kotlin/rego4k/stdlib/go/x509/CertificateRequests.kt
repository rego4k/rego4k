package rego4k.stdlib.go.x509

import rego4k.stdlib.go.asn1.Asn1Error
import rego4k.stdlib.go.asn1.Element
import rego4k.stdlib.go.asn1.Fields
import rego4k.stdlib.go.asn1.Tags
import rego4k.stdlib.go.asn1.parseBitString
import rego4k.stdlib.go.asn1.parseBoolean
import rego4k.stdlib.go.asn1.parseInt64
import rego4k.stdlib.go.asn1.parseOid
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Value

private val extensionRequest = listOf(1, 2, 840, 113549, 1, 9, 14)
private val subjectAltName = listOf(2, 5, 29, 17)

/**
 * Go's text of the parameters of the field `RawAttributes`, which has the tag [0]. Go writes the address of the tag,
 * which changes in each process, so this text cannot be the same.
 */
private const val ATTRIBUTES_PARAMS = "{optional:false explicit:false application:false private:false defaultValue:<nil> tag:<address> " +
    "stringType:0 timeType:0 set:false omitEmpty:false}"

/** A list as JSON: null if it is empty, as Go's encoding/json writes a nil slice. */
private fun list(values: List<Value>): Value = if (values.isEmpty()) Null else Arr(values)

/**
 * The JSON of Go's `x509.CertificateRequest` of a DER certificate request, as crypto/x509's `ParseCertificateRequest` and
 * encoding/json make it. It throws an [Asn1Error] or an [X509Error], with the message of Go.
 */
internal fun parseCertificateRequest(der: ByteArray): Value {
    val top = Fields(der)
    val csr = Fields(top.read(Tags.SEQUENCE, "certificateRequest").content)
    val tbs = csr.read(Tags.SEQUENCE, "tbsCertificateRequest")
    val tbsFields = Fields(tbs.content)
    val version = parseInt64(tbsFields.read(Tags.INTEGER, "int").content)
    val subject = tbsFields.read(null, "RawValue")
    val publicKeyInfo = tbsFields.read(Tags.SEQUENCE, "publicKeyInfo")
    val publicKeyFields = Fields(publicKeyInfo.content)
    val publicKeyAlgorithm = algorithmIdentifier(publicKeyFields.read(Tags.SEQUENCE, "AlgorithmIdentifier"))
    val publicKey = parseBitString(publicKeyFields.read(Tags.BIT_STRING, "BitString").content)
    val rawAttributes = sequenceOf(tbsFields.read(0xa0, "", ATTRIBUTES_PARAMS).content, null)
    val signatureAlgorithmElement = csr.read(Tags.SEQUENCE, "")
    val signatureAlgorithm = algorithmIdentifier(signatureAlgorithmElement)
    val signature = parseBitString(csr.read(Tags.BIT_STRING, "BitString").content)
    if (top.end != der.size) throw Asn1Error.syntax("trailing data")

    val attributes = rawAttributes.mapNotNull { attributeValue(it) }
    val algorithm = publicKeyAlgorithm(publicKeyAlgorithm.first)
    val key = if (algorithm == 0) Null else publicKeyValue(publicKeyAlgorithm.first, publicKeyAlgorithm.second, publicKey.rightAlign())
    val subjectValue = nameValue(subject.bytes)
    val extensions = requestedExtensions(rawAttributes)
    val sans = extensions.firstOrNull { it.id == subjectAltName }?.let { parseSubjectAltNames(it.value) }
    return Obj.of(
        "Raw" to bytesValue(der.copyOfRange(0, top.end)), "RawTBSCertificateRequest" to bytesValue(tbs.bytes),
        "RawSubjectPublicKeyInfo" to bytesValue(publicKeyInfo.bytes), "RawSubject" to bytesValue(subject.bytes),
        "RawSignatureAlgorithm" to bytesValue(signatureAlgorithmElement.bytes), "Version" to Num(version),
        "Signature" to bytesValue(signature.rightAlign()), "SignatureAlgorithm" to Num(signatureAlgorithm(signatureAlgorithm.first, signatureAlgorithm.second)),
        "PublicKeyAlgorithm" to Num(algorithm), "PublicKey" to key, "Subject" to subjectValue, "Attributes" to list(attributes),
        "Extensions" to list(extensions.map { it.toValue() }), "ExtraExtensions" to Null,
        "DNSNames" to list(sans?.dnsNames.orEmpty()), "EmailAddresses" to list(sans?.emailAddresses.orEmpty()),
        "IPAddresses" to list(sans?.ipAddresses.orEmpty()), "URIs" to list(sans?.uris.orEmpty().map(::uriValue)),
    )
}

/** An `AlgorithmIdentifier`: its OID, and its parameters of any type (empty if absent). */
private fun algorithmIdentifier(element: Element): Pair<List<Int>, ByteArray> {
    val fields = Fields(element.content)
    return parseOid(fields.read(Tags.OBJECT_IDENTIFIER, "ObjectIdentifier").content) to (fields.readOptional(null)?.bytes ?: ByteArray(0))
}

/** The elements of the content of a SEQUENCE OF or a SET OF. Each element must have the [tag] byte, or any tag if [tag] is null. */
private fun sequenceOf(content: ByteArray, tag: Int?): List<Element> = Fields(content).elements(tag)

/**
 * The JSON of an attribute as a `pkix.AttributeTypeAndValueSET`, as crypto/x509's `parseRawAttributes` reads it: an OID and a
 * SET of SEQUENCEs of a type and a value. Null if the attribute does not have this form, for example a challenge password.
 */
private fun attributeValue(attribute: Element): Value? = try {
    val fields = Fields(Fields(attribute.bytes).read(Tags.SEQUENCE, "AttributeTypeAndValueSET").content)
    val type = parseOid(fields.read(Tags.OBJECT_IDENTIFIER, "ObjectIdentifier").content)
    val sets = sequenceOf(fields.read(Tags.SET, "").content, Tags.SEQUENCE).map { set ->
        Arr(sequenceOf(set.content, Tags.SEQUENCE).map { atv ->
            val atvFields = Fields(atv.content)
            val atvType = parseOid(atvFields.read(Tags.OBJECT_IDENTIFIER, "ObjectIdentifier").content)
            Obj.of("Type" to oidValue(atvType), "Value" to asn1Value(atvFields.read(null, "")))
        })
    }
    Obj.of("Type" to oidValue(type), "Value" to Arr(sets))
} catch (_: Asn1Error) {
    null
}

/** A `pkix.Extension`. */
private class Extension(val id: List<Int>, val critical: Boolean, val value: ByteArray) {
    fun toValue(): Value = Obj.of("Id" to oidValue(id), "Critical" to Bool(critical), "Value" to bytesValue(value))
}

/**
 * crypto/x509's `parseCSRExtensions`: the extensions of the extension request attributes. An attribute that does not parse is
 * ignored. An extension request that does not parse is an error, and so is an extension that occurs two times.
 */
private fun requestedExtensions(rawAttributes: List<Element>): List<Extension> {
    val extensions = ArrayList<Extension>()
    for (attribute in rawAttributes) {
        val values = try {
            val fields = Fields(Fields(attribute.bytes).read(Tags.SEQUENCE, "pkcs10Attribute").content)
            if (parseOid(fields.read(Tags.OBJECT_IDENTIFIER, "ObjectIdentifier").content) != extensionRequest) continue
            sequenceOf(fields.read(Tags.SET, "").content, null)
        } catch (_: Asn1Error) {
            continue
        }
        if (values.isEmpty()) continue
        val list = Fields(values[0].bytes).read(Tags.SEQUENCE, "")
        val requested = sequenceOf(list.content, Tags.SEQUENCE).map { element ->
            val fields = Fields(element.content)
            val id = parseOid(fields.read(Tags.OBJECT_IDENTIFIER, "ObjectIdentifier").content)
            val critical = fields.readOptional(Tags.BOOLEAN)?.let { parseBoolean(it.content) } ?: false
            Extension(id, critical, fields.read(Tags.OCTET_STRING, "").content)
        }
        // Go checks the extensions for duplicates after it parses all of them.
        for (extension in requested) {
            if (extensions.any { it.id == extension.id }) throw X509Error("x509: certificate request contains duplicate requested extensions")
            extensions += extension
        }
    }
    return extensions
}
