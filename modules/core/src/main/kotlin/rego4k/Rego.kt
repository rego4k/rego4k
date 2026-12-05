package rego4k

import rego4k.ast.Module
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Var
import rego4k.builtins.Builtin
import rego4k.builtins.BuiltinException
import rego4k.budgets.Budget
import rego4k.budgets.BudgetMeter
import rego4k.builtins.Builtins
import rego4k.builtins.contexts.BuiltinContext
import rego4k.builtins.contexts.ImpureCalls
import rego4k.builtins.contexts.PrintHook
import rego4k.caches.CachedPolicy
import rego4k.caches.CanonicalForm
import rego4k.caches.PolicyKey
import rego4k.caches.RegoCache
import rego4k.compiler.Compiler
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledQuery
import rego4k.evaluator.Evaluator
import rego4k.evaluator.QueryResult
import rego4k.partial.PartialEvaluator
import rego4k.partial.PartialOptions
import rego4k.partial.PartialResult
import rego4k.errors.RegoException
import rego4k.evaluator.tracers.Tracer
import rego4k.parser.grammar.Parser
import rego4k.sources.Source
import rego4k.types.Type
import rego4k.values.Bool
import rego4k.values.Obj
import rego4k.values.Value
import java.nio.file.Path
import java.time.Instant
import java.time.InstantSource
import java.time.ZoneId
import rego4k.optins.Rego4kVolatile

/**
 * The entry point. It parses, compiles and evaluates Rego. The documents (input, data and results) are [Value]s.
 * To use the nodes of a JSON library, convert them at the edge: the `rego4k-http4k-json` module does this for any
 * http4k `Json` (Jackson, Gson, Moshi, ...).
 *
 * `Rego(...)` gives the engine of rego4k (see [Companion.invoke]). The engine has only the [builtins] that you give it.
 * Operators such as `==` and `+` are builtins too. The pure builtins of the OPA standard library are one set of builtins
 * (`Builtins.Pure.stdlib(regex)`, in the `rego4k-builtins-stdlib-pure` module). Its provided builtins are another set
 * (`Builtins.Provided.stdlib`, in the `rego4k-builtins-stdlib-provided` module), and its impure builtins are a third set
 * (`Builtins.Impure.stdlib`, in the `rego4k-builtins-stdlib-impure` module). Your own builtins are the same as the standard
 * ones. You can use them together with the standard library or in its place.
 *
 * ```
 * val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtin.Pure("hello", 1) { args -> Str("hello ${args.str(0)}") })
 * val policy = rego.compile(RegoFileName("policy.rego") to RegoFile(source))
 * val allowed = policy.allowed("data.example.allow", input = Value.of("user" to "bob"))
 * ```
 *
 * `Rego` is an interface, and its parts are interfaces: the [parser], the [compiler], the [evaluator] and the [cache].
 * `Rego(...)` gets them by constructor injection, so an application can replace or decorate each part, or `Rego` itself.
 */
interface Rego {
    /** The builtins of the engine. The evaluator calls them, and each query gets them in its [BuiltinContext]. */
    val builtins: Builtins

    /** Parses the modules of [compile], and each query. */
    val parser: Parser

    /** Compiles the modules and the queries. */
    val compiler: Compiler

    /** Evaluates the queries. */
    val evaluator: Evaluator

    /** Keeps the compiled policies of [compile]. */
    val cache: RegoCache

    /** Gives the time of each query, for example for `time.now_ns`. The engine reads it one time when the query starts. */
    val clock: InstantSource

    /** The zone of `"Local"` in the `time.*` builtins. */
    val localZone: ZoneId

    /** The value of `opa.runtime`. */
    val runtime: Value

    /** The limits of each evaluation, unless a query gets its own budget (see [Budget]). */
    val budget: Budget

    /**
     * Parses and compiles [modules] with the [parser] and the [compiler], or gets the compiled policy from the [cache].
     * The key of the policy holds a SHA-256 hash of the name and the text of each module, in the order of [modules]. It
     * also holds the [parser] and the [compiler]: two `Rego`s share a policy only if their parsers are equal and their
     * compilers are equal (see [PolicyKey]).
     */
    fun compile(modules: Map<RegoFileName, RegoFile>): Policy

