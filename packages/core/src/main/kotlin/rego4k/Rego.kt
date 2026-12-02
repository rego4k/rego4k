package rego4k

import rego4k.ast.Module
import rego4k.builtins.*
import rego4k.builtins.contexts.BuiltinContext
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledQuery
import rego4k.compiler.Compiler
import rego4k.evaluator.Evaluator
import rego4k.evaluator.QueryResult
import rego4k.evaluator.rules.RuleIndexes
import rego4k.evaluator.tracers.Tracer
import rego4k.values.*
import rego4k.parser.grammar.RegoParser
import rego4k.parser.parseModule
import rego4k.types.Type
import java.time.Instant
import java.time.InstantSource
import java.time.ZoneId

/**
 * The entry point. It parses, compiles and evaluates Rego. The documents (input, data and results) are [Value]s.
 * To use the nodes of a JSON library, convert them at the edge: the `rego4k-http4k` module does this for any
 * http4k `Json` (Jackson, Gson, Moshi, ...).
 *
 * The engine has only the [builtins] that you give it. Operators such as `==` and `+` are builtins too.
 * The pure builtins of the OPA standard library are one set of builtins (`Builtins.stdlib`, in the `rego4k-builtins-stdlib-pure`
 * module). Its provided builtins are another set (`Builtins.provided`, in the `rego4k-builtins-stdlib-provided` module),
 * and its impure builtins are a third set (`Builtins.impure`, in the `rego4k-builtins-stdlib-impure` module).
 * Your own builtins are the same as the standard ones. You can use them together with the standard library or in its place.
 *
 * ```
 * val rego = Rego(Builtins.stdlib + Builtin.Pure("hello", 1) { args -> Str("hello ${args.str(0)}") })
 * val policy = rego.compile(mapOf(RegoFileName("policy.rego") to RegoFile(source)))
 * val allowed = policy.eval("data.example.allow", input = Obj.of("user" to Str("bob")))
 * ```
 *
 * [metadataBlocks] tells the parser what to do with a `# METADATA` block. By default, it reads the annotations of the block,
 * with the `yaml.unmarshal` builtin. With [MetadataBlocks.COMMENTS], the blocks stay comments and the engine needs no YAML.
 *
 * The runtime provides values to the provided builtins (see [Builtin.Provided]). A test can fix each value:
 * - [timestamps] gives the time of each query, for example for `time.now_ns`. The engine reads it one time when the
 *   query starts.
 * - [localZone] is the zone of `"Local"` in the `time.*` builtins. By default, it is the zone of the JVM.
 * - [runtime] is the value of `opa.runtime`. By default, it is an empty object.
 * ```
 * val rego = Rego(Builtins.stdlib + Builtins.provided, timestamps = InstantSource.fixed(Instant.parse("2026-01-01T00:00:00Z")))
 * ```
 * The time zone data comes from the JVM (see `ZoneData`), so a `Rego` cannot replace it.
 *
 * If [pure] is true, the engine rejects each impure builtin (see [Builtin.Impure]). Then the result of each query
 * depends only on the policy, the input, the data and the provided values that it read, so a reader can reproduce it.
 */
