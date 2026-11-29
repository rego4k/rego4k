package rego4k

import rego4k.ast.Module
import rego4k.compile.CompiledPolicy
import rego4k.compile.CompiledQuery
import rego4k.compile.Compiler
import rego4k.eval.Evaluator
import rego4k.parse.RegoParser

/** The engine without a JSON library. It parses, compiles and evaluates with [Value]s. It calls only the given [builtins]. */
class RegoEngine(private val builtins: Builtins = Builtins.NONE) {

    private fun arity(name: String): Int? = builtins[name]?.arity ?: if (name == "print") -1 else null

    fun compile(modules: Map<String, String>): Compiled =
        compileModules(modules.map { (file, src) -> RegoParser.parseModule(src, file) })

    fun compileModules(modules: List<Module>): Compiled = Compiled(Compiler(::arity).compile(modules))

    inner class Compiled internal constructor(val policy: CompiledPolicy) {
        fun query(query: String, input: Value?, data: Value = Obj.EMPTY, strict: Boolean = false, context: BuiltinContext = BuiltinContext()): List<Map<String, Value>> =
            prepare(query).eval(input, data, strict, context)

        /** Parses and compiles [query] one time, for repeated evaluation. This is like `PrepareForEval` in OPA. */
        fun prepare(query: String): Prepared = Prepared(Compiler(::arity).compileQuery(RegoParser.parseQuery(query)))

        inner class Prepared internal constructor(private val compiled: CompiledQuery) {
            fun eval(input: Value?, data: Value = Obj.EMPTY, strict: Boolean = false, context: BuiltinContext = BuiltinContext()): List<Map<String, Value>> =
                Evaluator(policy, builtins, data).query(compiled, input, strict, context)
        }
    }

    /** Evaluates a constant term, for example an `input_term`. */
    fun evalTerm(source: String): Value? =
        compileModules(emptyList()).query("__x__ = ($source)", null).firstOrNull()?.get("__x__")
}
