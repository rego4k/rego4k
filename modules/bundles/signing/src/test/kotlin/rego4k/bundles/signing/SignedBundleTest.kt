package rego4k.bundles.signing

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.bundles.archives.BundleArchive
import rego4k.bundles.errors.BundleException
import rego4k.bundles.signing.config.KeyConfig
import rego4k.bundles.signing.config.SigningConfig
import rego4k.bundles.signing.config.VerificationConfig
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.algorithms.SignatureEncoding
import rego4k.stdlib.stdlib
import rego4k.values.*
import rego4k.yaml.yaml
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import java.security.MessageDigest
import java.util.Base64
import kotlin.io.path.createDirectories
import kotlin.io.path.inputStream
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import rego4k.re2.Re2Engine

class SignedBundleTest {
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml)

    /** The example bundles and keys. See `examples/README.md`. Gradle runs the tests in the directory of the module. */
    private val examples = Path.of("src/test/kotlin/rego4k/bundles/signing/examples")

    private fun key(name: String) = examples.resolve("keys/$name").readText()
    private fun files(algorithm: String) = examples.resolve("signed/$algorithm.tar.gz").inputStream().use { BundleArchive.read(it) }

    /** The files with [content] at [path], in place of the file at [path]. */
    private fun List<Pair<String, ByteArray>>.with(path: String, content: String) = without(path) + (path to content.toByteArray())

    private fun List<Pair<String, ByteArray>>.without(path: String) = filter { it.first != path }

    /** The public key (or the secret) for each algorithm, and the key ID that `opa build` uses. */
    private fun verification(algorithm: String, scope: String = "") = VerificationConfig(
        mapOf(
            "default" to KeyConfig(
                when (algorithm.take(2)) {
                    "HS" -> key("hmac-secret.txt")
                    "ES" -> key("ec${algorithm.drop(2)}-public.pem")
                    "Ed" -> key("ed25519-public.pem")
                    else -> key("rsa-public.pem")
                },
                algorithm,
                scope,
            ),
        ),
    )

    private fun allowed(bundle: Bundle) = bundle.compile(rego).eval("data.authz.allow", Obj.of("user" to Str("alice")), bundle.data(rego))

    @ParameterizedTest
    @ValueSource(strings = ["RS256", "RS384", "RS512", "PS256", "PS384", "PS512", "ES256", "ES384", "ES512", "HS256", "HS384", "HS512", "EdDSA"])
    fun `verifies a bundle that opa build signed`(algorithm: String) {
        assertEquals(Bool.TRUE, allowed(SignedBundle.verify(files(algorithm), verification(algorithm), rego)))
    }

    @ParameterizedTest
    @ValueSource(strings = ["RS256", "PS512", "ES256", "ES384", "ES512", "HS256", "EdDSA"])
    fun `verifies a bundle that it signed`(algorithm: String) {
        val privateKey = when (algorithm.take(2)) {
            "HS" -> key("hmac-secret.txt")
            "ES" -> key("ec${algorithm.drop(2)}-private.pem")
            "Ed" -> key("ed25519-private.pem")
            else -> key("rsa-private.pem")
        }
        val bundle = SignedBundle.verify(files("RS256"), verification("RS256"), rego)
        val out = ByteArrayOutputStream().also { bundle.writeSigned(it, SigningConfig(privateKey, algorithm, keyId = "default"), rego) }
        assertEquals(bundle, SignedBundle.read(out.toByteArray().inputStream(), verification(algorithm), rego))
    }

    @Test
    fun `verifies a signed bundle directory`(@TempDir dir: Path) {
        for ((path, content) in files("RS256")) dir.resolve(path.removePrefix("/")).apply { parent.createDirectories() }.writeBytes(content)
        assertEquals(Bool.TRUE, allowed(SignedBundle.read(dir, verification("RS256"), rego)))
    }

    @Test
    fun `verifies with each kind of public key that OPA reads`() {
        for (pem in listOf("rsa-public-pkcs1.pem", "rsa-cert.pem", "rsa-private.pem", "rsa-private-pkcs1.pem")) {
            SignedBundle.verify(files("RS256"), VerificationConfig(mapOf("default" to KeyConfig(key(pem)))), rego)
        }
        SignedBundle.verify(files("ES384"), VerificationConfig(mapOf("default" to KeyConfig(key("ec384-private-sec1.pem"), "ES384"))), rego)
        SignedBundle.verify(files("ES256"), VerificationConfig(mapOf("default" to KeyConfig(key("ec256-private.pem"), "ES256"))), rego)
        SignedBundle.verify(files("EdDSA"), VerificationConfig(mapOf("default" to KeyConfig(key("ed25519-private.pem"), "EdDSA"))), rego)
    }

    /** As Go's `pem.Decode` does, the reader ignores the text before a block, the headers of a block, and `\r`. */
    @Test
    fun `reads a PEM key as Go does`() {
        val public = key("rsa-public.pem")
        val lines = public.lines()
        for (pem in listOf(
            "Some leading text\n" + lines.first() + "\nComment: hello\n\n" + lines.drop(1).joinToString("\n"),
            public.replace("\n", "\r\n"),
            "-----BEGIN PUBLIC KEY-----\n!!!\n-----END PUBLIC KEY-----\n" + public,
            key("rsa-cert.pem") + public,
        )) SignedBundle.verify(files("RS256"), VerificationConfig(mapOf("default" to KeyConfig(pem))), rego)
    }

    @Test
    fun `an RSA key with less than 1024 bits is an error, as in Go`() {
        val insecure = "crypto/rsa: 512-bit keys are insecure (see https://go.dev/pkg/crypto/rsa#hdr-Minimum_key_size)"
        val sign = assertThrows<BundleException> { Bundle.of(listOf("a.rego" to "package a\n".toByteArray())).writeSigned(ByteArrayOutputStream(), SigningConfig(key("rsa512-private.pem")), rego) }
        assertEquals("failed to sign payload with RS256: $insecure", sign.message)
        val verify = assertThrows<BundleException> { SignedBundle.verify(files("RS256"), VerificationConfig(mapOf("default" to KeyConfig(key("rsa512-private.pem")))), rego) }
        assertEquals("failed to verify JWT signature: $insecure", verify.message)
    }

    @Test
    fun `signs with each kind of private key that OPA reads`() {
        val bundle = Bundle.of(listOf("a.rego" to "package a\n".toByteArray()))
        for ((pem, algorithm, public) in listOf(
            Triple("rsa-private-pkcs1.pem", "RS256", "rsa-public.pem"),
            Triple("ec256-private-sec1.pem", "ES256", "ec256-public.pem"),
        )) {
            val out = ByteArrayOutputStream().also { bundle.writeSigned(it, SigningConfig(key(pem), algorithm, keyId = "k"), rego) }
            SignedBundle.read(out.toByteArray().inputStream(), VerificationConfig(mapOf("k" to KeyConfig(key(public), algorithm))), rego)
        }
    }

    @Test
    fun `the scope of the signature must be the scope of the config or the key`() {
        val config = VerificationConfig(mapOf("global_key" to KeyConfig(key("rsa-public.pem"), scope = "read")))
        SignedBundle.verify(files("RS256-scope"), config, rego)
        assertEquals("scope mismatch", assertThrows<BundleException> { SignedBundle.verify(files("RS256-scope"), config.copy(scope = "write"), rego) }.message)
    }

    @Test
    fun `a signature with the wrong key fails`() {
        val e = assertThrows<BundleException> { SignedBundle.verify(files("RS256"), verification("PS256").copy(publicKeys = mapOf("default" to KeyConfig(key("ec256-public.pem"), "ES256"))), rego) }
        assertEquals("failed to verify JWT signature", e.message)
    }

    @Test
    fun `a file that changed after the signature fails`() {
        val files = files("RS256").with("/authz/policy.rego", "package authz\n\nallow := true\n")
        val e = assertThrows<BundleException> { SignedBundle.verify(files, verification("RS256"), rego) }
        assertEquals(true, e.message!!.startsWith("authz/policy.rego: digest mismatch"))
    }

    @Test
    fun `a JSON file keeps its digest when only its whitespace and key order change`() {
        val files = files("RS256").with("/data.json", "{ \"roles\" : {\"admin\": {\"users\": [\"alice\"]}}, \"limits\": {\"max\": 3} }")
        SignedBundle.verify(files, verification("RS256"), rego)
    }

    @Test
    fun `each file must be in the signature, unless the config excludes it`() {
        val files = files("RS256") + ("policy.wasm" to byteArrayOf(0, 97, 115, 109))
        assertEquals("file policy.wasm not included in bundle signature", assertThrows<BundleException> { SignedBundle.verify(files, verification("RS256"), rego) }.message)
        SignedBundle.verify(files, verification("RS256").copy(excludeFiles = listOf("*.wasm")), rego)
    }

    /** OPA read the signatures from each file whose name ends with `signatures.json` (#9289). */
    @Test
    fun `a file with a name that only ends as the signatures file is a file of the bundle`() {
        val files = files("RS256") + ("foo.signatures.json" to "{}".toByteArray())
        assertEquals("file foo.signatures.json not included in bundle signature", assertThrows<BundleException> { SignedBundle.verify(files, verification("RS256"), rego) }.message)
    }

    /** OPA 1.23.0 gives the same message. The first entry uses the digest in the signature. */
    @Test
    fun `a second file at the path of a signed file is not in the signature, as in OPA`() {
        val files = files("RS256") + ("/data.json" to "{}".toByteArray())
        assertEquals("file data.json not included in bundle signature", assertThrows<BundleException> { SignedBundle.verify(files, verification("RS256"), rego) }.message)
    }

    @Test
    fun `two signatures files are an error, as in OPA`() {
        val files = files("RS256").let { it + it.single { (path, _) -> path == "/${SignedBundle.SIGNATURES_FILE}" } }
        val e = assertThrows<BundleException> { SignedBundle.verify(files, verification("RS256"), rego) }
        assertEquals("bundle contains multiple signatures files: \"/.signatures.json\" and \"/.signatures.json\"", e.message)
    }

    /** OPA cannot verify a file at the same path as another file, because the signature has one digest for each path. */
    @Test
    fun `a bundle with two data files at the same path cannot be signed`() {
        val bundle = Bundle.of(listOf("data.json" to """{"a": 1}""".toByteArray(), "data.json" to """{"b": 2}""".toByteArray()))
        val e = assertThrows<BundleException> { bundle.writeSigned(ByteArrayOutputStream(), SigningConfig(key("rsa-private.pem")), rego) }
        assertEquals("OPA cannot verify a signed bundle with two files at the path data.json", e.message)
    }

    /** As OPA does, the reader removes only a `/` at the start of a path to find the file in the signature. */
    @Test
    fun `a file at a path that starts with dot and slash is not in the signature, as in OPA`() {
        val files = files("RS256").without("/data.json") + ("./data.json" to files("RS256").single { it.first == "/data.json" }.second)
        assertEquals("file ./data.json not included in bundle signature", assertThrows<BundleException> { SignedBundle.verify(files, verification("RS256"), rego) }.message)
    }

    @Test
    fun `a bad exclude_files pattern excludes no file`() {
        val files = files("RS256") + ("-x" to byteArrayOf(0))
        val config = verification("RS256").copy(excludeFiles = listOf("[a-]*", "["))
        assertEquals("file -x not included in bundle signature", assertThrows<BundleException> { SignedBundle.verify(files, config, rego) }.message)
    }

    @Test
    fun `each file in the signature must be in the bundle`() {
        val e = assertThrows<BundleException> { SignedBundle.verify(files("RS256").without("/data.json"), verification("RS256"), rego) }
        assertEquals("file(s) [data.json] specified in bundle signatures but not found in the target bundle", e.message)
    }

    /** GHSA-g2pf-6v5v-qcc8: OPA accepted an unsigned bundle when the config had no key ID. */
    @Test
    fun `a bundle with no signature fails with a key ID and without one, unless the signature is optional`() {
        val files = files("RS256").without("/${SignedBundle.SIGNATURES_FILE}")
        for (config in listOf(VerificationConfig(emptyMap()), verification("RS256"), verification("RS256").copy(keyId = "default"))) {
            assertEquals("bundle missing .signatures.json file", assertThrows<BundleException> { SignedBundle.verify(files, config, rego) }.message)
        }
        SignedBundle.verify(files, verification("RS256").copy(signatureRequired = false), rego)
    }

    /** GHSA-g2pf-6v5v-qcc8: OPA accepted an unsigned delta bundle in the place of a signed bundle. */
    @Test
    fun `a delta bundle is an error`() {
        val delta = listOf("/patch.json" to """{"data": [{"op": "upsert", "path": "/admins", "value": ["mallory"]}]}""".toByteArray())
        assertEquals("delta bundles are not supported: /patch.json", assertThrows<BundleException> { SignedBundle.verify(delta, verification("RS256"), rego) }.message)
    }

    @Test
    fun `a signature file that is not at the root is an error`() {
        val files = files("RS256") + ("x/.signatures.json" to "{}".toByteArray())
        assertEquals("bundle file \"x/.signatures.json\" must be at the bundle root", assertThrows<BundleException> { SignedBundle.verify(files, verification("RS256"), rego) }.message)
    }

    @Test
    fun `a signatures file with no signatures and no plugin is the same as no file`() {
        for (text in listOf("{}", "null", """{"signatures": null, "plugin": ""}""")) {
            val files = files("RS256").with("/${SignedBundle.SIGNATURES_FILE}", text)
            assertEquals("bundle missing .signatures.json file", assertThrows<BundleException> { SignedBundle.verify(files, verification("RS256"), rego) }.message)
            SignedBundle.verify(files, verification("RS256").copy(signatureRequired = false), rego)
        }
    }

    /** The messages come from OPA 1.23.0. */
    @Test
    fun `a signatures file of the wrong type is an error, with the message of Go`() {
        for ((text, message) in listOf(
            "\"x\"" to "json: cannot unmarshal string into Go value of type bundle.SignaturesConfig",
            """{"signatures": "x"}""" to "json: cannot unmarshal string into Go struct field SignaturesConfig.signatures of type []string",
            """{"signatures": [1]}""" to "json: cannot unmarshal number into SignaturesConfig.signatures.0 of type string",
        )) {
            val files = files("RS256").with("/${SignedBundle.SIGNATURES_FILE}", text)
            assertEquals("bundle load failed on signatures decode: $message", assertThrows<BundleException> { SignedBundle.verify(files, verification("RS256"), rego) }.message)
        }
    }

    private val policy = "package p\n\nx := 1\n".toByteArray()
    private val policyHash = MessageDigest.getInstance("SHA-256").digest(policy).joinToString("") { "%02x".format(it) }

    /** A bundle with `p.rego` and a HS256 token, with the secret `secret`, for the [payload] JSON text. */
    private fun signedWith(payload: String, signatureSuffix: String = ""): List<Pair<String, ByteArray>> {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val input = encoder.encodeToString("""{"alg":"HS256"}""".toByteArray()) + "." + encoder.encodeToString(payload.toByteArray())
        val token = input + "." + encoder.encodeToString(SignatureAlgorithm.HS256.sign("secret", input.toByteArray(), SignatureEncoding.JWS)) + signatureSuffix
        return listOf("p.rego" to policy, SignedBundle.SIGNATURES_FILE to """{"signatures": ["$token"]}""".toByteArray())
    }

    private val hmac = VerificationConfig(mapOf("default" to KeyConfig("secret", "HS256")), keyId = "default")

    /** The results and the messages come from OPA 1.23.0. */
    @Test
    fun `the payload is read as OPA reads it into its Go struct`() {
        val file = """{"NAME": "p.rego", "Hash": "$policyHash", "ALGORITHM": "SHA-256"}"""
        SignedBundle.verify(signedWith("""{"FILES": [$file]}"""), hmac, rego)
        for ((payload, message) in listOf(
            """{"files": [$file], "scope": 5}""" to "json: cannot unmarshal number into Go struct field DecodedSignature.scope of type string",
            """{"files": {"a": 1}}""" to "json: cannot unmarshal object into Go struct field DecodedSignature.files of type []bundle.FileInfo",
            """{"files": [{"name": 1}]}""" to "json: cannot unmarshal number into Go struct field DecodedSignature.files.0.name of type string",
            """{"files": ["x"]}""" to "json: cannot unmarshal string into DecodedSignature.files.0 of type bundle.FileInfo",
            """{"files": [$file], "iat": 1.5}""" to "json: cannot unmarshal number 1.5 into Go struct field DecodedSignature.iat of type int64",
            """{"files": [$file], "iss": 1}""" to "json: cannot unmarshal number into Go struct field DecodedSignature.iss of type string",
            """{"scope": 5, "files": [{"name": 1}]}""" to "json: cannot unmarshal number into Go struct field DecodedSignature.scope of type string",
            """{"files": [{"hash": 2, "name": 1}], "scope": 5}""" to "json: cannot unmarshal number into Go struct field DecodedSignature.files.0.hash of type string",
            "[1]" to "json: cannot unmarshal array into Go value of type bundle.DecodedSignature",
        )) assertEquals(message, assertThrows<BundleException> { SignedBundle.verify(signedWith(payload), hmac, rego) }.message, payload)
    }

    /** OPA 1.23.0 gives the same results: the last claim in the text that selects a field counts. */
    @Test
    fun `of two claims that select one field, the last claim in the text counts`() {
        val file = """{"name": "p.rego", "hash": "$policyHash", "algorithm": "SHA-256"}"""
        SignedBundle.verify(signedWith("""{"files": [], "FILES": [$file]}"""), hmac, rego)
        val e = assertThrows<BundleException> { SignedBundle.verify(signedWith("""{"FILES": [$file], "files": []}"""), hmac, rego) }
        assertEquals("file p.rego not included in bundle signature", e.message)
    }

    @Test
    fun `a signature with base64 padding is an error, as in Go's RawURLEncoding`() {
        val e = assertThrows<BundleException> { SignedBundle.verify(signedWith("""{"files": []}""", signatureSuffix = "="), hmac, rego) }
        assertEquals("failed to base64 decode JWT signature: illegal base64 data at input byte 43", e.message)
    }
}