class Rego(
    builtins: Builtins = Builtins.NONE,
    private val metadataBlocks: MetadataBlocks = MetadataBlocks.ANNOTATIONS,
    val timestamps: InstantSource = InstantSource.system(),
    val localZone: ZoneId = ZoneId.systemDefault(),
    val runtime: Value = Obj.EMPTY,
    pure: Boolean = false,
) {

    /**
     * The builtins of the engine: the [builtins] that you give, and `rego.metadata.chain` and `rego.metadata.rule`.
     * In a rule, the compiler replaces a call of `rego.metadata.*` with the metadata of the rule.
     * Thus these two builtins run only in a query, where they give an error, as in OPA.
     */
    val builtins = builtins + Builtins.of(
        Builtin.Pure("rego.metadata.chain", Type.function(result = "chain" to Type.arrayOf(Type.ANY)),
            description = "Returns the chain of metadata for the active rule.\n" +
                "Ordered starting at the active rule, going outward to the most distant node in its package ancestry.\n" +
                "A chain entry is a JSON document with two members: \"path\", an array representing the path of the node; and \"annotations\", a JSON document containing the annotations declared for the node.\n" +
                "The first entry in the chain always points to the active rule, even if it has no declared annotations (in which case the \"annotations\" member is not present).",
        ) { outsideRule("rego.metadata.chain") },
        Builtin.Pure("rego.metadata.rule", Type.function(result = "output" to Type.ANY), description = "Returns annotations declared for the active rule and using the _rule_ scope.") { outsideRule("rego.metadata.rule") },
    )

    init {
        val impure = this.builtins.impure
        require(!pure || impure.isEmpty()) { "a pure Rego cannot have impure builtins: ${impure.sorted().joinToString(", ")}" }
    }

    private fun outsideRule(name: String): Nothing =
        throw BuiltinException("the $name function must only be called within the scope of a rule")

    /** Parses and compiles [modules]. See [parse] for the `# METADATA` blocks. */
    fun compile(modules: Map<RegoFileName, RegoFile>): Policy = compileModules(modules.map { (name, file) -> parse(name, file) })

    /**
     * Parses one module. With [MetadataBlocks.ANNOTATIONS], a `# METADATA` block needs the `yaml.unmarshal` builtin
     * (`rego4k-builtins-yaml`). With [MetadataBlocks.COMMENTS], a block stays a comment.
     */
    fun parse(name: RegoFileName, file: RegoFile): Module = when (metadataBlocks) {
        MetadataBlocks.ANNOTATIONS -> RegoParser.parseModule(file.source, name.value, builtins)
        MetadataBlocks.COMMENTS -> RegoParser.parseModuleWithoutAnnotations(file.source, name.value)
    }

    fun compileModules(modules: List<Module>): Policy = Policy(compiler.compile(modules))

    /** Evaluates a constant term, for example an `input_term`. */
    fun evalTerm(source: String): Value? = compileModules(emptyList()).eval(source)

    /** The compiler of the engine. Each compile has its own state, so all the compiles share it. */
    private val compiler = Compiler(this.builtins.types, this.builtins.generative)

    /** Compiled modules. Run queries against them with [query], [eval] or [prepare]. */
    inner class Policy internal constructor(val compiled: CompiledPolicy) {
        /** The rule indexes of the policy. All its queries share them (see [RuleIndexes]). */
        private val ruleIndexes = RuleIndexes(compiled.root)

        /**
         * Runs [query]. Returns one map of variable bindings for each solution.
         * If [strictBuiltinErrors] is true, an error in a builtin stops the query. If it is false, the call is undefined.
         * The [tracer] gets each step of the evaluation. See [Tracer].
         */
        fun query(
            query: String,
            input: Value? = null,
            data: Value = Obj.EMPTY,
            strictBuiltinErrors: Boolean = false,
            tracer: Tracer? = null,
        ): List<Map<String, Value>> = prepare(query).eval(input, data, strictBuiltinErrors, tracer)

        /** Evaluates [query] and returns the value of its single expression. If the value is undefined, returns null. */
        fun eval(query: String, input: Value? = null, data: Value = Obj.EMPTY): Value? =
            query("__result__ = ($query)", input, data).firstOrNull()?.get("__result__")

        /** Parses and compiles [query] one time, for repeated evaluation. This is like `PrepareForEval` in OPA. */
        fun prepare(query: String): Prepared = Prepared(compiler.compileQuery(RegoParser.parseQuery(query), compiled))

        inner class Prepared internal constructor(private val query: CompiledQuery) {
            /** Evaluates the query. See [Policy.query]. */
            fun eval(input: Value? = null, data: Value = Obj.EMPTY, strictBuiltinErrors: Boolean = false, tracer: Tracer? = null): List<Map<String, Value>> =
                result(input, data, strictBuiltinErrors, tracer = tracer).solutions

            /**
             * Evaluates the query at [timestamp], with the [localZone] and the [runtime], and returns the solutions with
             * the facts that a reader needs to reproduce them: the provided values that the query read, and whether the
             * query called an impure builtin. To reproduce a result, evaluate the query again with the same input, data
             * and provided values. The [tracer] gets each step of the evaluation.
             */
            fun result(
                input: Value? = null,
                data: Value = Obj.EMPTY,
                strictBuiltinErrors: Boolean = false,
                timestamp: Instant = timestamps.instant(),
                localZone: ZoneId = this@Rego.localZone,
                runtime: Value = this@Rego.runtime,
                tracer: Tracer? = null,
            ): QueryResult {
                val context = BuiltinContext(builtins, timestamp, localZone, runtime)
                return Evaluator(compiled, builtins, data, ruleIndexes, tracer).query(query, input, context, strictBuiltinErrors)
            }
        }
    }
}
