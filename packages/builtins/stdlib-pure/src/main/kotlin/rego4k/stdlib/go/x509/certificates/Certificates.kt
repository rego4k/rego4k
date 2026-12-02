package rego4k.stdlib.go.x509.certificates

import rego4k.stdlib.go.GoUrl
import rego4k.stdlib.go.asn1.DerReader
import rego4k.stdlib.go.asn1.Tags
import rego4k.stdlib.go.asn1.generalizedTime
import rego4k.stdlib.go.asn1.orNull
import rego4k.stdlib.go.asn1.parseBitString
import rego4k.stdlib.go.asn1.parseInt64
import rego4k.stdlib.go.asn1.parseInteger
import rego4k.stdlib.go.asn1.parseOid
import rego4k.stdlib.go.asn1.utcTime
import rego4k.stdlib.go.x509.X509Error
import rego4k.stdlib.go.x509.bytesValue
import rego4k.stdlib.go.x509.nameValue
import rego4k.stdlib.go.x509.publicKeyAlgorithm
import rego4k.stdlib.go.x509.publicKeyValue
import rego4k.stdlib.go.x509.signatureAlgorithm
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/** A certificate that crypto/x509 parsed: its DER, the JSON of Go's `x509.Certificate`, and the URLs of its URIs. */
internal class Certificate(val raw: ByteArray, val value: Obj, val uris: List<GoUrl.Url>)

/**
 * crypto/x509's `ParseCertificates` of Go 1.27.4: the certificates of DER that has certificates one after the other.
 * It throws an [X509Error] with the message of Go.
 */
internal fun parseCertificates(der: ByteArray): List<Certificate> {
    val certificates = ArrayList<Certificate>()
    var offset = 0
    while (offset < der.size) {
        val certificate = parseCertificate(der.copyOfRange(offset, der.size))
        certificates += certificate
        offset += certificate.raw.size
    }
    return certificates
}

