package rego4k.stdlib.cryptography

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.types.ArrayType
import java.math.BigInteger
import java.security.PrivateKey
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.EdECPrivateKey
import java.security.interfaces.RSAPrivateCrtKey
import java.util.Base64
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.encodings.Base64 as GoBase64
import rego4k.stdlib.go.asn1.Asn1Error
import rego4k.stdlib.go.x509.X509Error
import rego4k.stdlib.go.x509.parseCertificateRequest
import rego4k.stdlib.go.x509.certificates.Certificate
import rego4k.stdlib.go.x509.certificates.parseCertificates
import rego4k.stdlib.go.x509.verification.VerifyOptions
import rego4k.stdlib.keys.Keys
import rego4k.stdlib.time.ClockBuiltin
import rego4k.optins.Rego4kVolatile

/** The `crypto.x509.*` and `crypto.parse_private_keys` builtins. They produce JSON with the Go shape (`x509.Certificate`, `pkix.Name`, JWK). */
object X509 {
    private fun b64u(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    private fun unsigned(i: BigInteger): ByteArray = i.toByteArray().let { if (it.size > 1 && it[0].toInt() == 0) it.copyOfRange(1, it.size) else it }

    /** Go's `base64.StdEncoding.DecodeString`. */
    @Rego4kVolatile fun goStdDecode(s: String): ByteArray =
        try { GoBase64.std.decode(s.toByteArray()) } catch (e: GoBase64.CorruptInputException) { throw BuiltinException(e.message ?: "illegal base64 data") }

    /**
     * OPA's `getX509CertsFromString`: the certificates of PEM text, of base64 of PEM, or of base64 of DER. Each PEM block
     * must be a certificate.
     */
    @Rego4kVolatile fun parseCerts(s: String): List<Certificate> {
        fun pemCertificates(pem: String) = Keys.pemBlocks(pem).map { block ->
            if (block.type != "CERTIFICATE") throw BuiltinException("PEM block type is '${block.type}', expected CERTIFICATE")
            block.bytes
        }.fold(ByteArray(0)) { all, bytes -> all + bytes }
        val der = if (s.startsWith("-----BEGIN")) pemCertificates(s) else {
            val decoded = goStdDecode(s)
            val text = String(decoded, Charsets.ISO_8859_1)
            if (text.startsWith("-----BEGIN")) pemCertificates(text) else decoded
        }
        return try { parseCertificates(der) } catch (e: X509Error) { throw BuiltinException(e.message!!) }
    }

    /** OPA's `extendedCert`: the JSON of Go's `x509.Certificate`, with the text of each URI in `URIStrings`. */
    @Rego4kVolatile fun certificateValue(c: Certificate): Value =
        c.value.with(Str("URIStrings"), if (c.extensions.uris.isEmpty()) Null else Arr(c.extensions.uris.map { it.string() }))

    private val invalid = Arr(listOf(Bool.FALSE, Arr.EMPTY))

    // ------------------------------------------------------------------ keys

    /**
     * The JWK of a private key, as `jwk.Import` of OPA's JWT library makes it for `crypto.x509.parse_rsa_private_key`.
     * The coordinates and the private value of an EC key have the size of the curve.
     */
    @Rego4kVolatile fun privateKeyJwk(key: PrivateKey): Obj = when (key) {
        is RSAPrivateCrtKey -> Obj.of(
            "kty" to Str("RSA"), "n" to Str(b64u(unsigned(key.modulus))), "e" to Str(b64u(unsigned(key.publicExponent))),
            "d" to Str(b64u(unsigned(key.privateExponent))), "p" to Str(b64u(unsigned(key.primeP))), "q" to Str(b64u(unsigned(key.primeQ))),
            "dp" to Str(b64u(unsigned(key.primeExponentP))), "dq" to Str(b64u(unsigned(key.primeExponentQ))), "qi" to Str(b64u(unsigned(key.crtCoefficient))),
        )
        is ECPrivateKey -> {
            val bits = key.params.curve.field.fieldSize
            val size = (bits + 7) / 8
            fun coordinate(i: BigInteger) = Str(b64u(unsigned(i).let { ByteArray(size - it.size) + it }))
            val point = GoPrivateKeys.publicPoint(key)
            Obj.of("kty" to Str("EC"), "crv" to Str("P-$bits"), "x" to coordinate(point.affineX), "y" to coordinate(point.affineY), "d" to coordinate(key.s))
        }
        is EdECPrivateKey -> {
            val seed = key.bytes.orElseThrow()
            Obj.of("kty" to Str("OKP"), "crv" to Str("Ed25519"), "x" to Str(b64u(GoPrivateKeys.ed25519(seed).copyOfRange(32, 64))), "d" to Str(b64u(seed)))
        }
        else -> throw BuiltinException("unsupported private key ${key.algorithm}")
    }

    /**
     * OPA's `getPrivateKeysFromPEMData`: the private keys of the PEM blocks of [pemData], or of the PEM blocks of its
     * base64 text. OPA gives Go's error for a key block that is not valid. rego4k does not have these texts, so it
     * skips such a block.
     */
    @Rego4kVolatile fun privateKeysFromPem(pemData: String): List<PrivateKey> {
        val pem = try { String(goStdDecode(pemData), Charsets.ISO_8859_1) } catch (e: BuiltinException) { pemData }
        return Keys.pemBlocks(pem).mapNotNull { b ->
            try {
                when (b.type) {
                    "RSA PRIVATE KEY" -> Keys.parsePkcs1(b.bytes)
                    "PRIVATE KEY" -> Keys.parsePrivateKeyPkcs8(b.bytes)
                    "EC PRIVATE KEY" -> Keys.parseSec1(b.bytes)
                    else -> null
                }
            } catch (e: Exception) { null }
        }
    }

    /**
     * The builtins that verify a certificate chain at the time of the [Clock], unless the options give `CurrentTime`.
     * See `rego4k.stdlib.time.clockBuiltins`.
     */
    @Rego4kVolatile fun <B : Builtin> clockBuiltins(builtin: ClockBuiltin<B>): List<B> = listOf(
        builtin("crypto.x509.parse_and_verify_certificates", Type.function("certs" to ScalarType.STRING, result = "output" to ArrayType(listOf(ScalarType.BOOLEAN, Type.arrayOf(Type.objectOf(ScalarType.STRING, Type.ANY))), null)),
            "Returns one or more certificates from the given string containing PEM\n" +
                "or base64 encoded DER certificates after verifying the supplied certificates form a complete\n" +
                "certificate chain back to a trusted root.\n" +
                "\n" +
                "The first certificate is treated as the root and the last is treated as the leaf,\n" +
                "with all others being treated as intermediates.",
        ) verify@{ clock, args ->
            val certs = try { parseCerts(args.str(0)) } catch (e: BuiltinException) { return@verify invalid }
            val chain = verifyCertificateChain(certs, VerifyOptions("", clock.now(), emptyList())) ?: return@verify invalid
            Arr(listOf(Bool.TRUE, Arr(chain.map { certificateValue(it) })))
        },
        builtin("crypto.x509.parse_and_verify_certificates_with_options", Type.function("certs" to ScalarType.STRING, "options" to Type.objectOf(ScalarType.STRING, Type.ANY), result = "output" to ArrayType(listOf(ScalarType.BOOLEAN, Type.arrayOf(Type.objectOf(ScalarType.STRING, Type.ANY))), null)),
            "Returns one or more certificates from the given string containing PEM\n" +
                "or base64 encoded DER certificates after verifying the supplied certificates form a complete\n" +
                "certificate chain back to a trusted root. A config option passed as the second argument can\n" +
                "be used to configure the validation options used.\n" +
                "\n" +
                "The first certificate is treated as the root and the last is treated as the leaf,\n" +
                "with all others being treated as intermediates.",
        ) verify@{ clock, args ->
            val options = args.obj(1)
            val certs = try { parseCerts(args.str(0)) } catch (e: BuiltinException) { return@verify invalid }
            // As OPA, this builtin gives the JSON of Go's certificates, without `URIStrings`.
            val chain = verifyCertificateChain(certs, verifyOptions(options, clock)) ?: return@verify invalid
            Arr(listOf(Bool.TRUE, Arr(chain.map { it.value })))
        },
    )

    val all = listOf(
        Builtin.Pure("crypto.x509.parse_certificates", Type.function("certs" to ScalarType.STRING, result = "output" to Type.arrayOf(Type.objectOf(ScalarType.STRING, Type.ANY))),
            description = "Returns zero or more certificates from the given encoded string containing\n" +
                "DER certificate data.\n" +
                "\n" +
                "If the input is empty, the function will return null. The input string should be a list of one or more\n" +
                "concatenated PEM blocks. The whole input of concatenated PEM blocks can optionally be Base64 encoded.",
        ) { args -> Arr(parseCerts(args.str(0)).map { certificateValue(it) }) },
        Builtin.Pure("crypto.x509.parse_certificate_request", Type.function("csr" to ScalarType.STRING, result = "output" to Type.objectOf(ScalarType.STRING, Type.ANY)), description = "Returns a PKCS #10 certificate signing request from the given PEM-encoded PKCS#10 certificate signing request.") { args ->
            // As OPA, decode the input as base64, unless it starts with the PEM header of a certificate request.
            // The first PEM block in the bytes must be a certificate request. Without a PEM block, the bytes are DER.
            val input = args.str(0)
            val bytes = if (input.startsWith("-----BEGIN CERTIFICATE REQUEST-----")) input.toByteArray() else goStdDecode(input)
            val block = Keys.pemDecode(String(bytes, Charsets.ISO_8859_1))
            if (block != null && block.type != "CERTIFICATE REQUEST") throw BuiltinException("invalid PEM-encoded certificate signing request")
            try {
                parseCertificateRequest(block?.bytes ?: bytes)
            } catch (e: Asn1Error) {
                throw BuiltinException(e.message!!)
            } catch (e: X509Error) {
                throw BuiltinException(e.message!!)
            }
        },
        Builtin.Pure("crypto.x509.parse_keypair", Type.function("cert" to ScalarType.STRING, "pem" to ScalarType.STRING, result = "output" to Type.objectOf(ScalarType.STRING, Type.ANY)), description = "Returns a valid key pair") { args ->
            // OPA reads the certificate first. Its error for the key also names operand 1.
            val cert = args.str(0)
            KeyPairs.parse(cert, (args[1] as? Str)?.value ?: throw typeError(1, args[1], "string"))
        },
        Builtin.Pure("crypto.x509.parse_rsa_private_key", Type.function("pem" to ScalarType.STRING, result = "output" to Type.objectOf(ScalarType.STRING, Type.ANY)), description = "Returns a JWK for signing a JWT from the given PEM-encoded RSA private key.") { args ->
            // As OPA: a text that is not PEM must be base64. The JWK is of the first key, also if it is not RSA.
            val s = args.str(0)
            if (s.isEmpty()) throw BuiltinException("input PEM data was empty")
            val pem = if (s.startsWith("-----BEGIN")) s else String(goStdDecode(s), Charsets.ISO_8859_1)
            privateKeysFromPem(pem).firstOrNull()?.let { privateKeyJwk(it) } ?: Null
        },
        Builtin.Pure("crypto.parse_private_keys", Type.function("keys" to ScalarType.STRING, result = "output" to Type.arrayOf(Type.objectOf(ScalarType.STRING, Type.ANY))),
            description = "Returns zero or more private keys from the given encoded string containing DER certificate data.\n" +
                "\n" +
                "If the input is empty, the function will return null. The input string should be a list of one or more concatenated PEM blocks. The whole input of concatenated PEM blocks can optionally be Base64 encoded.",
        ) { args ->
            val s = args.str(0)
            if (s.isEmpty()) return@Pure Null
            Arr(privateKeysFromPem(s).map { GoPrivateKeys.json(it) })
        },
    )
}
