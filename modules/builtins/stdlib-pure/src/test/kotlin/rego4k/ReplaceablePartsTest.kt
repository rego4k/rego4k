package rego4k

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.builtins.Builtins
import rego4k.builtins.contexts.BuiltinContext
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledQuery
import rego4k.evaluator.Evaluator
import rego4k.evaluator.rules.RuleIndexes
import rego4k.evaluator.tracers.Tracer
import rego4k.caches.RegoCache
import rego4k.parser.grammar.Parser
import rego4k.stdlib.stdlib
import rego4k.values.Bool
import rego4k.values.Value
import rego4k.stdlib.regex.JavaRegexEngine

/** A `Rego` with parts that the application decorates, as "Hackable, composable, pluggable" on the site shows. */
class ReplaceablePartsTest {
    private val timed = mutableListOf<String>()

    private fun <T> logTime(name: String, block: () -> T): T = block().also { timed += name }

    private fun example(): Rego {
        val parser = Parser(Builtins.stdlib.pure(JavaRegexEngine))
        val rego = Rego(
            builtins = Builtins.stdlib.pure(JavaRegexEngine),
            parser = object : Parser by parser {   // a decorator of the default parser
                override fun parseModule(source: String, file: String) = logTime("parse") { parser.parseModule(source, file) }
            },
            cache = RegoCache(maxBytes = 64_000_000),
        )
        return rego
    }

    @Test
    fun `the decorated parser parses each module`() {
        val policy = example().compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\n\nallow := 1 + 1 == 2\n")))
        assertEquals(Bool.TRUE, policy.eval("data.p.allow"))
        assertEquals(listOf("parse"), timed)
    }

    @Test
    fun `a Rego and its evaluator can be decorated`() {
        val queries = mutableListOf<CompiledQuery>()
        val evaluator = Evaluator()
        val counted = object : Evaluator by evaluator {
            override fun query(
                policy: CompiledPolicy, ruleIndexes: RuleIndexes, query: CompiledQuery, input: Value?, data: Value,
                context: BuiltinContext, strict: Boolean, tracer: Tracer?,
            ) = evaluator.query(policy, ruleIndexes, query, input, data, context, strict, tracer).also { queries += query }
        }
        val rego = Rego(Builtins.stdlib.pure(JavaRegexEngine), evaluator = counted)
        val compiled = mutableListOf<RegoFileName>()
        val logged = object : Rego by rego {
            override fun compile(modules: Map<RegoFileName, RegoFile>) = rego.compile(modules).also { compiled += modules.keys }
        }
        assertEquals(Bool.TRUE, logged.compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\n\nallow := true\n"))).eval("data.p.allow"))
        assertEquals(1, queries.size)
        assertEquals(listOf(RegoFileName("p.rego")), compiled)
    }
}
