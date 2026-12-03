package rego4k

import rego4k.ast.Module
import rego4k.builtins.Builtin
import rego4k.builtins.BuiltinException
import rego4k.builtins.Builtins
import rego4k.builtins.contexts.BuiltinContext
import rego4k.builtins.contexts.ImpureCalls
import rego4k.caches.CachedPolicy
import rego4k.caches.CanonicalForm
import rego4k.caches.PolicyKey
import rego4k.caches.RegoCache
import rego4k.compiler.Compiler
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledQuery
import rego4k.evaluator.Evaluator
import rego4k.evaluator.QueryResult
import rego4k.evaluator.rules.RuleIndexes
import rego4k.evaluator.tracers.Tracer
import rego4k.evaluator.tracers.TracingEvaluator
import rego4k.parser.grammar.Parser
import rego4k.types.Type
import rego4k.values.Obj
import rego4k.values.Value
import java.time.Instant
import java.time.InstantSource
import java.time.ZoneId

/**
 * The entry point. It parses, compiles and evaluates Rego. The documents (input, data and results) are [Value]s.
 * To use the nodes of a JSON library, convert them at the edge: the `rego4k-http4k-json` module does this for any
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
 * The [parser] parses the modules and the queries. By default, it reads each `# METADATA` block with the `yaml.unmarshal`
 * builtin of [builtins]. With `Parser(metadataBlocks = MetadataBlocks.COMMENTS)`, the blocks stay comments and the engine
 * needs no YAML. A user can replace the parser or decorate it.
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
 *
 * If [cache] is not null, [compile] keeps each compiled policy in it, and it compiles the same modules only one time.
 * By default, a `Rego` has no cache. See [RegoCache].
 * ```
 * val rego = Rego(Builtins.stdlib, cache = RegoCache(maxBytes = 64L * 1024 * 1024, maxEntries = 100))
 * ```
 */
