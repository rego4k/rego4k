package rego4k.caches

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.compiler.Compiler
import rego4k.parser.grammar.Parser

/**
 * The hash of a key. A constant hash obeys the contract of `hashCode`, but then each lookup in a cache examines all
 * its keys. Thus only the test of the spread finds it.
 */
class PolicyKeyTest {
    private val parser = Parser()
    private val compiler = Compiler(emptyMap(), emptySet())

    private fun key(module: String) = PolicyKey(CanonicalForm().apply { text(module) }.sha256(), parser, compiler)

    @Test
    fun `equal keys have equal hashes`() {
        assertEquals(key("package p"), key("package p"))
        assertEquals(key("package p").hashCode(), key("package p").hashCode())
    }

    @Test
    fun `distinct keys have distinct hashes`() {
        val keys = (1..8).map { key("package p$it") }
        assertEquals(8, keys.toSet().size)
        assertEquals(8, keys.map { it.hashCode() }.toSet().size)
    }
}
