package rego4k.stdlib.go.x509

import rego4k.stdlib.go.asn1.Asn1Error
import rego4k.stdlib.go.asn1.Fields
import rego4k.stdlib.go.asn1.Tags
import rego4k.stdlib.go.asn1.parseInt64
import rego4k.stdlib.go.asn1.parseOid
import rego4k.optins.Rego4kVolatile

private fun oid(text: String): List<Int> = text.split('.').map { it.toInt() }

private val rsaPss = oid("1.2.840.113549.1.1.10")
private val mgf1 = oid("1.2.840.113549.1.1.8")
private val sha256 = oid("2.16.840.1.101.3.4.2.1")
private val sha384 = oid("2.16.840.1.101.3.4.2.2")
private val sha512 = oid("2.16.840.1.101.3.4.2.3")

/** The algorithms that must not have parameters: Ed25519 and ML-DSA. */
private val withoutParameters = listOf("1.3.101.112", "2.16.840.1.101.3.4.3.17", "2.16.840.1.101.3.4.3.18", "2.16.840.1.101.3.4.3.19").map(::oid)

/** Go's `SignatureAlgorithm` of each OID, except RSA-PSS, as the table `signatureAlgorithmDetails`. */
private val algorithms = mapOf(
    "1.2.840.113549.1.1.4" to 2, "1.2.840.113549.1.1.5" to 3, "1.3.14.3.2.29" to 3, "1.2.840.113549.1.1.11" to 4, "1.2.840.113549.1.1.12" to 5,
    "1.2.840.113549.1.1.13" to 6, "1.2.840.10040.4.3" to 7, "2.16.840.1.101.3.4.3.2" to 8, "1.2.840.10045.4.1" to 9, "1.2.840.10045.4.3.2" to 10,
    "1.2.840.10045.4.3.3" to 11, "1.2.840.10045.4.3.4" to 12, "1.3.101.112" to 16, "2.16.840.1.101.3.4.3.17" to 17,
    "2.16.840.1.101.3.4.3.18" to 18, "2.16.840.1.101.3.4.3.19" to 19,
).mapKeys { oid(it.key) }

/**
 * crypto/x509's `getSignatureAlgorithmFromAI`: Go's `SignatureAlgorithm` of an [algorithm] OID and its [params]
 * (empty if absent). An unknown algorithm is 0. RSA-PSS is 13, 14 or 15 for SHA-256, SHA-384 or SHA-512 with their salt lengths.
 */
@Rego4kVolatile fun signatureAlgorithm(algorithm: List<Int>, params: ByteArray): Int {
    if (algorithm in withoutParameters && params.isNotEmpty()) return 0
    if (algorithm != rsaPss) return algorithms[algorithm] ?: 0
    return try { rsaPssAlgorithm(params) } catch (_: Asn1Error) { 0 }
}

/** An `AlgorithmIdentifier`: an OID and optional parameters of any type. */
private class AlgorithmIdentifier(val algorithm: List<Int>, val params: ByteArray)

private fun algorithmIdentifier(der: ByteArray): AlgorithmIdentifier {
    val fields = Fields(Fields(der).read(Tags.SEQUENCE, "AlgorithmIdentifier").content)
    return AlgorithmIdentifier(parseOid(fields.read(Tags.OBJECT_IDENTIFIER, "ObjectIdentifier").content), fields.readOptional(null)?.bytes ?: ByteArray(0))
}

/**
 * The RSA-PSS algorithm of the `pssParameters` of Go: a hash, the MGF1 with the same hash, a salt length, and a trailer field 1.
 * The hash and the MGF1 hash can have NULL parameters. It throws an [Asn1Error] if the parameters do not parse.
 */
private fun rsaPssAlgorithm(params: ByteArray): Int {
    val fields = Fields(Fields(params).read(Tags.SEQUENCE, "pssParameters").content)
    // The fields have explicit tags [0] to [3]. The trailer field is optional, with the default 1.
    val hash = algorithmIdentifier(fields.read(0xa0, "").content)
    val mgf = algorithmIdentifier(fields.read(0xa1, "").content)
    val saltLength = parseInt64(Fields(fields.read(0xa2, "").content).read(Tags.INTEGER, "int").content)
    val trailerField = fields.readOptional(0xa3)?.let { parseInt64(Fields(it.content).read(Tags.INTEGER, "int").content) } ?: 1
    val mgf1Hash = algorithmIdentifier(mgf.params)
    fun nullOrAbsent(p: ByteArray) = p.isEmpty() || p.contentEquals(byteArrayOf(5, 0))
    if (!nullOrAbsent(hash.params) || mgf.algorithm != mgf1 || mgf1Hash.algorithm != hash.algorithm || !nullOrAbsent(mgf1Hash.params) || trailerField != 1L) return 0
    return when {
        hash.algorithm == sha256 && saltLength == 32L -> 13
        hash.algorithm == sha384 && saltLength == 48L -> 14
        hash.algorithm == sha512 && saltLength == 64L -> 15
        else -> 0
    }
}
