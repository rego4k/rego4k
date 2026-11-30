package rego4k.bundles.hashing

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import rego4k.bundles.Bundle
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

class HashTest {
    private val files = mapOf(
        ".manifest" to """{"revision": "r1", "roots": ["authz"]}""",
        "authz/policy.rego" to "package authz\n\nallow if input.admin\n",
        "authz/data.json" to """{"admins": ["alice"]}""",
    )
    private val bundle = Bundle.of(files)

    private fun withManifest(manifest: String) = Bundle.of(files + (".manifest" to manifest))

    @Test
    fun `the hash of a bundle does not change between versions of rego4k`() {
        // If this test fails, the hashes that users keep are no longer valid. Change the format only on purpose.
        assertEquals("ae2648e79f87855a546659d7f8c19aa245a2feb2a4fcf40a423cfd0feac59b58", bundle.hash(RevisionHashTreatment.INCLUDED).hex)
    }

    @Test
    fun `the hash is the SHA-256 of the uncompressed tar archive in the written bundle`() {
        val gz = ByteArrayOutputStream().also { bundle.write(it) }.toByteArray()
        val tar = GZIPInputStream(gz.inputStream()).readAllBytes()
        val expected = MessageDigest.getInstance("SHA-256").digest(tar).joinToString("") { "%02x".format(it) }
        assertEquals(expected, bundle.hash(RevisionHashTreatment.INCLUDED).hex)
    }

    @Test
    fun `bundles with the same files have the same hash`() {
        assertEquals(bundle.hash(RevisionHashTreatment.INCLUDED), Bundle.of(files.entries.reversed().associate { it.toPair() }).hash(RevisionHashTreatment.INCLUDED))
    }

    @Test
    fun `a change to a file changes the hash`() {
        val changed = Bundle.of(files + ("authz/policy.rego" to "package authz\n\nallow if input.root\n"))
        assertNotEquals(bundle.hash(RevisionHashTreatment.EXCLUDED), changed.hash(RevisionHashTreatment.EXCLUDED))
    }

    @Test
    fun `a change to the revision changes the hash only if the revision is included`() {
        val next = withManifest("""{"revision": "r2", "roots": ["authz"]}""")
        assertNotEquals(bundle.hash(RevisionHashTreatment.INCLUDED), next.hash(RevisionHashTreatment.INCLUDED))
        assertEquals(bundle.hash(RevisionHashTreatment.EXCLUDED), next.hash(RevisionHashTreatment.EXCLUDED))
    }

    @Test
    fun `the hash without the revision includes the other fields of the manifest`() {
        val otherRoots = withManifest("""{"revision": "r1", "roots": ["authz", "roles"]}""")
        assertNotEquals(bundle.hash(RevisionHashTreatment.EXCLUDED), otherRoots.hash(RevisionHashTreatment.EXCLUDED))
    }

    @Test
    fun `the hash without the revision does not depend on the format of the manifest`() {
        val hashes = listOf(
            """{"revision": "r1", "roots": ["authz"]}""",
            """{"roots": ["authz"]}""",
            """{"roots":["authz"]}""",
            """{ "roots" : [ "authz" ], "revision": "" }""",
        ).map { withManifest(it).hash(RevisionHashTreatment.EXCLUDED) }
        assertEquals(1, hashes.toSet().size)
    }
}
