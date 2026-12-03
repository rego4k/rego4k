package rego4k.stdlib.cryptography

import rego4k.builtins.BuiltinException
import rego4k.stdlib.go.asn1.Asn1Error
import rego4k.stdlib.go.asn1.Fields
import rego4k.stdlib.go.asn1.Tags
import rego4k.stdlib.go.asn1.parseInt64
import rego4k.stdlib.go.asn1.parseOid
import rego4k.stdlib.go.x509.PublicKey
import rego4k.stdlib.go.x509.X509Error
import rego4k.stdlib.go.x509.certificates.parseCertificate
import rego4k.stdlib.keys.Keys
import rego4k.values.*
import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.EdECPrivateKey
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.EdECPoint
import java.security.spec.EdECPublicKeySpec
import java.security.spec.NamedParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import rego4k.optins.Rego4kVolatile

/** `crypto.x509.parse_keypair`: OPA's `getTLSx509KeyPairFromString`, then Go's `tls.X509KeyPair`, with their errors. */
@Rego4kVolatile object KeyPairs {
    private const val BEGIN = "-----BEGIN"

    /**
     * The JSON of Go's `tls.Certificate` for the certificate text [cert] and the key text [key]. A text that does not
     * start with a PEM header is base64. OPA puts bytes that are not PEM in a `CERTIFICATE` or a `PRIVATE KEY` block.
     */
    fun parse(cert: String, key: String): Obj {
        fun pem(text: String, type: String): String {
            val bytes = if (text.startsWith(BEGIN)) text else String(X509.goStdDecode(text), Charsets.ISO_8859_1)
            if (bytes.startsWith(BEGIN)) return bytes
            val body = Base64.getEncoder().encodeToString(bytes.toByteArray(Charsets.ISO_8859_1)).chunked(64).joinToString("\n")
            return "$BEGIN $type-----\n$body\n-----END $type-----\n"
        }
        val certPem = pem(cert, "CERTIFICATE")
        val keyPem = pem(key, "PRIVATE KEY")
        return x509KeyPair(certPem, keyPem)
    }

    /** Go's `tls.X509KeyPair`. */
    @Rego4kVolatile fun x509KeyPair(certPem: String, keyPem: String): Obj {
        val blocks = Keys.pemBlocks(certPem)
        val certificates = blocks.filter { it.type == "CERTIFICATE" }
        if (certificates.isEmpty()) {
            val skipped = blocks.map { it.type }
            throw BuiltinException(when {
                skipped.isEmpty() -> "tls: failed to find any PEM data in certificate input"
                skipped.size == 1 && skipped[0].endsWith("PRIVATE KEY") ->
                    "tls: failed to find certificate PEM data in certificate input, but did find a private key; PEM inputs may have been switched"
                else -> "tls: failed to find \"CERTIFICATE\" PEM block in certificate input after skipping PEM blocks of the following types: [${skipped.joinToString(" ")}]"
            })
        }
        val keyBlocks = Keys.pemBlocks(keyPem)
        val keyIndex = keyBlocks.indexOfFirst { it.type == "PRIVATE KEY" || it.type.endsWith(" PRIVATE KEY") }
        if (keyIndex < 0) {
            val skipped = keyBlocks.map { it.type }
            throw BuiltinException(when {
                skipped.isEmpty() -> "tls: failed to find any PEM data in key input"
                skipped.size == 1 && skipped[0] == "CERTIFICATE" -> "tls: found a certificate rather than a key in the PEM for the private key"
                else -> "tls: failed to find PEM block with type ending in \"PRIVATE KEY\" in key input after skipping PEM blocks of the following types: [${skipped.joinToString(" ")}]"
            })
        }
        val leaf = try { parseCertificate(certificates[0].bytes) } catch (e: X509Error) { throw BuiltinException(e.message!!) }
        val privateKey = parsePrivateKey(keyBlocks[keyIndex].bytes)
        checkMatch(leaf.publicKey, privateKey)
        return Obj.of(
            "Certificate" to Arr(certificates.map { Str(Base64.getEncoder().encodeToString(it.bytes)) }), "PrivateKey" to GoPrivateKeys.json(privateKey),
            "OCSPStaple" to Null, "SignedCertificateTimestamps" to Null, "SupportedSignatureAlgorithms" to Null, "Leaf" to leaf.value,
        )
    }

