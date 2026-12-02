package rego4k.decisions.signing

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.decisions.*
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.encodings.CanonicalJson
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.nio.file.Path
import kotlin.io.path.writeText

/**
 * cosign v2 (https://github.com/sigstore/cosign) verifies a signed decision with its public key, as an in-toto
 * attestation in a DSSE envelope. It also checks that the SHA-256 of the canonical JSON of the input is the digest of
 * the subject, so it rejects an other input. The test runs only if `COSIGN_BIN` names a cosign v2 binary. cosign v3 reads only Sigstore bundles.
 * cosign verifies RSA with PKCS#1 v1.5 and SHA-256, ECDSA with SHA-256, and Ed25519.
 */
class CosignTest {
    @ParameterizedTest
    @EnumSource(SignatureAlgorithm::class, names = ["RS256", "ES256", "EdDSA"])
    fun `cosign verifies a signed decision`(algorithm: SignatureAlgorithm, @TempDir dir: Path) {
        val cosign = System.getenv("COSIGN_BIN")
        assumeTrue(cosign != null, "COSIGN_BIN is not set")
        val rego = Rego(Builtins.stdlib)
        val bundle = Bundle.of(listOf("authz/policy.rego" to "package authz\n\nallow if input.user == \"alice\"\n".toByteArray()))
        val input = Obj.of("user" to Str("alice"))
        val keys = TestKeys.of(algorithm)
        val signed = DecisionSigner(bundle, rego, "decisions", keys.signing).sign(Query.Entrypoint("authz/allow"), input, Obj.EMPTY)
        dir.resolve("key.pem").writeText(keys.verification.text)
        dir.resolve("decision.json").writeText(signed.envelope)
        dir.resolve("input.json").writeText(CanonicalJson.write(input))
        dir.resolve("other-input.json").writeText(CanonicalJson.write(Obj.of("user" to Str("bob"))))
        val (verified, output) = verify(cosign, dir, "input.json")
        assertEquals(0, verified, output)
        assertNotEquals(0, verify(cosign, dir, "other-input.json").first, "cosign must compare the input with the subject")
    }

    /** Runs cosign in [dir], and gives its exit code and its output. */
    private fun verify(cosign: String, dir: Path, input: String): Pair<Int, String> {
        val process = ProcessBuilder(
            cosign, "verify-blob-attestation", "--key", "key.pem", "--signature", "decision.json",
            "--type", Decision.PREDICATE_TYPE, "--insecure-ignore-tlog=true", input,
        ).directory(dir.toFile()).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        return process.waitFor() to output
    }
}
