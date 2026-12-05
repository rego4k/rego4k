package rego4k.compiler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.compiler.checks.graphs.RuleGraph
import rego4k.compiler.checks.graphs.RulePath
import rego4k.compiler.checks.safevars.isGeneratedVar
import rego4k.compiler.typecheck.environments.TypeTree
import rego4k.parser.grammar.Parser
import rego4k.types.ScalarType
import rego4k.values.Str
import rego4k.values.Value

/**
 * The tests of the lookups of the compiler that a tool can call: [isConstantRule], [isGeneratedVar],
 * [RuleGraph.dependencyOrder], [RuleGraph.cycle] and [TypeTree.leaves].
 */
class CompilerLookupsTest {
    private fun rules(source: String) = Parser().parseModule("package p\n\n$source", "p.rego").rules

    private fun graph(source: String) = RuleGraph(rules(source).map { RulePath(listOf(Str("p"), Str((it.head.ref.head as Var).name)), it) })

    @Test
    fun `a rule with no body and only scalars in its head is constant`() {
        assertEquals(listOf(true, true, false, false), rules("a := 1\nb.c := \"x\"\nd := [1]\ne := 1 if input.x").map(::isConstantRule))
    }

    @Test
    fun `a var that the compiler made is generated, and a wildcard is not`() {
        assertTrue(isGeneratedVar("\$arg0"))
        assertTrue(isGeneratedVar("__local0__"))
        assertFalse(isGeneratedVar("\$_0"))
        assertFalse(isGeneratedVar("x"))
    }

    @Test
    fun `the dependency order puts a rule after the rules that it uses`() {
        val graph = graph("a := data.p.b\nb := data.p.c\nc := 1")
        assertEquals(listOf("data.p.c", "data.p.b", "data.p.a"), graph.dependencyOrder().map { it.toString() })
    }

    @Test
    fun `the cycle of a recursive rule is the shortest path back to it`() {
        val graph = graph("a := data.p.b\nb := data.p.a\nc := 1")
        assertEquals(listOf("data.p.a", "data.p.b", "data.p.a"), graph.cycle(graph.rules[0])?.map { it.toString() })
        assertNull(graph.cycle(graph.rules[2]))
    }

    @Test
    fun `the leaves of a type tree are the paths to the nodes with a type`() {
        val tree = TypeTree()
        tree.put(listOf<Value>(Str("a"), Str("b")), ScalarType.STRING)
        assertEquals(listOf(listOf<Term>(Scalar(Str("a")), Scalar(Str("b"))) to ScalarType.STRING), tree.leaves())
    }
}