    /** Compiles one module [source] with the name [fileName], using the [cache]. */
    fun compile(fileName: String, source: String): Policy = compile(mapOf(RegoFileName(fileName) to RegoFile(source)))

    /** Compiles the `.rego` files at [paths] (each a file or directory), using the [cache]. */
    fun compileFiles(vararg paths: Path): Policy = compile(*paths)

    /** Compiles parsed [modules] with the [compiler], without the [cache]. */
    fun compileModules(modules: List<Module>): Policy

    /** Evaluates a constant term, for example an `input_term`. */
    fun evalTerm(source: String): Value? = compileModules(emptyList()).eval(source)

    /**
     * A compiled policy of [rego]. Run queries against it with [query], [eval] or [prepare]. All the queries share the rule
     * indexes of the [cached] policy. Each evaluation is a use of the [cached] policy (see [CachedPolicy.used]).
     */
    class Policy(val rego: Rego, val cached: CachedPolicy) {
        val compiled: CompiledPolicy get() = cached.compiled

        /**
         * Runs [query]. Returns one map of variable bindings for each solution.
         * As in OPA's `rego` package, a query with one expression and no iteration has a solution if the value of the
         * expression is `false`: `1 == 2` gives one solution with no bindings. Use [eval] to get the value.
         * If [strictBuiltinErrors] is true, an error in a builtin stops the query. If it is false, the call is undefined.
         * The [tracer] gets each step of the evaluation. See [Tracer].
         */
        @JvmOverloads
        fun query(
            query: String,
            input: Value? = null,
            data: Value = Obj.EMPTY,
            strictBuiltinErrors: Boolean = false,
            tracer: Tracer? = null,
        ): List<Map<String, Value>> = prepare(query).eval(input, data, strictBuiltinErrors, tracer)

        /**
         * Returns true if [query] allows: it has exactly one solution, with no bindings, and the value of its single
         * expression is `true`. Each other result is false: no solution, `false`, another value, more than one
         * solution, or bindings. This is `ResultSet.Allowed()` of OPA's `rego` package. Use it for a decision such as
         * `data.authz.allow`. Do not count the solutions of [query] for a decision, because `false` gives a solution.
         */
        @JvmOverloads
        fun allowed(query: String, input: Value? = null, data: Value = Obj.EMPTY): Boolean = prepare(query).allowed(input, data)

        /** Evaluates [query] and returns the value of its single expression. If the value is undefined, returns null. */
        @JvmOverloads
        fun eval(query: String, input: Value? = null, data: Value = Obj.EMPTY): Value? =
            query("__result__ = ($query)", input, data).firstOrNull()?.get("__result__")

        /**
         * Evaluates [query] partially, as `opa eval --partial` does: the documents at the [unknowns] (refs such as
         * `input.document`) are unknown. The result has the conditions on the unknown documents that make the query
         * true: the residual queries, and the support modules that they refer to. See [PartialResult]. The [options]
         * control the inlining of rules and the calls of nondeterministic builtins.
         */
        @JvmOverloads
        fun partial(
            query: String,
            input: Value? = null,
            data: Value = Obj.EMPTY,
            unknowns: List<String> = listOf("input"),
            options: PartialOptions = PartialOptions(),
        ): PartialResult {
            val compiledQuery = rego.compiler.compilePartialQuery(rego.parser.parseQuery(query), compiled)
            val context = BuiltinContext(rego.builtins, rego.clock.instant(), rego.localZone, rego.runtime, ImpureCalls.LIVE, PrintHook.NONE, BudgetMeter(rego.budget))
            return PartialEvaluator(compiled, rego.builtins, context, strict = false, rego.compiler).partial(
                compiledQuery, input, data, unknowns.map(::ref), options.disableInlining.map(::ref), options.shallowInlining, options.nondeterministicBuiltins,
            )
        }

