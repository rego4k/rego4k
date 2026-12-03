package rego4k.examples.docs.bundles

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.RegoFileName
import rego4k.examples.policies
import rego4k.values.Value
import java.nio.file.Path

/** The programs of the docs page "Bundles" (`site/content/pages/docs/bundles.md`). */
class BundlesTest {
    private val certificates = Path.of("../../modules/signing/verifier/src/test/kotlin/rego4k/signing/verifier/certificates")

    @Test
    fun `the bundle allows an admin, and not a viewer who deletes`() {
        assertTrue(allowedByBundle(policies, Value.of(mapOf("user" to mapOf("roles" to listOf("admin"))))))
        assertFalse(allowedByBundle(policies, Value.of(mapOf("method" to "DELETE", "user" to mapOf("roles" to listOf("viewer"))))))
    }

    @Test
    fun `the written archive has the contents of the bundle`(@TempDir dir: Path) {
        val (written, read) = writtenBundle(policies, dir.resolve("bundle.tar.gz"))
        assertEquals(written, read)
    }

    @Test
    fun `tree shaking keeps the policy of the entrypoint, and removes the tests`() {
        val (shaken, dryRun) = shakenBundle(policies)
        assertEquals(setOf(RegoFileName("authz.rego")), shaken.modules.keys)
        assertEquals(1, dryRun.removedFiles)
    }

    @Test
    fun `a signed bundle verifies with the certificate of its key`() {
        val bundle = signedBundle(policies, certificates.resolve("leaf.key"), certificates.resolve("leaf.pem"))
        assertEquals(setOf("authz.rego", "authz_test.rego"), bundle.modules.keys.map { it.value }.toSet())
    }
}
