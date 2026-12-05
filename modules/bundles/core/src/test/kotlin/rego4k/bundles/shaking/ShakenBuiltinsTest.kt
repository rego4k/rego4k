package rego4k.bundles.shaking

import rego4k.parser.grammar.Parser
import rego4k.parser.grammar.MetadataBlocks
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.bundleOf
import rego4k.values.*
import rego4k.yaml.yaml
import rego4k.re2.Re2Engine
import rego4k.full.stdlib

class ShakenBuiltinsTest {
    private val all = Builtins.stdlib(Re2Engine)
    private val rego = Rego(all)

    private fun builtins(vararg files: Pair<String, String>, entrypoint: String = "authz/allow") =
        bundleOf(files.toMap()).shake(rego, entrypoint).builtins

    @Test
    fun `lists the builtins that the kept rules call, also in a function of an other module`() {
        val authz = "package authz\n\nallow if data.lib.is_admin(input.user)\n\ndeny if time.weekday(time.now_ns()) == \"Sunday\"\n"
        val lib = "package lib\n\nis_admin(user) if upper(user) in {\"ALICE\"}\n"
        assertEquals(setOf("internal.member_2", "upper"), builtins("authz/policy.rego" to authz, "lib/lib.rego" to lib))
    }

    @Test
    fun `lists the builtins of with modifiers, operators, template strings and print`() {
        val authz = """
            package authz

            allow if {
                count(input.xs) > 1 with count as sum
                print($"user {lower(input.user)}")
            }
        """.trimIndent() + "\n"
        assertEquals(setOf("count", "gt", "lower", "sum"), builtins("authz/policy.rego" to authz))
    }

    @Test
    fun `lists the builtins in the with modifiers of print, because the compiler examines them before it removes them`() {
        val authz = "package authz\n\nallow if print(1) with input.user as lower(\"A\")\n"
        assertEquals(setOf("lower"), builtins("authz/policy.rego" to authz))
    }

    @Test
    fun `lists the builtins that a listed builtin calls`() {
        val authz = "package authz\n\nallow if http.send({\"method\": \"get\", \"url\": input.url}).status_code == 200\n"
        assertEquals(setOf("equal", "http.send", "time.parse_duration_ns", "yaml.unmarshal"), builtins("authz/policy.rego" to authz))
    }

    @Test
    fun `lists yaml unmarshal for a METADATA block or a YAML data file that the shaken bundle keeps`() {
        val metadata = "package authz\n\nallow := true\n\n# METADATA\n# title: Deny\ndeny := true\n"
        assertEquals(emptySet<String>(), builtins("authz/policy.rego" to metadata))
        assertEquals(setOf("yaml.unmarshal"), builtins("authz/policy.rego" to metadata, entrypoint = "authz/deny"))
        val yaml = "package authz\n\nallow := data.limits.max\n"
        assertEquals(setOf("yaml.unmarshal"), builtins("authz/policy.rego" to yaml, "limits/data.yaml" to "max: 3\n"))
        assertEquals(emptySet<String>(), builtins("authz/policy.rego" to yaml, "limits/data.json" to "{\"max\": 3}"))
    }

    @Test
    fun `with MetadataBlocks COMMENTS, a METADATA block does not need yaml unmarshal`() {
        val metadata = "package authz\n\n# METADATA\n# title: Allow\nallow := true\n"
        assertEquals(emptySet<String>(), bundleOf(mapOf("authz/policy.rego" to metadata)).shake(Rego(all, parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS)), "authz/allow").builtins)
    }

    @Test
    fun `an engine with only the listed builtins gives the same decision`() {
        val authz = "package authz\n\nallow if lower(input.user) in data.admins\n"
        val bundle = bundleOf(mapOf("authz/policy.rego" to authz, "data.yaml" to "admins: [alice]\n"))
        val shaken = bundle.shake(rego, "authz/allow")
        val only = Rego(all.only(shaken.builtins))
        for (user in listOf("Alice", "Bob")) {
            val input = Obj.of("user" to Str(user))
            assertEquals(
                bundle.compile(rego).eval("data.authz.allow", input, bundle.data(rego)),
                shaken.bundle.compile(only).eval("data.authz.allow", input, shaken.bundle.data(only)),
            )
        }
    }
}