    /**
     * Go's `tls.parsePrivateKey`: PKCS #8, then PKCS #1, then SEC 1. Go reads an X25519 key in PKCS #8, but it rejects
     * its type. If no form fits, the error has the error of PKCS #8.
     */
    @Rego4kVolatile fun parsePrivateKey(der: ByteArray): PrivateKey {
        try { return Keys.parsePrivateKeyPkcs8(der) } catch (e: Keys.KeyError) { }
        val isX25519 = try { KeyFactory.getInstance("XDH").generatePrivate(PKCS8EncodedKeySpec(der)); true } catch (e: GeneralSecurityException) { false }
        if (isX25519) throw BuiltinException("tls: found unknown private key type in PKCS#8 wrapping")
        try { return Keys.parsePkcs1(der) } catch (e: Exception) { }
        try { return Keys.parseSec1(der) } catch (e: Exception) { }
        throw BuiltinException("tls: failed to parse private key" + (pkcs8Error(der)?.let { ": $it" } ?: ""))
    }

    /**
     * The error of `x509.ParsePKCS8PrivateKey` for DER that is not a `pkcs8` struct, as Go's `asn1.Unmarshal` gives it,
     * or for an algorithm that Go does not know. Null for other errors: rego4k does not have their texts.
     */
    private fun pkcs8Error(der: ByteArray): String? = try {
        val key = Fields(Fields(der).read(Tags.SEQUENCE, "pkcs8").content)
        parseInt64(key.read(Tags.INTEGER, "int").content)
        val algorithm = Fields(key.read(Tags.SEQUENCE, "AlgorithmIdentifier").content)
        val oid = parseOid(algorithm.read(Tags.OBJECT_IDENTIFIER, "ObjectIdentifier").content).joinToString(".")
        algorithm.readOptional(null)
        key.read(Tags.OCTET_STRING, "[]uint8")
        if (oid in knownAlgorithms) null else "x509: PKCS#8 wrapping contained private key with unknown algorithm: $oid"
    } catch (e: Asn1Error) {
        e.message
    }

    /** The algorithms of the private keys that `x509.ParsePKCS8PrivateKey` knows: RSA, EC, Ed25519, X25519 and ML-DSA. */
    private val knownAlgorithms = setOf(
        "1.2.840.113549.1.1.1", "1.2.840.10045.2.1", "1.3.101.112", "1.3.101.110",
        "2.16.840.1.101.3.4.3.17", "2.16.840.1.101.3.4.3.18", "2.16.840.1.101.3.4.3.19",
    )

    /**
     * The check of `tls.X509KeyPair` that the private key belongs to the public key of the certificate. Go compares
     * the public values. Java does not give the public point of an EC or Ed25519 private key, so this function signs
     * a text and verifies the signature with the public key.
     */
    private fun checkMatch(public: PublicKey?, private: PrivateKey) {
        fun typeMismatch() = BuiltinException("tls: private key type does not match public key type")
        val matches = when (public) {
            is PublicKey.Rsa -> (private as? RSAPrivateCrtKey ?: throw typeMismatch()).let { it.modulus == public.n && it.publicExponent == BigInteger.valueOf(public.e) }
            is PublicKey.Ecdsa -> signs(private as? ECPrivateKey ?: throw typeMismatch(), "SHA256withECDSA",
                KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(public.x, public.y), public.curve.parameters)))
            is PublicKey.Ed25519 -> signs(private as? EdECPrivateKey ?: throw typeMismatch(), "Ed25519",
                KeyFactory.getInstance("Ed25519").generatePublic(EdECPublicKeySpec(NamedParameterSpec.ED25519, edPoint(public.key))))
            else -> throw BuiltinException("tls: unknown public key algorithm")
        }
        if (!matches) throw BuiltinException("tls: private key does not match public key")
    }

    /** The [private] key makes a signature that the [public] key verifies. */
    private fun signs(private: PrivateKey, algorithm: String, public: java.security.PublicKey): Boolean = try {
        val text = "rego4k".toByteArray()
        val signature = Signature.getInstance(algorithm).run { initSign(private); update(text); sign() }
        Signature.getInstance(algorithm).run { initVerify(public); update(text); verify(signature) }
    } catch (e: GeneralSecurityException) {
        false
    }

    /** The point of an Ed25519 public key: little-endian bytes of y, with the parity of x in the top bit. */
    private fun edPoint(key: ByteArray): EdECPoint {
        val bytes = key.reversedArray()
        val xOdd = bytes[0].toInt() and 0x80 != 0
        bytes[0] = (bytes[0].toInt() and 0x7f).toByte()
        return EdECPoint(xOdd, BigInteger(1, bytes))
    }
}
