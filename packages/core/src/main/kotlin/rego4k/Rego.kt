package rego4k

import rego4k.ast.Module
import rego4k.builtins.*
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledQuery
import rego4k.compiler.Compiler
import rego4k.evaluator.Evaluator
import rego4k.values.*
import rego4k.evaluator.evalTerm
import rego4k.parser.grammar.RegoParser
import rego4k.parser.parseModule

/**
 * The entry point. It parses, compiles and evaluates Rego. The documents (input, data and results) are [Value]s.
 * To use the nodes of a JSON library, convert them at the edge: the `rego4k-http4k` module does this for any
 * http4k `Json` (Jackson, Gson, Moshi, ...).
 *
 * The engine has only the [builtins] that you give it. Operators such as `==` and `+` are builtins too.
 * The OPA standard library is one set of builtins (`Builtins.stdlib`, in the `rego4k-builtins-stdlib` module).
 * Your own builtins are the same as the standard ones. You can use them together with the standard library or in its place.
 *
 * ```
 * val rego = Rego(Builtins.stdlib + Builtin("hello", 1) { args -> Str("hello ${args.str(0)}") })
 * val policy = rego.compile(mapOf(RegoFileName("policy.rego") to RegoFile(source)))
 * val allowed = policy.eval("data.example.allow", input = Obj.of("user" to Str("bob")))
 * ```
 */
class Rego(private val builtins: Builtins = Builtins.NONE) {

    /** Parses and compiles [modules]. `# METADATA` blocks need the `yaml.unmarshal` builtin (`rego4k-builtins-yaml`). */
    fun compile(modules: Map<RegoFileName, RegoFile>): Policy = compileModules(modules.map { (name, file) -> parse(name, file) })

    /** Parses one module. `# METADATA` blocks need the `yaml.unmarshal` builtin (`rego4k-builtins-yaml`). */
    fun parse(name: RegoFileName, file: RegoFile): Module = RegoParser.parseModule(file.source, name.value, builtins)

    fun compileModules(modules: List<Module>): Policy = Policy(Compiler(::arity).compile(modules))

    /** Evaluates a constant term, for example an `input_term`. */
    fun evalTerm(source: String): Value? = compileModules(emptyList()).eval(source)

    /** The arity of a builtin. The evaluator itself handles `print` (any number of args) and `rego.metadata.*` (no args). */
    private fun arity(name: String): Int? = builtins[name]?.arity ?: when (name) {
        "print" -> -1
        "rego.metadata.chain", "rego.metadata.rule" -> 0
        else -> null
    }

    /** Compiled modules. Run queries against them with [query], [eval] or [prepare]. */
    inner class Policy internal constructor(val compiled: CompiledPolicy) {
        /**
         * Runs [query]. Returns one map of variable bindings for each solution.
         * If [strictBuiltinErrors] is true, an error in a builtin stops the query. If it is false, the call is undefined.
         */
        fun query(query: String, input: Value? = null, data: Value = Obj.EMPTY, strictBuiltinErrors: Boolean = false): List<Map<String, Value>> =
            prepare(query).eval(input, data, strictBuiltinErrors)

        /** Evaluates [query] and returns the value of its single expression. If the value is undefined, returns null. */
        fun eval(query: String, input: Value? = null, data: Value = Obj.EMPTY): Value? =
            query("__result__ = ($query)", input, data).firstOrNull()?.get("__result__")

        /** Parses and compiles [query] one time, for repeated evaluation. This is like `PrepareForEval` in OPA. */
        fun prepare(query: String): Prepared = Prepared(Compiler(::arity).compileQuery(RegoParser.parseQuery(query), compiled))

        inner class Prepared internal constructor(private val query: CompiledQuery) {
            fun eval(input: Value? = null, data: Value = Obj.EMPTY, strictBuiltinErrors: Boolean = false): List<Map<String, Value>> =
                Evaluator(compiled, builtins, data).query(query, input, strictBuiltinErrors)
        }
    }
}