        /** The ref of the text [ref], for example `input.document`. A var, for example `input`, is a ref with no path. */
        private fun ref(ref: String): Ref = when (val t = (rego.parser.parseQuery(ref).single().kind as TermExpr).term) {
            is Ref -> t
            is Var -> Ref(t, emptyList())
            else -> throw RegoException(RegoException.TYPE, "unknown must be a ref: $ref", null)
        }

        /** Parses and compiles [query] one time, for repeated evaluation. This is like `PrepareForEval` in OPA. */
        fun prepare(query: String): Prepared = Prepared(rego.compiler.compileQuery(rego.parser.parseQuery(query), compiled))

        inner class Prepared @Rego4kVolatile constructor(private val query: CompiledQuery) {
            /** Evaluates the query. See [Policy.query]. */
            @JvmOverloads
            fun eval(
                input: Value? = null,
                data: Value = Obj.EMPTY,
                strictBuiltinErrors: Boolean = false,
                tracer: Tracer? = null
            ): List<Map<String, Value>> =
                result(input, data, strictBuiltinErrors, tracer = tracer).solutions

            /** Evaluates the query, and returns true if it allows. See [Policy.allowed]. */
            @JvmOverloads
            fun allowed(input: Value? = null, data: Value = Obj.EMPTY): Boolean = result(input, data).let { result ->
                result.solutions.singleOrNull()?.isEmpty() == true && result.expressions.singleOrNull()?.singleOrNull() == Bool.TRUE
            }

            /**
             * Evaluates the query with documents that the policy reads one part at a time, and records the reads. The
             * [input] gives each part of the input. A source of [mounts] gives a document at a path of `data`, for
             * example `listOf("external", "users")`, next to the base [data]. No rule and no other data can be at that path.
             *
             * [evaluate] gets the lazy input and data. By default it calls [result]. Give your own to set a time, a budget or
             * a tracer. If a source fails, the query throws the error `source_error` (see [Source]).
             *
             * ```
             * val recorded = policy.prepare("data.authz.allow").recorded(input = requests, mounts = mapOf(listOf("users") to directory))
             * audit.write(recorded.reads.compact())
             * ```
             */
            @JvmOverloads
            fun recorded(
                input: Source? = null,
                data: Value = Obj.EMPTY,
                mounts: Map<List<String>, Source> = emptyMap(),
                evaluate: (Value?, Value) -> QueryResult = { lazyInput, lazyData -> result(lazyInput, lazyData) },
            ): Recorded = recorded(compiled, input, data, mounts, evaluate)

            /** Starts a fluent query configuration for [result], for callers that do not use Kotlin named arguments. */
            fun query(): Query = Query()

            /** Fluent configuration for one [result] evaluation. */
            inner class Query {
                private var input: Value? = null
                private var data: Value = Obj.EMPTY
                private var strictBuiltinErrors: Boolean = false
                private var timestamp: Instant? = null
                private var localZone: ZoneId? = null
                private var runtime: Value? = null
                private var tracer: Tracer? = null
                private var impureCalls: ImpureCalls = ImpureCalls.LIVE
                private var printHook: PrintHook = PrintHook.NONE
                private var budget: Budget? = null

                fun input(input: Value?) = apply { this.input = input }
                fun data(data: Value) = apply { this.data = data }
                fun strictBuiltinErrors(strict: Boolean) = apply { this.strictBuiltinErrors = strict }
                fun timestamp(timestamp: Instant) = apply { this.timestamp = timestamp }
                fun localZone(localZone: ZoneId) = apply { this.localZone = localZone }
                fun runtime(runtime: Value) = apply { this.runtime = runtime }
                fun tracer(tracer: Tracer?) = apply { this.tracer = tracer }
                fun impureCalls(impureCalls: ImpureCalls) = apply { this.impureCalls = impureCalls }
                fun printHook(printHook: PrintHook) = apply { this.printHook = printHook }
                fun budget(budget: Budget) = apply { this.budget = budget }

                fun execute(): QueryResult = result(
                    input = input,
                    data = data,
                    strictBuiltinErrors = strictBuiltinErrors,
                    timestamp = timestamp ?: rego.clock.instant(),
                    localZone = localZone ?: rego.localZone,
                    runtime = runtime ?: rego.runtime,
                    tracer = tracer,
                    impureCalls = impureCalls,
                    printHook = printHook,
                    budget = budget ?: rego.budget,
                )
            }

            /**
             * Evaluates the query at [timestamp], with the [localZone] and the [runtime], and returns the solutions with
             * the facts that a reader needs to reproduce them: the provided values that the query read, and whether the
             * query called an impure builtin. To reproduce a result, evaluate the query again with the same input, data
             * and provided values. The [tracer] gets each step of the evaluation. [impureCalls] makes each call of an
             * impure builtin (see [ImpureCalls]), for example from a record of the calls of an earlier evaluation.
             * [printHook] gets the output of each call of `print` (see [PrintHook]). If the evaluation uses more than
             * its [budget], it stops with the error `eval_cancel_error` (see [Budget]).
             */
            @JvmOverloads
            fun result(
                input: Value? = null,
                data: Value = Obj.EMPTY,
                strictBuiltinErrors: Boolean = false,
                timestamp: Instant = rego.clock.instant(),
                localZone: ZoneId = rego.localZone,
                runtime: Value = rego.runtime,
                tracer: Tracer? = null,
                impureCalls: ImpureCalls = ImpureCalls.LIVE,
                printHook: PrintHook = PrintHook.NONE,
                budget: Budget = rego.budget,
            ): QueryResult {
                cached.used()
                val context = BuiltinContext(rego.builtins, timestamp, localZone, runtime, impureCalls, printHook, BudgetMeter(budget))
                return rego.evaluator.query(compiled, cached.ruleIndexes, query, input, data, context, strictBuiltinErrors, tracer)
            }
        }
    }

