package rego4k.bundles.shaking.dryruns

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.bundleOf
import rego4k.bundles.errors.BundleException
import rego4k.bundles.shaking.entrypoints
import rego4k.bundles.shaking.shake
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import rego4k.re2.Re2Engine

/** The dry run of the example of "Tree shaking" in the README: a shared library, of which `authz/allow` uses one rule. */
class DryRunTest {
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml)

    private val bundle = bundleOf(mapOf(
        ".manifest" to """{"revision": "r1"}""",
        "authz/policy.rego" to """
            package authz

            import data.lib.roles
            import data.lib.time

            default allow := false

            allow if roles.is_admin(input.user)

            deny if time.weekend
        """.trimIndent() + "\n",
        "lib/roles.rego" to """
            package lib.roles

            # Admins can do anything.
            is_admin(user) if user in data.roles.admins

            # Auditors can read.
            can_audit(user) if user in data.roles.auditors
        """.trimIndent() + "\n",
        "lib/time.rego" to "package lib.time\n\nweekend if time.weekday(time.now_ns()) in {\"Saturday\", \"Sunday\"}\n",
        "roles/data.json" to """{"admins": ["alice"], "auditors": ["bob"]}""",
        "limits/data.yaml" to "max: 3\n",
    ))

    /** The lines of the [file] of the dry run, as a unified diff writes them, with `=` for a kept line, `-` for a deleted line and `+` for an added line. */
    private fun DryRun.diff(file: String) = files.single { it.path == file }.lines.joinToString("\n") { line ->
        when (line.change) {
            LineChange.KEPT -> "="
            LineChange.DELETED -> "-"
            LineChange.ADDED -> "+"
        } + line.text
    }

    @Test
    fun `each module and data file shows the lines that the shaken bundle keeps, deletes and adds`() {
        val dryRun = bundle.shakeDryRun(rego, "authz/allow")
        assertEquals(
            """
            =package authz
            =
            =import data.lib.roles
            -import data.lib.time
            =
            =default allow := false
            =
            =allow if roles.is_admin(input.user)
            -
            -deny if time.weekend
            """.trimIndent(),
            dryRun.diff("authz/policy.rego"),
        )
        assertEquals(
            """
            =package lib.roles
            =
            =# Admins can do anything.
            =is_admin(user) if user in data.roles.admins
            -
            -# Auditors can read.
            -can_audit(user) if user in data.roles.auditors
            """.trimIndent(),
            dryRun.diff("lib/roles.rego"),
        )
        // The shaken JSON file writes again the object above the kept value, so its lines are not lines of the original.
        assertEquals("-{\"admins\": [\"alice\"], \"auditors\": [\"bob\"]}\n+{\n+  \"admins\": [\"alice\"]\n+}", dryRun.diff("roles/data.json"))
    }

    @Test
    fun `a file without reachable rules or data is removed, and each of its lines is deleted`() {
        val dryRun = bundle.shakeDryRun(rego, "authz/allow")
        assertEquals(listOf("lib/time.rego", "limits/data.yaml"), dryRun.files.filter { it.removed }.map { it.path })
        assertEquals("-package lib.time\n-\n-weekend if time.weekday(time.now_ns()) in {\"Saturday\", \"Sunday\"}", dryRun.diff("lib/time.rego"))
        assertEquals("-max: 3", dryRun.diff("limits/data.yaml"))
    }

    @Test
    fun `the dry run counts the lines and the files, and lists the builtins of the shaken bundle`() {
        val dryRun = bundle.shakeDryRun(rego, "authz/allow")
        assertEquals(listOf(11, 11, 3), listOf(dryRun.keptLines, dryRun.deletedLines, dryRun.addedLines))
        assertEquals(3, dryRun.keptFiles)
        assertEquals(2, dryRun.removedFiles)
        assertEquals(bundle.shake(rego, "authz/allow").builtins, dryRun.builtins)
        assertTrue("internal.member_2" in dryRun.builtins && "time.weekday" !in dryRun.builtins) { dryRun.builtins.toString() }
    }

    @Test
    fun `the kept and deleted lines give the original text, and the kept and added lines give the shaken text`() {
        val dryRun = bundle.shakeDryRun(rego, "authz/allow", "authz/deny")
        for (file in dryRun.files) {
            assertEquals(file.original.trimEnd('\n'), file.lines.filter { it.change != LineChange.ADDED }.joinToString("\n") { it.text })
            assertEquals(file.shaken.orEmpty().trimEnd('\n'), file.lines.filter { it.change != LineChange.DELETED }.joinToString("\n") { it.text })
        }
    }

    @Test
    fun `the entrypoints are the packages and the rules of the bundle`() {
        assertEquals(
            listOf("authz", "authz/allow", "authz/deny", "lib/roles", "lib/roles/can_audit", "lib/roles/is_admin", "lib/time", "lib/time/weekend"),
            bundle.entrypoints(rego),
        )
    }

    @Test
    fun `each kept rule has the entrypoints that reach it, and a rule that two entrypoints use has the two`() {
        assertEquals(
            listOf(
                KeptRule("authz/policy.rego", 6..6, listOf("authz/allow")),
                KeptRule("authz/policy.rego", 8..8, listOf("authz/allow")),
                KeptRule("lib/roles.rego", 4..4, listOf("authz/allow", "lib/roles")),
                KeptRule("lib/roles.rego", 7..7, listOf("lib/roles")),
            ),
            bundle.keptRules(rego, "authz/allow", "lib/roles", "authz/allow"),
        )
    }

    @Test
    fun `an entrypoint with no rules and no data is the error of shake`() {
        val e = assertThrows<BundleException> { bundle.shakeDryRun(rego, "authz/nothing") }
        assertEquals("the bundle has no rules and no data at the entrypoint authz/nothing", e.message)
    }
}