/** crypto/x509's `parseCertificate`: the first certificate of [der]. The data after it has no effect. */
private fun parseCertificate(der: ByteArray): Certificate {
    fun fail(message: String): Nothing = throw X509Error("x509: $message")
    val raw = DerReader(der).readElement()?.takeIf { it.tag == Tags.SEQUENCE } ?: fail("malformed certificate")
    val input = DerReader(raw.content)
    val tbsElement = input.readElement()?.takeIf { it.tag == Tags.SEQUENCE } ?: fail("malformed tbs certificate")
    val tbs = DerReader(tbsElement.content)

    val zeroIndexedVersion = if (tbs.peek(0xa0)) {
        val explicit = DerReader(tbs.read(0xa0) ?: fail("malformed version"))
        val content = explicit.read(Tags.INTEGER)?.takeIf { explicit.isEmpty } ?: fail("malformed version")
        orNull { parseInt64(content) } ?: fail("malformed version")
    } else 0L
    if (zeroIndexedVersion < 0) fail("malformed version")
    // As in Go, the version is one-indexed. An overflow gives a negative version, as in Go.
    val version = zeroIndexedVersion + 1
    if (version > 3) fail("invalid version")
    val serial = tbs.read(Tags.INTEGER)?.let { orNull { parseInteger(it) } } ?: fail("malformed serial number")
    if (serial.signum() < 0) fail("negative serial number")

    val signatureAlgorithmElement = tbs.readElement()?.takeIf { it.tag == Tags.SEQUENCE } ?: fail("malformed signature algorithm identifier")
    val outerSignatureAlgorithm = input.read(Tags.SEQUENCE) ?: fail("malformed algorithm identifier")
    if (!outerSignatureAlgorithm.contentEquals(signatureAlgorithmElement.content)) fail("inner and outer signature algorithm identifiers don't match")
    val (signatureOid, signatureParams) = algorithmIdentifier(signatureAlgorithmElement.content)

    val issuer = tbs.readElement()?.takeIf { it.tag == Tags.SEQUENCE } ?: fail("malformed issuer")
    val issuerValue = nameValue(issuer.bytes)
    val validity = DerReader(tbs.read(Tags.SEQUENCE) ?: fail("malformed validity"))
    val notBefore = time(validity)
    val notAfter = time(validity)
    val subject = tbs.readElement()?.takeIf { it.tag == Tags.SEQUENCE } ?: fail("malformed issuer")
    val subjectValue = nameValue(subject.bytes)

    val spkiElement = tbs.readElement()?.takeIf { it.tag == Tags.SEQUENCE } ?: fail("malformed spki")
    val spki = DerReader(spkiElement.content)
    val (keyOid, keyParams) = algorithmIdentifier(spki.read(Tags.SEQUENCE) ?: fail("malformed public key algorithm identifier"))
    val keyAlgorithm = publicKeyAlgorithm(keyOid)
    val key = spki.read(Tags.BIT_STRING)?.let { orNull { parseBitString(it) } } ?: fail("malformed subjectPublicKey")
    val publicKey = if (keyAlgorithm == 0) Null else publicKeyValue(keyOid, keyParams, key.rightAlign())

    val extensions = Extensions()
    if (version > 1) {
        if (tbs.peek(0x81) && tbs.readElement() == null) fail("malformed issuerUniqueID")
        if (tbs.peek(0x82) && tbs.readElement() == null) fail("malformed subjectUniqueID")
        if (version == 3L && tbs.peek(0xa3)) {
            val outer = tbs.read(0xa3) ?: fail("malformed extensions")
            extensions.read(DerReader(DerReader(outer).read(Tags.SEQUENCE) ?: fail("malformed extensions")))
        }
    }
    val signature = input.read(Tags.BIT_STRING)?.let { orNull { parseBitString(it) } } ?: fail("malformed signature")

    val value = Obj.of(
        "Raw" to bytesValue(raw.bytes), "RawTBSCertificate" to bytesValue(tbsElement.bytes), "RawSubjectPublicKeyInfo" to bytesValue(spkiElement.bytes),
        "RawSubject" to bytesValue(subject.bytes), "RawIssuer" to bytesValue(issuer.bytes),
        "RawSignatureAlgorithm" to bytesValue(signatureAlgorithmElement.bytes), "Signature" to bytesValue(signature.rightAlign()),
        "SignatureAlgorithm" to Num(signatureAlgorithm(signatureOid, signatureParams)), "PublicKeyAlgorithm" to Num(keyAlgorithm),
        "PublicKey" to publicKey, "Version" to Num(version), "SerialNumber" to Num(serial), "Issuer" to issuerValue, "Subject" to subjectValue,
        "NotBefore" to notBefore, "NotAfter" to notAfter, *extensions.fields().toTypedArray(),
    )
    return Certificate(raw.bytes, value, extensions.uris)
}

/** crypto/x509's `parseAI`: the OID and the parameters (all their bytes, or empty if absent) of an `AlgorithmIdentifier`. */
private fun algorithmIdentifier(content: ByteArray): Pair<List<Int>, ByteArray> {
    val der = DerReader(content)
    val oid = der.read(Tags.OBJECT_IDENTIFIER)?.let { orNull { parseOid(it) } } ?: throw X509Error("x509: malformed OID")
    if (der.isEmpty) return oid to ByteArray(0)
    val params = der.readElement() ?: throw X509Error("x509: malformed parameters")
    return oid to params.bytes
}

/** crypto/x509's `readASN1Time`: a UTCTime or a GeneralizedTime, as the RFC 3339 text of Go's JSON. */
private fun time(der: DerReader): Value = when {
    der.peek(Tags.UTC_TIME) -> Str(der.read(Tags.UTC_TIME)?.let { utcTime(it) } ?: throw X509Error("x509: malformed UTCTime"))
    der.peek(Tags.GENERALIZED_TIME) -> Str(der.read(Tags.GENERALIZED_TIME)?.let { generalizedTime(it, false) } ?: throw X509Error("x509: malformed GeneralizedTime"))
    else -> throw X509Error("x509: unsupported time format")
}