class Rego(
    builtins: Builtins = Builtins.NONE,
    /** Parses the modules of [compile], and each query. */
    val parser: Parser = Parser(builtins),
    val timestamps: InstantSource = InstantSource.system(),
    val localZone: ZoneId = ZoneId.systemDefault(),
    val runtime: Value = Obj.EMPTY,
    pure: Boolean = false,
    /** The cache of compiled policies, or null if each compile is new. */
    val cache: RegoCache? = null,
) {

    /**
     * The builtins of the engine: the [builtins] that you give, and `rego.metadata.chain` and `rego.metadata.rule`.
     * In a rule, the compiler replaces a call of `rego.metadata.*` with the metadata of the rule.
     * Thus these two builtins run only in a query, where they give an error, as in OPA.
     */
    val builtins = builtins + Builtins.of(
        Builtin.Pure(
            "rego.metadata.chain",
            Type.function(result = "chain" to Type.arrayOf(Type.ANY)),
            description = "Returns the chain of metadata for the active rule.\n" +
                    "Ordered starting at the active rule, going outward to the most distant node in its package ancestry.\n" +
                    "A chain entry is a JSON document with two members: \"path\", an array representing the path of the node; and \"annotations\", a JSON document containing the annotations declared for the node.\n" +
                    "The first entry in the chain always points to the active rule, even if it has no declared annotations (in which case the \"annotations\" member is not present).",
        ) { outsideRule("rego.metadata.chain") },
        Builtin.Pure(
            "rego.metadata.rule",
            Type.function(result = "output" to Type.ANY),
            description = "Returns annotations declared for the active rule and using the _rule_ scope."
        ) { outsideRule("rego.metadata.rule") },
    )

    init {
        val impure = this.builtins.impure
        require(!pure || impure.isEmpty()) {
            "a pure Rego cannot have impure builtins: ${
                impure.sorted().joinToString(", ")
            }"
        }
    }

    private fun outsideRule(name: String): Nothing =
        throw BuiltinException("the $name function must only be called within the scope of a rule")

    /**
     * Parses and compiles [modules] with the [parser] and the compiler.
     *
     * If the `Rego` has a [cache], the key of the compiled policy is a SHA-256 hash of all the inputs of the compile:
     * - the name and the text of each module, in the order of [modules];
     * - the name, the type and the kind (generative or not) of each builtin. The compiler reads only these parts of a builtin.
     *
     * The key also holds the [parser]: two `Rego`s share a policy only if their parsers are equal. For example, two
     * `RegoParser`s with different implementations of `yaml.unmarshal` are not equal.
     */
    fun compile(modules: Map<RegoFileName, RegoFile>): Policy {
        val parse = { modules.map { (name, file) -> parser.parseModule(file.source, name.value) } }
        return if (cache == null) compileModules(parse()) else Policy(cache.policy(cacheKey(modules)) {
            compiler.compile(
                parse()
            )
        })
    }

    /** The key of [modules] in the [cache]: the SHA-256 hash of the inputs of the compile, and the [parser]. See [compile]. */
    private fun cacheKey(modules: Map<RegoFileName, RegoFile>): PolicyKey = CanonicalForm().run {
        text(compileOptions)
        size(modules.size)
        for ((name, file) in modules) {
            text(name.value)
            text(file.source)
        }
        PolicyKey(sha256(), parser)
    }

    /**
     * The SHA-256 hash of the options that change a compile: the name, the type and the kind of each builtin. The `Rego`
     * computes it one time, at its first [compile] with a cache, so a cache hit does not hash the builtins.
     */
    private val compileOptions: String by lazy {
        CanonicalForm().run {
            val types = builtins.types.toSortedMap()
            val generative = builtins.generative
            size(types.size)
            for ((name, type) in types) {
                text(name)
                type(type)
                text(if (name in generative) "generative" else "function")
            }
            sha256()
        }
    }

    fun compileModules(modules: List<Module>): Policy = Policy(compiler.compile(modules))

    /** Evaluates a constant term, for example an `input_term`. */
    fun evalTerm(source: String): Value? = compileModules(emptyList()).eval(source)

    /** The compiler of the engine. Each compile has its own state, so all the compiles share it. */
    private val compiler = Compiler(this.builtins.types, this.builtins.generative)

    /**
     * Compiled modules. Run queries against them with [query], [eval] or [prepare].
     * All the queries share the [ruleIndexes] (see [RuleIndexes]). If the policy is in a cache, [cached] records each
     * evaluation as a use.
     */
    inner class Policy private constructor(
        val compiled: CompiledPolicy,
        private val ruleIndexes: RuleIndexes,
        private val cached: CachedPolicy?,
    ) {
        internal constructor(compiled: CompiledPolicy) : this(compiled, RuleIndexes(compiled.root), null)

        internal constructor(cached: CachedPolicy) : this(cached.compiled, cached.ruleIndexes, cached)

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
        fun prepare(query: String): Prepared = Prepared(compiler.compileQuery(parser.parseQuery(query), compiled))

        inner class Prepared internal constructor(private val query: CompiledQuery) {
            /** Evaluates the query. See [Policy.query]. */
            fun eval(
                input: Value? = null,
                data: Value = Obj.EMPTY,
                strictBuiltinErrors: Boolean = false,
                tracer: Tracer? = null
            ): List<Map<String, Value>> =
                result(input, data, strictBuiltinErrors, tracer = tracer).solutions

            /**
             * Evaluates the query at [timestamp], with the [localZone] and the [runtime], and returns the solutions with
             * the facts that a reader needs to reproduce them: the provided values that the query read, and whether the
             * query called an impure builtin. To reproduce a result, evaluate the query again with the same input, data
             * and provided values. The [tracer] gets each step of the evaluation. [impureCalls] makes each call of an
             * impure builtin (see [ImpureCalls]), for example from a record of the calls of an earlier evaluation.
             */
            fun result(
                input: Value? = null,
                data: Value = Obj.EMPTY,
                strictBuiltinErrors: Boolean = false,
                timestamp: Instant = timestamps.instant(),
                localZone: ZoneId = this@Rego.localZone,
                runtime: Value = this@Rego.runtime,
                tracer: Tracer? = null,
                impureCalls: ImpureCalls = ImpureCalls.LIVE,
            ): QueryResult {
                cached?.used()
                val context = BuiltinContext(builtins, timestamp, localZone, runtime, impureCalls)
                // Each branch calls `query` on its own class. If the branches gave one `Evaluator`, the JVM would load
                // `TracingEvaluator` to verify this function. Then the JIT compiler must examine the class of the
                // evaluator at each step of the trace (see `Evaluator`).
                if (tracer == null) return Evaluator(compiled, builtins, data, ruleIndexes).query(query, input, context, strictBuiltinErrors)
                return TracingEvaluator(compiled, builtins, data, ruleIndexes, tracer).query(query, input, context, strictBuiltinErrors)
            }
        }
    }
}
