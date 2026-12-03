package rego4k.signing.signer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.signing.verifier.*
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.encodings.CanonicalJson
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.io.File
import java.nio.file.Path
import kotlin.io.path.writeText

/**
 * cosign v2 (https://github.com/sigstore/cosign) verifies a signed decision, as an in-toto attestation in a DSSE
 * envelope. It also checks that the SHA-256 of the canonical JSON of the input is the digest of the subject, so it
 * rejects an other input. The test runs only if `COSIGN_BIN` names a cosign v2 binary. cosign v3 reads only Sigstore bundles.
 * cosign verifies RSA with PKCS#1 v1.5 and SHA-256, ECDSA with SHA-256, and Ed25519.
 */
class CosignTest {
    private val cosign: String? = System.getenv("COSIGN_BIN")
    private val bundle = Bundle.of(listOf("authz/policy.rego" to "package authz\n\nallow if input.user == \"alice\"\n".toByteArray()))
    private val input = Obj.of("user" to Str("alice"))

    @ParameterizedTest
    @EnumSource(SignatureAlgorithm::class, names = ["RS256", "ES256", "EdDSA"])
    fun `cosign verifies a signed decision with the public key`(algorithm: SignatureAlgorithm, @TempDir dir: Path) {
        val keys = TestKeys.of(algorithm)
        dir.resolve("key.pem").writeText(keys.verification.text)
        assertVerifies(dir, SigningKey("decisions", keys.signing, null), listOf("--key", "key.pem"))
    }

    /**
     * cosign reads the certificate and the chain from files, not from the `x5c` of the envelope. The chain must end
     * with the root. The leaf certificate has no OIDC issuer of Sigstore, so the test accepts each issuer. The leaf
     * is valid from 2026, and cosign checks it at the current time.
     */
    @Test
    fun `cosign verifies a signed decision with the certificate chain of the key`(@TempDir dir: Path) {
        val certificates = File("../verifier/src/test/kotlin/rego4k/signing/verifier/certificates")
        val text = { name: String -> certificates.resolve(name).readText() }
        dir.resolve("leaf.pem").writeText(text("leaf.pem"))
        dir.resolve("chain.pem").writeText(text("intermediate.pem") + text("root.pem"))
        val key = SigningKey("decisions", Key(text("leaf.key"), SignatureAlgorithm.ES256), text("leaf.pem") + text("intermediate.pem"))
        val options = listOf(
            "--certificate", "leaf.pem", "--certificate-chain", "chain.pem", "--certificate-identity", "https://decisions.example.com",
            "--certificate-oidc-issuer-regexp", ".*", "--insecure-ignore-sct=true",
        )
        assertVerifies(dir, key, options)
    }

    /** Signs a decision with [key], and checks that cosign verifies it with the [options], and rejects an other input. */
    private fun assertVerifies(dir: Path, key: SigningKey, options: List<String>) {
        assumeTrue(cosign != null, "COSIGN_BIN is not set")
        val signed = DecisionSigner(bundle, Rego(Builtins.stdlib), key).sign(Query.Entrypoint("authz/allow"), input, Obj.EMPTY, null)
        dir.resolve("decision.json").writeText(signed.envelope)
        dir.resolve("input.json").writeText(CanonicalJson.write(input))
        dir.resolve("other-input.json").writeText(CanonicalJson.write(Obj.of("user" to Str("bob"))))
        val (verified, output) = verify(dir, options, "input.json")
        assertEquals(0, verified, output)
        assertNotEquals(0, verify(dir, options, "other-input.json").first, "cosign must compare the input with the subject")
    }

    /** Runs cosign in [dir] with the [options], and gives its exit code and its output. */
    private fun verify(dir: Path, options: List<String>, input: String): Pair<Int, String> {
        val process = ProcessBuilder(
            listOf(cosign!!, "verify-blob-attestation", "--signature", "decision.json", "--type", Decision.PREDICATE_TYPE, "--insecure-ignore-tlog=true") +
                options + input,
        ).directory(dir.toFile()).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        return process.waitFor() to output
    }
}