    /** Fluent builder for [Rego] for callers that do not use Kotlin named arguments. */
    class Builder(private val builtins: Builtins = Builtins.NONE) {
        private var parser: Parser? = null
        private var compiler: Compiler? = null
        private var evaluator: Evaluator = Evaluator()
        private var cache: RegoCache = RegoCache.NONE
        private var clock: InstantSource = InstantSource.system()
        private var localZone: ZoneId = ZoneId.systemDefault()
        private var runtime: Value = Obj.EMPTY
        private var budget: Budget = Budget.UNLIMITED
        private var pure: Boolean = false

        fun parser(parser: Parser) = apply { this.parser = parser }
        fun compiler(compiler: Compiler) = apply { this.compiler = compiler }
        fun evaluator(evaluator: Evaluator) = apply { this.evaluator = evaluator }
        fun cache(cache: RegoCache) = apply { this.cache = cache }
        fun clock(clock: InstantSource) = apply { this.clock = clock }
        fun localZone(localZone: ZoneId) = apply { this.localZone = localZone }
        fun runtime(runtime: Value) = apply { this.runtime = runtime }
        fun budget(budget: Budget) = apply { this.budget = budget }
        fun pure(pure: Boolean) = apply { this.pure = pure }

        fun build(): Rego = invoke(
            builtins = builtins,
            parser = parser ?: Parser(builtins),
            compiler = compiler ?: Compiler((builtins + metadataBuiltins).types, builtins.generative),
            evaluator = evaluator,
            cache = cache,
            clock = clock,
            localZone = localZone,
            runtime = runtime,
            budget = budget,
            pure = pure,
        )
    }

