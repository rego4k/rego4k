package rego4k.stdlib.cryptography

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.types.ArrayType
import java.math.BigInteger
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.RSAPrivateCrtKey
import java.security.cert.X509Certificate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.go.GoUrl
import rego4k.stdlib.keys.Der
import rego4k.stdlib.keys.Keys

/** The `crypto.x509.*` and `crypto.parse_private_keys` builtins. They produce JSON with the Go shape (`x509.Certificate`, `pkix.Name`, JWK). */
internal object X509 {
    private val b64 = Base64.getEncoder()
    private fun b64u(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    private fun unsigned(i: BigInteger): ByteArray = i.toByteArray().let { if (it.size > 1 && it[0].toInt() == 0) it.copyOfRange(1, it.size) else it }

    /** Like Go's `base64.StdEncoding.DecodeString`. Padding is necessary. */
    fun goStdDecode(s: String): ByteArray {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val bad = s.indexOfFirst { it !in alphabet && it != '=' }
        if (bad >= 0) throw BuiltinException("illegal base64 data at input byte $bad")
        if (s.length % 4 != 0) throw BuiltinException("illegal base64 data at input byte ${s.length - s.length % 4}")
        return try { Base64.getDecoder().decode(s) } catch (e: IllegalArgumentException) { throw BuiltinException("illegal base64 data at input byte ${s.indexOf('=')}") }
    }

    /** Accepts PEM text, base64 of PEM, or base64 of DER. Returns (isPem, bytes-or-text). */
    private fun pemOrDer(s: String): Pair<String?, ByteArray?> {
        if (s.startsWith("-----BEGIN")) return s to null
        val raw = goStdDecode(s)
        val text = String(raw, Charsets.ISO_8859_1)
        return if (text.startsWith("-----BEGIN")) text to null else null to raw
    }

    // ------------------------------------------------------------------ names

    private val nameFields = linkedMapOf(
        "2.5.4.6" to "Country", "2.5.4.10" to "Organization", "2.5.4.11" to "OrganizationalUnit",
        "2.5.4.7" to "Locality", "2.5.4.8" to "Province", "2.5.4.9" to "StreetAddress", "2.5.4.17" to "PostalCode",
    )

    private fun oid(bytes: ByteArray): List<Long> {
        val out = ArrayList<Long>()
        var v = 0L
        for ((i, b) in bytes.withIndex()) {
            v = (v shl 7) or (b.toLong() and 0x7f)
            if (b.toInt() and 0x80 == 0) {
                if (out.isEmpty() && i >= 0) { val first = minOf(v / 40, 2); out += first; out += v - first * 40 } else out += v
                v = 0
            }
        }
        return out
    }

    private fun derString(n: Der.Node): String = when (n.tag) {
        0x1e -> String(n.content, Charsets.UTF_16BE)
        else -> String(n.content, Charsets.UTF_8)
    }

    /** Makes a `pkix.Name` from a DER Name (SEQUENCE of SET of AttributeTypeAndValue). */
    fun name(der: Der.Node): Obj {
        val multi = LinkedHashMap<String, MutableList<Value>>()
        var cn = ""; var serial = ""
        val names = ArrayList<Value>()
        for (set in der.children) for (atv in set.children) {
            val o = oid(atv.children[0].content)
            val key = o.joinToString(".")
            val value = derString(atv.children[1])
            names += Obj(listOf(Str("Type") to Arr(o.map { Num(it) }), Str("Value") to Str(value)))
            when (key) {
                "2.5.4.3" -> cn = value
                "2.5.4.5" -> serial = value
                else -> nameFields[key]?.let { multi.getOrPut(it) { ArrayList() } += Str(value) }
            }
        }
        val out = ArrayList<Pair<Value, Value>>()
        for (f in nameFields.values) out += Str(f) to (multi[f]?.let { Arr(it) } ?: Null)
        out += Str("SerialNumber") to Str(serial)
        out += Str("CommonName") to Str(cn)
        out += Str("Names") to Arr(names)
        out += Str("ExtraNames") to Null
        return Obj(out)
    }

    private fun listOrNull(xs: List<String>): Value = if (xs.isEmpty()) Null else Arr(xs.map { Str(it) })

    private val rfc3339 = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")

    fun certToValue(c: X509Certificate): Obj {
        val tbs = Der.parse(c.tbsCertificate)
        // tbs: [0] version?, serial, sigAlg, issuer, validity, subject, spki, ...
        val idx = if (tbs.children[0].tag == 0xa0) 1 else 0
        val issuer = name(tbs.children[idx + 2])
        val subject = name(tbs.children[idx + 4])
        val sans = try { c.subjectAlternativeNames } catch (e: Exception) { null } ?: emptyList()
        fun san(type: Int) = sans.filter { it[0] == type }.map { it[1].toString() }
        val out = ArrayList<Pair<Value, Value>>()
        out += Str("Raw") to Str(b64.encodeToString(c.encoded))
        out += Str("RawTBSCertificate") to Str(b64.encodeToString(c.tbsCertificate))
        out += Str("RawSubjectPublicKeyInfo") to Str(b64.encodeToString(c.publicKey.encoded))
        out += Str("Signature") to Str(b64.encodeToString(c.signature))
        out += Str("Version") to Num(c.version)
        out += Str("SerialNumber") to Num(c.serialNumber)
        out += Str("Issuer") to issuer
        out += Str("Subject") to subject
        out += Str("NotBefore") to Str(rfc3339.format(c.notBefore.toInstant().atOffset(ZoneOffset.UTC)))
        out += Str("NotAfter") to Str(rfc3339.format(c.notAfter.toInstant().atOffset(ZoneOffset.UTC)))
        out += Str("IsCA") to Bool(c.basicConstraints >= 0)
        out += Str("BasicConstraintsValid") to Bool(c.basicConstraints >= 0 || c.getExtensionValue("2.5.29.19") != null)
        out += Str("DNSNames") to listOrNull(san(2))
        out += Str("EmailAddresses") to listOrNull(san(1))
        out += Str("IPAddresses") to listOrNull(san(7))
        out += Str("URIs") to listOrNull(san(6)).let { v -> if (v is Arr) Arr(v.items.map { u -> Obj.of("Scheme" to Str(GoUrl.parse((u as Str).value).scheme)) }) else v }
        out += Str("URIStrings") to listOrNull(san(6))
        return Obj(out)
    }

    fun parseCerts(s: String): List<X509Certificate> {
        val (pem, der) = pemOrDer(s)
        if (pem != null) {
            val blocks = Keys.pemBlocks(pem).filter { it.type == "CERTIFICATE" }
            if (blocks.isEmpty()) throw BuiltinException("failed to find any PEM certificates")
            return blocks.map { try { Keys.parseCertificate(it.bytes) } catch (e: Exception) { throw BuiltinException("x509: malformed certificate") } }
        }
        return try {
            java.security.cert.CertificateFactory.getInstance("X.509").generateCertificates(der!!.inputStream()).map { it as X509Certificate }
                .ifEmpty { throw BuiltinException("x509: malformed certificate") }
        } catch (e: java.security.cert.CertificateException) { throw BuiltinException("x509: malformed certificate") }
    }

    private fun verifyChain(certs: List<X509Certificate>): Boolean {
        if (certs.isEmpty()) return false
        return try {
            for (i in certs.indices) {
                val c = certs[i]
                c.checkValidity()
                val issuer = if (i + 1 < certs.size) certs[i + 1] else c
                c.verify(issuer.publicKey)
            }
            true
        } catch (e: Exception) { false }
    }

    // ------------------------------------------------------------------ keys

    fun privateKeyJwk(k: java.security.PrivateKey): Obj = when (k) {
        is RSAPrivateCrtKey -> Obj.of(
            "kty" to Str("RSA"), "n" to Str(b64u(unsigned(k.modulus))), "e" to Str(b64u(unsigned(k.publicExponent))),
            "d" to Str(b64u(unsigned(k.privateExponent))), "p" to Str(b64u(unsigned(k.primeP))), "q" to Str(b64u(unsigned(k.primeQ))),
            "dp" to Str(b64u(unsigned(k.primeExponentP))), "dq" to Str(b64u(unsigned(k.primeExponentQ))), "qi" to Str(b64u(unsigned(k.crtCoefficient))),
        )
        is ECPrivateKey -> {
            val size = (k.params.curve.field.fieldSize + 7) / 8
            val crv = when (size) { 32 -> "P-256"; 48 -> "P-384"; else -> "P-521" }
            Obj.of("kty" to Str("EC"), "crv" to Str(crv), "d" to Str(b64u(unsigned(k.s).let { ByteArray(maxOf(0, size - it.size)) + it })))
        }
        else -> Obj.of("kty" to Str(k.algorithm))
    }

    private fun privateKeysFromPem(pem: String): List<java.security.PrivateKey> = Keys.pemBlocks(pem).mapNotNull { b ->
        try {
            when (b.type) {
                "RSA PRIVATE KEY" -> Keys.parsePkcs1(b.bytes)
                "PRIVATE KEY" -> Keys.parsePrivateKeyPkcs8(b.bytes)
                "EC PRIVATE KEY" -> {
                    // SEC1: to wrap it as PKCS#8 is complex. Thus parse the scalar and the curve OID.
                    val seq = Der.parse(b.bytes).children
                    val d = BigInteger(1, seq[1].content)
                    val curveOid = oid(seq.first { it.tag == 0xa0 }.children[0].content).joinToString(".")
                    val crv = when (curveOid) { "1.2.840.10045.3.1.7" -> "secp256r1"; "1.3.132.0.34" -> "secp384r1"; else -> "secp521r1" }
                    val p = java.security.AlgorithmParameters.getInstance("EC").apply { init(java.security.spec.ECGenParameterSpec(crv)) }
                    java.security.KeyFactory.getInstance("EC").generatePrivate(java.security.spec.ECPrivateKeySpec(d, p.getParameterSpec(java.security.spec.ECParameterSpec::class.java)))
                }
                else -> null
            }
        } catch (e: Exception) { null }
    }

    val all = listOf(
        Builtin("crypto.x509.parse_certificates", Type.function(ScalarType.STRING, result = Type.arrayOf(Type.objectOf(ScalarType.STRING, Type.ANY)))) { args -> Arr(parseCerts(args.str(0)).map { certToValue(it) }) },
        Builtin("crypto.x509.parse_and_verify_certificates", Type.function(ScalarType.STRING, result = ArrayType(listOf(ScalarType.BOOLEAN, Type.arrayOf(Type.objectOf(ScalarType.STRING, Type.ANY))), null))) { args ->
            val certs = try { parseCerts(args.str(0)) } catch (e: BuiltinException) { return@Builtin Arr(listOf(Bool.FALSE, Arr.EMPTY)) }
            // The input has the root first and the leaf last. The builtin reports the verified chain with the leaf first, as Go's `Verify` does.
            val chain = certs.reversed()
            if (verifyChain(chain)) Arr(listOf(Bool.TRUE, Arr(chain.map { certToValue(it) }))) else Arr(listOf(Bool.FALSE, Arr.EMPTY))
        },
        Builtin("crypto.x509.parse_and_verify_certificates_with_options", Type.function(ScalarType.STRING, Type.objectOf(ScalarType.STRING, Type.ANY), result = ArrayType(listOf(ScalarType.BOOLEAN, Type.arrayOf(Type.objectOf(ScalarType.STRING, Type.ANY))), null))) { args ->
            val input = args.str(0)
            val options = args.obj(1)
            val certs = try { parseCerts(input) } catch (e: BuiltinException) { return@Builtin Arr(listOf(Bool.FALSE, Arr.EMPTY)) }
            val verifyOptions = VerifyOptions.of(options)
            // The input has the root first and the leaf last, and at least 2 certificates.
            val chain = certs.reversed()
            if (certs.size >= 2 && VerifyOptions.verify(chain, verifyOptions)) Arr(listOf(Bool.TRUE, Arr(chain.map { certToValue(it) })))
            else Arr(listOf(Bool.FALSE, Arr.EMPTY))
        },
        Builtin("crypto.x509.parse_certificate_request", Type.function(ScalarType.STRING, result = Type.objectOf(ScalarType.STRING, Type.ANY))) { args ->
            val (pem, der0) = pemOrDer(args.str(0))
            val der = if (pem != null) Keys.pemBlocks(pem).firstOrNull { it.type == "CERTIFICATE REQUEST" }?.bytes ?: throw BuiltinException("invalid PEM-encoded certificate signing request")
            else der0!!
            val info = try { Der.parse(der).children[0] } catch (e: Exception) { throw BuiltinException("asn1: structure error: tags don't match") }
            if (info.children.size < 3) throw BuiltinException("asn1: structure error: tags don't match")
            Obj(listOf(
                Str("Raw") to Str(b64.encodeToString(der)),
                Str("RawTBSCertificateRequest") to Str(b64.encodeToString(info.raw)),
                Str("Version") to Num(BigInteger(info.children[0].content)),
                Str("Subject") to name(info.children[1]),
            ))
        },
        Builtin("crypto.x509.parse_keypair", Type.function(ScalarType.STRING, ScalarType.STRING, result = Type.objectOf(ScalarType.STRING, Type.ANY))) { args ->
            fun pemText(s: String) = if (s.startsWith("-----BEGIN")) s else String(goStdDecode(s), Charsets.ISO_8859_1)
            val certBlocks = Keys.pemBlocks(pemText(args.str(0))).filter { it.type == "CERTIFICATE" }
            if (certBlocks.isEmpty()) throw BuiltinException("tls: failed to find any PEM data in certificate input")
            val keys = privateKeysFromPem(pemText(args.str(1)))
            if (keys.isEmpty()) throw BuiltinException("tls: failed to find any PEM data in key input")
            val leaf = Keys.parseCertificate(certBlocks[0].bytes)
            Obj(listOf(
                Str("Certificate") to Arr(certBlocks.map { Str(b64.encodeToString(it.bytes)) }),
                Str("PrivateKey") to privateKeyJwk(keys[0]),
                Str("Leaf") to certToValue(leaf),
            ))
        },
        Builtin("crypto.x509.parse_rsa_private_key", Type.function(ScalarType.STRING, result = Type.objectOf(ScalarType.STRING, Type.ANY))) { args ->
            val s = args.str(0)
            val pem = if (s.startsWith("-----BEGIN")) s else String(goStdDecode(s), Charsets.ISO_8859_1)
            val key = privateKeysFromPem(pem).firstOrNull() as? RSAPrivateCrtKey ?: throw BuiltinException("failed to parse PEM block containing the key")
            privateKeyJwk(key)
        },
        Builtin("crypto.parse_private_keys", Type.function(ScalarType.STRING, result = Type.arrayOf(Type.objectOf(ScalarType.STRING, Type.ANY)))) { args ->
            val s = args.str(0)
            if (s.isEmpty()) return@Builtin Null
            val pem = if (s.startsWith("-----BEGIN")) s else try { String(goStdDecode(s), Charsets.ISO_8859_1) } catch (e: BuiltinException) { return@Builtin Arr.EMPTY }
            Arr(privateKeysFromPem(pem).map { privateKeyJwk(it) })
        },
    )
}
