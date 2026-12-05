package rego4k.descriptions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import rego4k.builtins.Builtins
import rego4k.impure.stdlib
import rego4k.provided.stdlib
import rego4k.stdlib.stdlib
import rego4k.values.Str
import rego4k.yaml.yaml
import rego4k.re2.Re2Engine

/**
 * Each builtin of rego4k has the description of the builtin of OPA with the same name, or no description if OPA has none.
 * The test reads the descriptions of OPA from `opa capabilities --current`. It needs the opa binary in `OPA_BIN` or in
 * `.bench-tools/opa`. Without it, the test does not run.
 */
class BuiltinDescriptionsTest {
    /** The description of each builtin of OPA that has one, by name. */
    private fun opaDescriptions(): Map<String, String> = opaBuiltins()
        .mapNotNull { b -> (b["description"] as Str?)?.let { (b["name"] as Str).value to it.value } }
        .toMap()

    /** Each `Builtins` separately, because a later `Builtins` replaces some pure builtins. */
    @TestFactory
    fun `each builtin has the description of OPA`(): List<DynamicTest> {
        assumeTrue(opa.canExecute(), "no opa binary")
        val expected = opaDescriptions()
        return listOf(Builtins.Pure.stdlib(Re2Engine), Builtins.Provided.stdlib, Builtins.Impure.stdlib, Builtins.yaml).flatMap { builtins ->
            builtins.types.keys.map { name -> DynamicTest.dynamicTest(name) { assertEquals(expected[name], builtins[name]!!.description) } }
        }
    }
}
