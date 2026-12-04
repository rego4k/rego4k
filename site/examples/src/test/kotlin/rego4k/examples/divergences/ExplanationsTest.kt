package rego4k.examples.divergences

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.encodings.JsonReader
import rego4k.errors.RegoException
import rego4k.evaluator.tracers.explanations.Explanation
import rego4k.examples.divergences.Fragments.policy
import rego4k.examples.divergences.Fragments.trace
import rego4k.optins.Rego4kVolatile
import rego4k.server.opa.Explanations
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/** The fragments of the differences of the trace and the explanations. Each test checks the steps of rego4k that the page states. */
class ExplanationsTest {
    private val input = Value.of(mapOf("xs" to listOf(1, 2), "a" to 1, "b" to 2, "x" to 1, "y" to 2, "z" to 4))

    /** The [explanation] of the [query] on the [module], each line without its location and its indentation. */
    private fun explain(module: String, query: String, explanation: Explanation = Explanation.FULL, strictBuiltinErrors: Boolean = false) =
        explanation.lines(trace(module, query, input, strictBuiltinErrors)).map { it.replace(Regex("""^\S+\s+(?:\| )*"""), "") }

    @Test
    fun `the vars of the traced evaluation have numbers from 1000000`() {
        val module = """
            package test

            p if {
                # example divergences-local-vars
                # OPA: __local0__ = input.xs; count(__local0__, __local1__); gt(__local1__, 1)
                count(input.xs) > 1
                                      # rego4k: __local1000000__ = input.xs;
                                      # count(__local1000000__, __local1__); gt(__local1__, 1)
                # example end
            }
        """.trimIndent()
        val lines = explain(module, "data.test.p")
        assertTrue("Eval __local1000000__ = input.xs" in lines, lines.joinToString("\n"))
        assertTrue("Eval count(__local1000000__, __local1__)" in lines, lines.joinToString("\n"))
        assertTrue("Eval gt(__local1__, 1)" in lines, lines.joinToString("\n"))
    }

    @Test
    fun `rego4k evaluates a template string as one term`() {
        val query = """
            # example divergences-template-strings
            # OPA: Eval internal.template_string([__localq0__, " ", __localq2__], __localq4__)
            x := $"{input.a} {input.b}"
                                          # rego4k: Eval __localq8__ = $"{{...}} {{...}}"
            # example end
        """.trimIndent()
        val lines = explain("package test\n", query)
        assertTrue(lines.any { Regex("""Eval __localq8__ = \$"\{\{.*\}\} \{\{.*\}\}"""").matches(it) }, lines.joinToString("\n"))
        assertFalse(lines.any { "internal.template_string" in it })
    }

    @Test
    fun `rego4k evaluates the collection of the head in an expression of its own`() {
        val module = """
            package test

            # example divergences-head-collection
            # rego4k: Eval __local4__ = [__local5__, __local6__]
            p := [count(a), count(b)] if { a := "x"; b := "yz" }
            # example end
        """.trimIndent()
        val lines = explain(module, "data.test.p")
        assertTrue("Eval __local4__ = [__local5__, __local6__]" in lines, lines.joinToString("\n"))
    }

    @Test
    fun `rego4k keeps the expression of not`() {
        val query = """
            # example divergences-not-calls
            # OPA: Eval not {__local0__ = input.x; __local1__ = input.y; ...}
            not plus(input.x, input.y) = input.z
            # example end
        """.trimIndent()
        val lines = explain("package test\n", query)
        assertTrue(lines.any { it.startsWith("Eval not ") && "{" !in it }, lines.joinToString("\n"))
    }

    @Test
    fun `rego4k evaluates the rule of a with before the expression`() {
        val module = """
            package test

            q if true

            f := 1

            # example divergences-with-function
            # rego4k: the steps of f before q. OPA: the steps of f in q.
            p if q with time.now_ns as f
            # example end
        """.trimIndent()
        val lines = explain(module, "data.test.p")
        assertTrue(lines.indexOf("Enter data.test.f") in 0..<lines.indexOf("Enter data.test.q"), lines.joinToString("\n"))
    }

    @Test
    fun `rego4k looks up all the rules of the ref one time`() {
        val module = """
            package test

            # example divergences-ref-head
            q[1] := 1
            q[2] := 1
            # OPA: Index data.test.q[1] (matched 1 rule)
            # rego4k: Index data.test.q (matched 2 rules)
            p := count([x | q[x]])
            # example end
        """.trimIndent()
        val lines = explain(module, "data.test.p")
        assertTrue("Index data.test.q (matched 2 rules)" in lines, lines.joinToString("\n"))
    }

    @Test
    fun `the debug explanation has one unification for each expression`() {
        val query = """
            # example divergences-unify
            # OPA: Unify x = input.xs[i], Unify 0 = i, Unify 1 = x, ...
            # rego4k: Unify x = input.xs[i]
            x := input.xs[i]
            # example end
        """.trimIndent()
        val lines = explain("package test\n", query, Explanation.DEBUG)
        assertEquals(listOf("Unify x = input.xs[i]"), lines.filter { it.startsWith("Unify") })
    }

    @Test
    fun `the trace ends at the error`() {
        val module = """
            package test

            # example divergences-error-trace
            # strict: OPA: Fail div(1, 0, __local0__), then more steps
            # rego4k: the trace ends at the call
            p if 1 / 0 == 1
            # example end
        """.trimIndent()
        assertThrows<RegoException> { policy(module).query("data.test.p", strictBuiltinErrors = true) }
        val lines = explain(module, "data.test.p", strictBuiltinErrors = true)
        assertTrue(lines.last().startsWith("Eval div(1, 0, "), lines.joinToString("\n"))
    }

    @Test
    @OptIn(Rego4kVolatile::class)
    fun `the node of a rule in the JSON form has the ref of the rule from data`() {
        val module = """
            package app

            # example divergences-json-explanation
            # OPA: {"head": {"name": "allow", "ref": [allow], ...}}
            # rego4k: the ref data.app.allow
            allow if input.user == "alice"
            # example end
        """.trimIndent()
        val events = trace(module, "data.app.allow", Value.of(mapOf("user" to "alice")))
        val json = JsonReader.parse(Explanations.value(Explanation.FULL, events, pretty = false).toString()) as Arr
        fun Value.at(vararg keys: String): Value = keys.fold(this) { node, key -> (node as Obj)[Str(key)]!! }
        val rule = json.items.first { it.at("type") == Str("rule") }
        assertEquals(listOf("data", "app", "allow"), (rule.at("node", "head", "ref") as Arr).items.map { (it.at("value") as Str).value })
    }
}
