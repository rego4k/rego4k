package rego4k.server.bundles

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.bundles.hashing.RevisionHashTreatment
import rego4k.bundles.hashing.hash
import rego4k.decisions.bundles.BundleName
import rego4k.errors.RegoException
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/** The bundles of a server: each bundle reads again on its own, and a bundle that fails keeps its policy. */
class HostedBundlesTest {
    private val billing = BundleName("billing")
    private val authz = Bundle.of(listOf("authz/policy.rego" to "package authz\n\nallow := true\n".toByteArray(), "data.json" to """{"admins": ["alice"]}""".toByteArray()))

    private fun bundles(dir: Path): HostedBundles {
        dir.resolve("billing").createDirectories().resolve("policy.rego").writeText("package billing\n\nlimit := 100\n")
        dir.resolve(".manifest").writeText("""{"revision": "r7"}""")
        return HostedBundles(Rego(Builtins.stdlib), { authz }, mapOf(billing to { Bundle.read(dir) }))
    }

    private fun limit(bundles: HostedBundles) = bundles.policy(billing)!!.result("x := data.billing.limit", null).solutions.single()["x"]

    @Test
    fun `the bundles have their names, revisions, hashes and data, the default bundle first`(@TempDir dir: Path) {
        val bundles = bundles(dir)
        assertEquals(listOf(HostedBundles.DEFAULT, billing), bundles.policies.map { it.name })
        assertEquals(listOf(null, "r7"), bundles.policies.map { it.revision })
        assertEquals(Bundle.read(dir).hash(RevisionHashTreatment.INCLUDED).hex, bundles.policy(billing)!!.hash)
        assertEquals(Obj.of("admins" to Arr(listOf(Str("alice")))), bundles.policy(HostedBundles.DEFAULT)!!.data)
        assertNull(bundles.policy(BundleName("payroll")))
    }

    @Test
    fun `each bundle reloads on its own, and a bundle that fails keeps its policy`(@TempDir dir: Path) {
        val bundles = bundles(dir)
        dir.resolve("billing/policy.rego").writeText("package billing\n\nlimit := 1000\n")
        bundles.reload()
        assertEquals(Num(100), limit(bundles))
        bundles.reload(billing)
        assertEquals(Num(1000), limit(bundles))
        dir.resolve("billing/policy.rego").writeText("package billing\n\nlimit := \n")
        assertThrows<RegoException> { bundles.reload(billing) }
        assertEquals(Num(1000), limit(bundles))
        assertThrows<IllegalArgumentException> { bundles.reload(BundleName("payroll")) }
    }

    @Test
    fun `the default bundle has its own name`() {
        assertThrows<IllegalArgumentException> { HostedBundles(Rego(Builtins.stdlib), { authz }, mapOf(HostedBundles.DEFAULT to { authz })) }
    }
}
