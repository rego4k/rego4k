package rego4k.bundles.shaking

import rego4k.parser.grammar.Parser
import rego4k.parser.grammar.MetadataBlocks
import java.io.ByteArrayOutputStream
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.bundles.bundleOf
import rego4k.bundles.errors.BundleException
import rego4k.bundles.files.DataFile
import rego4k.bundles.files.DataFileName
import rego4k.encodings.JsonReader
import rego4k.stdlib.stdlib
import rego4k.values.*
import rego4k.yaml.yaml
import rego4k.re2.Re2Engine

class ShakeTest {
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml)

    private val authz = """
        package authz

        import data.lib.roles
        import data.lib.time

        default allow := false

        # METADATA
        # title: Admins
        allow if roles.is_admin(input.user)

        deny if time.weekend
    """.trimIndent() + "\n"

    private val roles = """
        package lib.roles

        # Admins can do anything.
        is_admin(user) if user in data.roles.admins

        # Auditors can read.
        can_audit(user) if user in data.roles.auditors
    """.trimIndent() + "\n"

    private val time = """
        package lib.time

        weekend if time.weekday(time.now_ns()) in {"Saturday", "Sunday"}
    """.trimIndent() + "\n"

    private val files = mapOf(
        ".manifest" to """{"revision": "r1"}""",
        "authz/policy.rego" to authz,
        "lib/roles.rego" to roles,
        "lib/time.rego" to time,
        "roles/data.json" to """{"admins": ["alice"], "auditors": ["bob"]}""",
        "limits/data.yaml" to "max: 3\n",
    )

    private fun bytes(bundle: Bundle) = ByteArrayOutputStream().also { bundle.write(it) }.toByteArray()
    private fun allowed(bundle: Bundle, user: String) =
        rego.compile(bundle.modules).eval("data.authz.allow", Obj.of("user" to Str(user)), bundle.data(rego))

    @Test
    fun `keeps only the rules, imports and data that the entrypoint can reach`() {
        val shaken = bundleOf(files).shake(rego, "authz/allow").bundle
        assertEquals(
            bundleOf(mapOf(
                ".manifest" to """{"revision": "r1"}""",
                "authz/policy.rego" to """
                    package authz

                    import data.lib.roles

                    default allow := false

                    # METADATA
                    # title: Admins
                    allow if roles.is_admin(input.user)
                """.trimIndent() + "\n",
                "lib/roles.rego" to """
                    package lib.roles

                    # Admins can do anything.
                    is_admin(user) if user in data.roles.admins
                """.trimIndent() + "\n",
                "roles/data.json" to "{\n  \"admins\": [\"alice\"]\n}\n",
            )),
            shaken,
        )
    }

    @Test
    fun `the shaken bundle gives the same decision`() {
        val shaken = bundleOf(files).shake(rego, "authz/allow").bundle
        for (user in listOf("alice", "bob")) assertEquals(allowed(bundleOf(files), user), allowed(shaken, user))
    }

    @Test
    fun `a change to unreachable code or data does not change the bytes of the shaken bundle`() {
        val changed = files + mapOf(
            "lib/roles.rego" to roles.replace("data.roles.auditors", "data.roles.readers"),
            "lib/time.rego" to time.replace("Saturday", "Friday"),
            "roles/data.json" to """{"admins": ["alice"], "auditors": ["bob", "carol"]}""",
            "limits/data.yaml" to "max: 4\n",
        )
        assertArrayEquals(bytes(bundleOf(files).shake(rego, "authz/allow").bundle), bytes(bundleOf(changed).shake(rego, "authz/allow").bundle))
    }

    @Test
    fun `a change to reachable code changes the shaken bundle`() {
        val changed = files + ("lib/roles.rego" to roles.replace("# Admins can do anything.", "# Admins can do all things."))
        assertFalse(bytes(bundleOf(files).shake(rego, "authz/allow").bundle).contentEquals(bytes(bundleOf(changed).shake(rego, "authz/allow").bundle)))
    }

    @Test
    fun `a long chain of rules does not overflow the stack`() {
        val n = 10_000
        val chain = "package chain\n\n" + (0 until n).joinToString("") { "r$it := r${it + 1}\n\n" } + "r$n := 1\n"
        val files = mapOf("chain/policy.rego" to chain + "\nother := 2\n")
        var shaken: Result<Bundle>? = null
        val thread = Thread(null, { shaken = runCatching { bundleOf(files).shake(rego, "chain/r0").bundle } }, "chain", 512L * 1024)
        thread.start()
        thread.join()
        assertEquals(RegoFile(chain), shaken!!.getOrThrow().modules[RegoFileName("chain/policy.rego")])
    }

    @Test
    fun `a ref with a variable part keeps all the data below its constant part`() {
        val policy = "package authz\n\nallow if data.roles[input.role][_] == input.user\n"
        val shaken = bundleOf(files + ("authz/policy.rego" to policy)).shake(rego, "authz/allow").bundle
        assertEquals(listOf(DataFile(files.getValue("roles/data.json"))), shaken.dataFiles[DataFileName("roles/data.json")])
    }

    @Test
    fun `a rule at a node above the entrypoint is reachable, because it can define the entrypoint`() {
        val policy = "package authz\n\nlimits[name] := 1 if some name in [\"a\", \"b\"]\n\nother := 2\n"
        val shaken = bundleOf(mapOf("authz/policy.rego" to policy)).shake(rego, "authz/limits/a").bundle
        assertEquals(RegoFile("package authz\n\nlimits[name] := 1 if some name in [\"a\", \"b\"]\n"), shaken.modules[RegoFileName("authz/policy.rego")])
    }

    @Test
    fun `a rule keeps the comments after the statement before it, also a METADATA block before a blank line`() {
        val policy = "package authz\n\nx := 1 # about x\n\n# METADATA\n# title: Allow\n\n# Allow the request.\nallow if rego.metadata.rule().title == \"Allow\"\n"
        val shaken = bundleOf(mapOf("authz/policy.rego" to policy)).shake(rego, "authz/allow").bundle
        assertEquals(
            RegoFile("package authz\n\n# METADATA\n# title: Allow\n\n# Allow the request.\nallow if rego.metadata.rule().title == \"Allow\"\n"),
            shaken.modules[RegoFileName("authz/policy.rego")],
        )
        assertEquals(Bool.TRUE, shaken.compile(rego).eval("data.authz.allow"))
    }

    @Test
    fun `the lines of a raw string in a removed rule are not comments of the next rule`() {
        val policy = "package authz\n\nx := `a\n# METADATA\n# title: T`\nallow if count(rego.metadata.rule()) == 0\n"
        val shaken = bundleOf(mapOf("authz/policy.rego" to policy)).shake(rego, "authz/allow").bundle
        assertEquals(RegoFile("package authz\n\nallow if count(rego.metadata.rule()) == 0\n"), shaken.modules[RegoFileName("authz/policy.rego")])
    }

    /** OPA 1.23.0 gives the same title: a block in the body of a rule belongs to the next rule. */
    @Test
    fun `a METADATA block in the body of a removed rule stays with the next rule`() {
        val policy = "package authz\n\nunused if {\n\tinput.x\n# METADATA\n# title: Allow\n\tinput.y\n}\n\nallow := rego.metadata.rule().title\n"
        val shaken = bundleOf(mapOf("authz/policy.rego" to policy)).shake(rego, "authz/allow").bundle
        assertEquals(
            RegoFile("package authz\n\n# METADATA\n# title: Allow\nallow := rego.metadata.rule().title\n"),
            shaken.modules[RegoFileName("authz/policy.rego")],
        )
        assertEquals(Str("Allow"), shaken.compile(rego).eval("data.authz.allow"))
    }

    /** OPA 1.23.0 gives `{}` for `deny`: the block belongs to `unused`. Without the block, the text of `allow` has the same behaviour. */
    @Test
    fun `a METADATA block in the body of a kept rule does not move to an other rule when its rule is removed`() {
        val policy = "package authz\n\nallow if {\n\tinput.x\n# METADATA\n# title: Unused\n\tinput.y\n}\n\nunused := 1\n\ndeny := rego.metadata.rule()\n"
        val bundle = bundleOf(mapOf("authz/policy.rego" to policy))
        val shaken = bundle.shake(rego, "authz/allow", "authz/deny").bundle
        assertEquals(
            RegoFile("package authz\n\nallow if {\n\tinput.x\n\tinput.y\n}\n\ndeny := rego.metadata.rule()\n"),
            shaken.modules[RegoFileName("authz/policy.rego")],
        )
        assertEquals(Obj.EMPTY, shaken.compile(rego).eval("data.authz.deny"))
        bundle.shake(rego, "authz/allow")
    }

    @Test
    fun `a module with no rules at or below a reachable path keeps its package, because the package is an empty object`() {
        val policy = "package authz\n\nallow := data.lib\n"
        val bundle = bundleOf(mapOf("authz/policy.rego" to policy, "lib/empty.rego" to "package lib.empty\n\n# No rules.\n", "other/empty.rego" to "package other\n"))
        val shaken = bundle.shake(rego, "authz/allow").bundle
        assertEquals(setOf(RegoFileName("authz/policy.rego"), RegoFileName("lib/empty.rego")), shaken.modules.keys)
        assertEquals(RegoFile("package lib.empty\n"), shaken.modules[RegoFileName("lib/empty.rego")])
        assertEquals(Obj.of("empty" to Obj.EMPTY), shaken.compile(rego).eval("data.authz.allow"))
    }

    @Test
    fun `with MetadataBlocks COMMENTS, a METADATA block is a comment, and it does not move to the rule below it`() {
        val policy = "package authz\n\nunused if {\n\tinput.x\n# METADATA\n# title: Allow\n}\n\nallow := rego.metadata.rule()\n"
        val comments = Rego(Builtins.Pure.stdlib(Re2Engine), parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS))
        val shaken = bundleOf(mapOf("authz/policy.rego" to policy)).shake(comments, "authz/allow").bundle
        assertEquals(RegoFile("package authz\n\nallow := rego.metadata.rule()\n"), shaken.modules[RegoFileName("authz/policy.rego")])
        assertEquals(Obj.EMPTY, shaken.compile(comments).eval("data.authz.allow"))
    }

    @Test
    fun `a JSON data file keeps the original text of the reachable values`() {
        val policy = "package authz\n\nallow := sprintf(\"%v %v\", [data.cfg.a, data.cfg.limits.b])\n"
        val json = """{"a": 1.0, "unused": 1, "limits": {"b": 100000000000000000000000, "b": 1e2, "c": "\u0041"}}"""
        val shaken = bundleOf(mapOf("authz/policy.rego" to policy, "cfg/data.json" to json)).shake(rego, "authz/allow").bundle
        assertEquals(listOf(DataFile("{\n  \"a\": 1.0,\n  \"limits\": {\n    \"b\": 1e2\n  }\n}\n")), shaken.dataFiles[DataFileName("cfg/data.json")])
    }

    @Test
    fun `a YAML data file keeps only the reachable data, as YAML`() {
        val policy = "package authz\n\nallow if input.n < data.limits.max\n"
        val bundle = bundleOf(mapOf("authz/policy.rego" to policy, "limits/data.yaml" to "max: 3\nmin: 1\n"))
        assertEquals(listOf(DataFile("max: 3\n")), bundle.shake(rego, "authz/allow").bundle.dataFiles[DataFileName("limits/data.yaml")])
    }

    @Test
    fun `an entrypoint with no rules and no data is an error`() {
        val e = assertThrows<BundleException> { bundleOf(files).shake(rego, "authz/allow", "authz/nothing") }
        assertEquals("the bundle has no rules and no data at the entrypoint authz/nothing", e.message)
    }

    @Test
    fun `a bundle for two entrypoints keeps what either entrypoint can reach`() {
        val shaken = bundleOf(files).shake(rego, "authz/allow", "authz/deny").bundle
        assertEquals(setOf(RegoFileName("authz/policy.rego"), RegoFileName("lib/roles.rego"), RegoFileName("lib/time.rego")), shaken.modules.keys)
        assertEquals(RegoFile(authz), shaken.modules[RegoFileName("authz/policy.rego")])
    }

    private val meta = "# METADATA\n# title: Authorization\n# scope: subpackages\npackage authz\n\nunused := 1\n"

    @Test
    fun `if a kept rule calls rego metadata chain, the package annotations above it stay`() {
        val policy = "package authz.rules\n\nallow if \"Authorization\" in {a.annotations.title | some a in rego.metadata.chain()}\n"
        val bundle = bundleOf(mapOf("authz/meta.rego" to meta, "authz/rules/policy.rego" to policy))
        val shaken = bundle.shake(rego, "authz/rules/allow").bundle
        assertEquals(RegoFile("# METADATA\n# title: Authorization\n# scope: subpackages\npackage authz\n"), shaken.modules[RegoFileName("authz/meta.rego")])
        assertEquals(Bool.TRUE, shaken.compile(rego).eval("data.authz.rules.allow"))
    }

    /** OPA 1.23.0 gives these chains. The chain of a rule has the block at the path of the rule, also a `subpackages` block. */
    @Test
    fun `the subpackages block at the path of a kept rule that calls rego metadata chain stays`() {
        val sub = "# METADATA\n# title: Sub\n# scope: subpackages\npackage authz.allow\n"
        val policy = "package authz\n\nallow[x] := rego.metadata.chain() if x := \"c\"\n"
        val shaken = bundleOf(mapOf("authz/allow/meta.rego" to sub, "authz/policy.rego" to policy)).shake(rego, "authz/allow/c").bundle
        assertEquals(
            JsonReader.parse("""[{"path": ["authz", "allow"]}, {"annotations": {"scope": "subpackages", "title": "Sub"}, "path": ["authz", "allow"]}]"""),
            shaken.compile(rego).eval("data.authz.allow.c"),
        )
    }

    @Test
    fun `the document block at a package path above a kept rule that calls rego metadata chain stays`() {
        val lib = "package lib\n\n# METADATA\n# title: Doc\n# scope: document\nx[k] := 1 if k := \"q\"\n"
        val x = "package lib.x\n\nc := rego.metadata.chain()\n"
        val policy = "package authz\n\ndecision := data.lib.x.c\n"
        val shaken = bundleOf(mapOf("lib/lib.rego" to lib, "lib/x/x.rego" to x, "authz/policy.rego" to policy)).shake(rego, "authz/decision").bundle
        assertEquals(
            JsonReader.parse("""[{"path": ["lib", "x", "c"]}, {"annotations": {"scope": "document", "title": "Doc"}, "path": ["lib", "x"]}]"""),
            shaken.compile(rego).eval("data.authz.decision"),
        )
    }

    @Test
    fun `if no kept rule calls rego metadata chain, the package annotations do not stay`() {
        val policy = "package authz.rules\n\nallow := true\n"
        val shaken = bundleOf(mapOf("authz/meta.rego" to meta, "authz/rules/policy.rego" to policy)).shake(rego, "authz/rules/allow").bundle
        assertEquals(setOf(RegoFileName("authz/rules/policy.rego")), shaken.modules.keys)
    }
}
