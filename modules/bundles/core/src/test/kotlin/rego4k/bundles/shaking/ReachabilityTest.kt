package rego4k.bundles.shaking

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.shaking.modules.changesLanguage
import rego4k.bundles.shaking.modules.groundPath
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

/** The tests of [Reachability.rulesOf], [changesLanguage] and [groundPath]. */
class ReachabilityTest {
    private val rego = Rego(Builtins.stdlib.pure(Re2Engine))

    private val module = rego.parser.parseModule(
        """
        package app

        import rego.v1
        import data.lib

        p[x] := 1 if some x in input
        q.r := 2
        q.s := lib.t
        """.trimIndent(),
        "app.rego",
    )

    @Test
    fun `rulesOf gives the rules on the path to a node and below it, and not the rules that they refer to`() {
        val reachability = Reachability(rego.compileModules(listOf(module)).compiled.root)
        fun rows(path: List<String>) = reachability.rulesOf(path).map { it.rule.location!!.row }.toList()
        assertEquals(listOf(7, 8), rows(listOf("app", "q")))
        assertEquals(listOf(6), rows(listOf("app", "p", "a")))
    }

    @Test
    fun `only the imports of rego and future change the language`() {
        assertEquals(listOf(true, false), module.imports.map { it.changesLanguage() })
    }

    @Test
    fun `the ground path of a rule stops at the first key that is not a string`() {
        assertEquals(listOf(listOf("p"), listOf("q", "r"), listOf("q", "s")), module.rules.map { it.groundPath() })
    }
}
