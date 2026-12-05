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
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.inputs.InputClaim
import rego4k.signing.verifier.inputs.SignedInput
import rego4k.signing.verifier.inclusions.Inclusion
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.encodings.CanonicalJson
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.io.File
import java.nio.file.Path
import java.time.Instant
import kotlin.io.path.writeText
import rego4k.re2.Re2Engine

/**
 * cosign v2 (https://github.com/sigstore/cosign) verifies a signed decision and a signed input, as in-toto attestations
 * in DSSE envelopes, and `cosign attest-blob` makes a signed input. It also checks that the SHA-256 of the canonical JSON of the input is the digest of the subject, so it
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

    /** cosign does not read the predicate, so it verifies a decision that includes the input, the data and the policy source. */
    @Test
    fun `cosign verifies a signed decision with values`(@TempDir dir: Path) {
        val keys = TestKeys.of(SignatureAlgorithm.ES256)
        dir.resolve("key.pem").writeText(keys.verification.text)
        assertVerifies(dir, SigningKey("decisions", keys.signing, null), listOf("--key", "key.pem"), setOf(Inclusion.INPUT, Inclusion.DATA, Inclusion.POLICY))
    }

    /** cosign verifies a signed input of [InputSigner] as it verifies a decision, with the predicate type of an input. */
    @Test
    fun `cosign verifies a signed input with the public key`(@TempDir dir: Path) {
        assumeTrue(cosign != null, "COSIGN_BIN is not set")
        val keys = TestKeys.of(SignatureAlgorithm.ES256)
        dir.resolve("key.pem").writeText(keys.verification.text)
        dir.resolve("signed-input.json").writeText(InputSigner(SigningKey("billing", keys.signing, null)).sign(Query.Entrypoint("authz/allow"), input))
        writeInputs(dir)
        val options = listOf("--key", "key.pem")
        val (verified, output) = verify(dir, "signed-input.json", InputClaim.PREDICATE_TYPE, options, "input.json")
        assertEquals(0, verified, output)
        assertNotEquals(0, verify(dir, "signed-input.json", InputClaim.PREDICATE_TYPE, options, "other-input.json").first)
    }

    /**
     * An upstream with no JVM can sign an input with `cosign attest-blob`, as the README of the verifier shows. cosign
     * writes an empty `keyid`. The key ID is not in the signed bytes, so the upstream sets it after the signature.
     */
    @Test
    fun `an envelope of cosign attest-blob is a signed input`(@TempDir dir: Path) {
        assumeTrue(cosign != null, "COSIGN_BIN is not set")
        val keys = TestKeys.of(SignatureAlgorithm.ES256)
        dir.resolve("billing.pem").writeText(keys.signing.text)
        dir.resolve("predicate.json").writeText("""{"entrypoint": "authz/allow", "timestamp": "2026-12-01T10:00:00Z", "id": "0f6c9d4e-5a1b-4f7e-9c2d-3b8a6e1f4d07"}""")
        writeInputs(dir)
        run(dir, "import-key-pair", "--key", "billing.pem", "--output-key-prefix", "billing")
        run(
            dir, "attest-blob", "--key", "billing.key", "--predicate", "predicate.json", "--type", InputClaim.PREDICATE_TYPE,
            "--tlog-upload=false", "--yes", "--output-signature", "signed-input.json", "input.json",
        )
        val envelope = Envelope.parse(dir.resolve("signed-input.json").toFile().readText())
        val named = Envelope(envelope.payloadType, envelope.payload, envelope.signatures.map { Envelope.Signature("billing-2026", it.sig, it.certificates) })
        val signed = SignedInput.verify(named.json(), Trust.Keys(mapOf("billing-2026" to keys.verification)))
        assertEquals(Sha256.of(input), signed.claim.input)
        assertEquals(Instant.parse("2026-12-01T10:00:00Z"), signed.claim.timestamp)
    }

    /**
     * Signs a decision with [key] and the values of [include], and checks that cosign verifies it with the [options],
     * and rejects an other input.
     */
    private fun assertVerifies(dir: Path, key: SigningKey, options: List<String>, include: Set<Inclusion> = emptySet()) {
        assumeTrue(cosign != null, "COSIGN_BIN is not set")
        val signed = Signing(Rego(Builtins.Pure.stdlib(Re2Engine)), key).decision(bundle).sign(Query.Entrypoint("authz/allow"), input, Obj.EMPTY, null, include = include)
        dir.resolve("decision.json").writeText(signed.envelope)
        writeInputs(dir)
        val (verified, output) = verify(dir, "decision.json", Decision.PREDICATE_TYPE, options, "input.json")
        assertEquals(0, verified, output)
        assertNotEquals(0, verify(dir, "decision.json", Decision.PREDICATE_TYPE, options, "other-input.json").first, "cosign must compare the input with the subject")
    }

    /** Writes the canonical JSON of the input to `input.json`, and of an other input to `other-input.json`. */
    private fun writeInputs(dir: Path) {
        dir.resolve("input.json").writeText(CanonicalJson.write(input))
        dir.resolve("other-input.json").writeText(CanonicalJson.write(Obj.of("user" to Str("bob"))))
    }

    /** Runs cosign in [dir] to verify the [envelope] of the predicate [type] for the file [input], and gives its exit code and its output. */
    private fun verify(dir: Path, envelope: String, type: String, options: List<String>, input: String): Pair<Int, String> =
        cosign(dir, listOf("verify-blob-attestation", "--signature", envelope, "--type", type, "--insecure-ignore-tlog=true") + options + input)

    /** Runs cosign in [dir] with the [arguments], and checks that it succeeds. */
    private fun run(dir: Path, vararg arguments: String) {
        val (exit, output) = cosign(dir, arguments.toList())
        assertEquals(0, exit, output)
    }

    /** Runs cosign in [dir] with the [arguments] and an empty password for its keys, and gives its exit code and its output. */
    private fun cosign(dir: Path, arguments: List<String>): Pair<Int, String> {
        val builder = ProcessBuilder(listOf(cosign!!) + arguments).directory(dir.toFile()).redirectErrorStream(true)
        builder.environment()["COSIGN_PASSWORD"] = ""
        val process = builder.start()
        val output = process.inputStream.bufferedReader().readText()
        return process.waitFor() to output
    }
}