    companion object {
        /** Starts a fluent [Builder] for a [Rego] with [builtins]. */
        @JvmStatic
        @JvmOverloads
        fun builder(builtins: Builtins = Builtins.NONE): Builder = Builder(builtins)

        /**
         * The engine of rego4k ([RegoEngine]), with its parts:
         * - [builtins]: the builtins. The engine adds `rego.metadata.chain` and `rego.metadata.rule`. In a rule, the
         *   compiler replaces their calls with the metadata of the rule. In a query, a call gives an error, as in OPA.
         * - [parser]: by default, it reads each `# METADATA` block with the `yaml.unmarshal` builtin of [builtins]. With
         *   `Parser(metadataBlocks = MetadataBlocks.COMMENTS)`, the blocks stay comments and the engine needs no YAML.
         * - [compiler]: by default, it knows the types of the [builtins] and of `rego.metadata.*`.
         * - [evaluator]: the evaluator of rego4k.
         * - [cache]: by default, [RegoCache.NONE], and each compile is new. See [RegoCache].
         * - [clock], [localZone] and [runtime]: the values of the provided builtins (see [Builtin.Provided]). A test can
         *   fix each value. By default, they are the system clock, the zone of the JVM and an empty object. The time zone
         *   data comes from the JVM (see `ZoneData`), so a `Rego` cannot replace it.
         * - [budget]: the limits of each evaluation: a time and a number of steps. By default, [Budget.UNLIMITED].
         * - [pure]: if it is true, the engine rejects each impure builtin (see [Builtin.Impure]). Then the result of each
         *   query depends only on the policy, the input, the data and the provided values that it read.
         *
         * ```
         * val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib, clock = InstantSource.fixed(Instant.parse("2026-01-01T00:00:00Z")))
         * val cached = Rego(Builtins.Pure.stdlib(Re2Engine), cache = RegoCache(maxBytes = 64L * 1024 * 1024, maxEntries = 100))
         * val limited = Rego(Builtins.Pure.stdlib(Re2Engine), budget = Budget(time = 2.seconds, steps = 1_000_000))
         * ```
         */
        @JvmStatic
        @JvmOverloads
        @JvmName("create")
        operator fun invoke(
            builtins: Builtins = Builtins.NONE,
            parser: Parser = Parser(builtins),
            compiler: Compiler = Compiler((builtins + metadataBuiltins).types, builtins.generative),
            evaluator: Evaluator = Evaluator(),
            cache: RegoCache = RegoCache.NONE,
            clock: InstantSource = InstantSource.system(),
            localZone: ZoneId = ZoneId.systemDefault(),
            runtime: Value = Obj.EMPTY,
            budget: Budget = Budget.UNLIMITED,
            pure: Boolean = false,
        ): Rego = RegoEngine(builtins + metadataBuiltins, parser, compiler, evaluator, cache, clock, localZone, runtime, budget, pure)
    }
}

/**
 * The engine of rego4k: a [Rego] with the parts that it gets (see [Rego.Companion.invoke]). If [pure] is true, it
 * rejects each impure builtin.
 */
class RegoEngine(
    override val builtins: Builtins,
    override val parser: Parser,
    override val compiler: Compiler,
    override val evaluator: Evaluator,
    override val cache: RegoCache,
    override val clock: InstantSource,
    override val localZone: ZoneId,
    override val runtime: Value,
    override val budget: Budget,
    pure: Boolean,
) : Rego {
    init {
        val impure = builtins.impure
        require(!pure || impure.isEmpty()) { "a pure Rego cannot have impure builtins: ${impure.sorted().joinToString(", ")}" }
    }

    override fun compile(modules: Map<RegoFileName, RegoFile>): Rego.Policy {
        val cached = cache.policy({ key(modules) }) { compiler.compile(modules.map { (name, file) -> parser.parseModule(file.source, name.value) }) }
        return Rego.Policy(this, cached)
    }

    /** The key of [modules] in the [cache]: the SHA-256 hash of the modules, with the [parser] and the [compiler]. */
    private fun key(modules: Map<RegoFileName, RegoFile>): PolicyKey {
        val hash = CanonicalForm().run {
            size(modules.size)
            for ((name, file) in modules) {
                text(name.value)
                text(file.source)
            }
            sha256()
        }
        return PolicyKey(hash, parser, compiler)
    }

    override fun compileModules(modules: List<Module>): Rego.Policy = Rego.Policy(this, CachedPolicy(compiler.compile(modules)))
}

/**
 * `rego.metadata.chain` and `rego.metadata.rule`. In a rule, the compiler replaces a call of `rego.metadata.*` with the
 * metadata of the rule. Thus these two builtins run only in a query, where they give an error, as in OPA.
 * `Rego` adds them to its builtins. If you make a `Compiler` yourself, give it their types, so that a rule can call them.
 */
val metadataBuiltins = Builtins.of(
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

private fun outsideRule(name: String): Nothing =
    throw BuiltinException("the $name function must only be called within the scope of a rule")
