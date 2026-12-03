package rego4k.compiler.typecheck

import rego4k.parser.grammar.Parser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.ast.terms.Term
import rego4k.compiler.Compiler
import rego4k.compiler.RegoCompiler
import rego4k.compiler.checks.RuleGraph
import rego4k.compiler.functionTypes
import rego4k.errors.RegoException
import rego4k.optins.Rego4kVolatile
import rego4k.types.ScalarType
import rego4k.types.Type

@OptIn(Rego4kVolatile::class)
class TypeCheckerTest {
    private val builtins = mapOf("plus" to Type.function(ScalarType.NUMBER, ScalarType.NUMBER, result = ScalarType.NUMBER))

    private val module = Parser().parseModule("package p\n\nx := plus(\"a\", 1)\n", "module.rego")

    @Test
    fun `the type checker of OPA finds a type error`() {
        val e = assertThrows<RegoException> { Compiler(builtins, emptySet()).compile(listOf(module)) }
        assertEquals(RegoException.TYPE, e.code)
    }

    @Test
    fun `a compiler uses the type checker that it gets, for example a decorator`() {
        val opa = TypeChecker(functionTypes(builtins))
        val withoutErrors = object : TypeChecker by opa {
            override fun checkRules(rules: List<TypedRule>, graph: RuleGraph, subjects: Map<String, Term>) =
                opa.checkRules(rules, graph, subjects).let { CheckedRules(it.types, emptyList()) }
        }
        val policy = RegoCompiler(builtins, emptySet(), withoutErrors).compile(listOf(module))
        assertEquals(setOf("p"), policy.packages.map { it.single() }.toSet())
    }

    @Test
    fun `two type checkers are equal if their builtins have the same signatures`() {
        assertEquals(TypeChecker(builtins), TypeChecker(builtins))
        val named = mapOf("plus" to Type.function("a" to ScalarType.NUMBER, "b" to ScalarType.NUMBER, result = "sum" to ScalarType.NUMBER))
        assertNotEquals(TypeChecker(builtins), TypeChecker(named))
    }
}
