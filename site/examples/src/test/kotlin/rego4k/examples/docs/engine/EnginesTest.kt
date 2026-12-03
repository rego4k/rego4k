package rego4k.examples.docs.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.examples.policies
import rego4k.values.Num
import rego4k.values.Value
import kotlin.io.path.readText

/** The programs of the docs page "Rego and its parts" (`site/content/pages/docs/engine.md`). */
class EnginesTest {
    @Test
    fun `the standard engine has the pure builtins, and the other engine reads a fixed time`() {
        val (standard, reproducible) = engines()
        assertEquals(Num(2), standard.evalTerm("count([1, 2])"))
        assertEquals(Num(1768467600000000000), reproducible.evalTerm("time.now_ns()"))
    }

    @Test
    fun `the policies compile from their directory and from text`() {
        val admin = Value.of(mapOf("user" to mapOf("roles" to listOf("admin"))))
        val policies = compiledPolicies(policies.resolve("authz.rego").readText())
        assertTrue(policies.all { it.allowed("data.authz.allow", admin) })
    }

    @Test
    fun `the second compile of the same modules is a hit`() {
        val statistics = cacheStatistics()
        assertEquals(1, statistics.hits)
        assertEquals(1, statistics.misses)
        assertEquals(1, statistics.entries)
    }

    @Test
    fun `the decorated parser parses each module`() {
        assertEquals(listOf("authz.rego", "authz_test.rego").map { policies.resolve(it).toString() }, parsedModules())
    }
}
