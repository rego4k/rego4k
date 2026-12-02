package rego4k.stdlib.go.x509

import rego4k.stdlib.go.asn1.DerReader
import rego4k.stdlib.go.asn1.Tags
import rego4k.stdlib.go.asn1.orNull
import rego4k.stdlib.go.asn1.parseInt64
import rego4k.stdlib.go.asn1.parseInteger
import rego4k.stdlib.go.asn1.parseOid
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Value
import java.math.BigInteger

private val rsa = listOf(1, 2, 840, 113549, 1, 1, 1)
private val dsa = listOf(1, 2, 840, 10040, 4, 1)
private val ecdsa = listOf(1, 2, 840, 10045, 2, 1)
private val ed25519 = listOf(1, 3, 101, 112)

/** The sizes of the ML-DSA-44, ML-DSA-65 and ML-DSA-87 public keys, by their OIDs. */
private val mldsaKeySizes = mapOf(
    listOf(2, 16, 840, 1, 101, 3, 4, 3, 17) to 1312, listOf(2, 16, 840, 1, 101, 3, 4, 3, 18) to 1952, listOf(2, 16, 840, 1, 101, 3, 4, 3, 19) to 2592,
)

/** Go's `PublicKeyAlgorithm` of a key algorithm OID: RSA 1, DSA 2, ECDSA 3, Ed25519 4, ML-DSA 5, else 0. */
internal fun publicKeyAlgorithm(oid: List<Int>): Int = when (oid) {
    rsa -> 1
    dsa -> 2
    ecdsa -> 3
    ed25519 -> 4
    in mldsaKeySizes -> 5
    else -> 0
}

/**
 * A NIST curve, y² = x³ - 3x + b modulo p, with the names of Go's errors. On arm64 and amd64, Go uses the assembly
 * code for P-256, which has other messages.
 */
private class Curve(val name: String, p: String, b: String, val elementMessage: String) {
    val p = BigInteger(p, 16)
    val b = BigInteger(b, 16)
    val elementLength = (this.p.bitLength() + 7) / 8

    /** The error of Go's `SetBytes` of nistec for an uncompressed point (`04 || x || y`), or null if the point is on the curve. */
    fun pointError(data: ByteArray): String? {
        if (data.size != 1 + 2 * elementLength) return "invalid $name point encoding"
        val x = BigInteger(1, data.copyOfRange(1, 1 + elementLength))
        val y = BigInteger(1, data.copyOfRange(1 + elementLength, data.size))
        if (x >= p || y >= p) return elementMessage
        val onCurve = y.multiply(y).subtract(x.pow(3).subtract(x.multiply(BigInteger.valueOf(3))).add(b)).mod(p).signum() == 0
        return if (onCurve) null else "$name point not on curve"
    }
}

/**
 * The error of Go's crypto/ecdh `NewPublicKey` for the uncompressed point [data] on the NIST curve with the [name], for
 * example `P256`, or null if the point is valid.
 */
internal fun nistPointError(name: String, data: ByteArray): String? = curves.values.first { it.name == name }.pointError(data)

private val curves = mapOf(
    listOf(1, 3, 132, 0, 33) to Curve("P224", "ffffffffffffffffffffffffffffffff000000000000000000000001",
        "b4050a850c04b3abf54132565044b0b7d7bfd8ba270b39432355ffb4", "invalid P224Element encoding"),
    listOf(1, 2, 840, 10045, 3, 1, 7) to Curve("P256", "ffffffff00000001000000000000000000000000ffffffffffffffffffffffff",
        "5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b", "invalid P256 element encoding"),
    listOf(1, 3, 132, 0, 34) to Curve("P384",
        "fffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffeffffffff0000000000000000ffffffff",
        "b3312fa7e23ee7e4988e056be3f82d19181d9c6efe8141120314088f5013875ac656398d8a2ed19d2a85c8edd3ec2aef", "invalid P384Element encoding"),
    listOf(1, 3, 132, 0, 35) to Curve("P521", "1" + "f".repeat(130),
        "0051953eb9618e1c9a1f929a21a0b68540eea2da725b99b315f3b8b489918ef109e156193951ec7e937b1652c0bd3bb1bf073573df883d2c34f1ef451fd46b503f00",
        "invalid P521Element encoding"),
)

/**
 * crypto/x509's `parsePublicKey`: the JSON of the Go key of a known algorithm, with its [algorithm] OID, its [params]
 * (empty if absent) and its key [data]. It throws an [X509Error] with the message of Go.
 * - RSA: `{"N", "E"}`. ECDSA: `{"Curve": {}, "X", "Y"}`. DSA: `{"P", "Q", "G", "Y"}`. ML-DSA: `{}`, because its fields are not exported.
 * - Ed25519: the base64 of the key.
 */
internal fun publicKeyValue(algorithm: List<Int>, params: ByteArray, data: ByteArray): Value = when (algorithm) {
    rsa -> {
        if (!params.contentEquals(byteArrayOf(5, 0))) throw X509Error("x509: RSA key missing NULL parameters")
        val der = DerReader(DerReader(data).read(Tags.SEQUENCE) ?: throw X509Error("x509: invalid RSA public key"))
        val n = der.read(Tags.INTEGER)?.let { orNull { parseInteger(it) } } ?: throw X509Error("x509: invalid RSA modulus")
        val e = der.read(Tags.INTEGER)?.let { orNull { parseInt64(it) } } ?: throw X509Error("x509: invalid RSA public exponent")
        if (n.signum() <= 0) throw X509Error("x509: RSA modulus is not a positive number")
        if (e <= 0) throw X509Error("x509: RSA public exponent is not a positive number")
        Obj.of("N" to Num(n), "E" to Num(e))
    }
    ecdsa -> {
        val curveOid = DerReader(params).read(Tags.OBJECT_IDENTIFIER)?.let { orNull { parseOid(it) } } ?: throw X509Error("x509: invalid ECDSA parameters")
        val curve = curves[curveOid] ?: throw X509Error("x509: unsupported elliptic curve")
        if (data.isEmpty() || data[0].toInt() != 4) throw X509Error("ecdsa: invalid uncompressed public key")
        curve.pointError(data)?.let { throw X509Error(it) }
        val x = BigInteger(1, data.copyOfRange(1, 1 + curve.elementLength))
        val y = BigInteger(1, data.copyOfRange(1 + curve.elementLength, data.size))
        Obj.of("Curve" to Obj.EMPTY, "X" to Num(x), "Y" to Num(y))
    }
    ed25519 -> {
        if (params.isNotEmpty()) throw X509Error("x509: Ed25519 key encoded with illegal parameters")
        if (data.size != 32) throw X509Error("x509: wrong Ed25519 public key size")
        bytesValue(data)
    }
    dsa -> {
        val y = DerReader(data).read(Tags.INTEGER)?.let { orNull { parseInteger(it) } } ?: throw X509Error("x509: invalid DSA public key")
        val der = DerReader(DerReader(params).read(Tags.SEQUENCE) ?: throw X509Error("x509: invalid DSA parameters"))
        val (p, q, g) = List(3) { der.read(Tags.INTEGER)?.let { orNull { parseInteger(it) } } ?: throw X509Error("x509: invalid DSA parameters") }
        if (listOf(y, p, q, g).any { it.signum() <= 0 }) throw X509Error("x509: zero or negative DSA parameter")
        Obj.of("P" to Num(p), "Q" to Num(q), "G" to Num(g), "Y" to Num(y))
    }
    else -> {
        if (params.isNotEmpty()) throw X509Error("x509: ML-DSA key encoded with illegal parameters")
        if (data.size != mldsaKeySizes[algorithm]) throw X509Error("mldsa: invalid public key length")
        Obj.EMPTY
    }
}
