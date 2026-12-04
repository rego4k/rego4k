package rego4k.opa.embedded

import rego4k.partial.PartialOptions
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.ast.encodings.AstJson
import rego4k.bundles.Bundle
import rego4k.bundles.errors.BundleException
import rego4k.bundles.files.DataFile
import rego4k.bundles.files.DataFileName
import rego4k.bundles.files.Manifest
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.errors.RegoException
import rego4k.evaluator.QueryResult
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.Tracer
import rego4k.formatter.FormatException
import rego4k.formatter.Formatter
import rego4k.opa.OpaException
import rego4k.opa.Toolchain
import rego4k.opa.capabilities.DataResponse
import rego4k.opa.capabilities.EvalOptions
import rego4k.opa.capabilities.PartialResponse
import rego4k.opa.capabilities.QueryResponse
import rego4k.testing.TestResult
import rego4k.testing.TestRunner
import rego4k.testing.run
import rego4k.values.Arr
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * The [Toolchain] with rego4k in the process: [rego] compiles and evaluates the policies. Give [rego] the builtins of
 * OPA that the policies need, for example `Builtins.Pure.stdlib(regex) + Builtins.yaml`. A YAML data file and a `# METADATA` block
 * need the `yaml.unmarshal` builtin.
 *
 * The documents of a response are JSON documents, as in OPA's API: a set becomes an array (see [json]). An error of
 * Rego, or an error of a bundle, becomes an [OpaException]. An error of a bundle has no code.
 */
class EmbeddedToolchain(private val rego: Rego) : Toolchain {
    override fun query(bundle: Bundle, query: String, input: Value?, options: EvalOptions): QueryResponse {
        val (result, explanation) = evaluate(bundle, query, input, options)
        return QueryResponse(result.solutions.map { solution -> solution.mapValues { (_, value) -> json(value) } }, explanation)
    }

    /**
     * Evaluates the query `data["authz"]["allow"]` for the path `authz/allow`, as OPA's Data API does. The document is
     * the value of the expression of the query. Thus the explanation shows the query with the var of the value:
     * `data.authz.allow = _`.
     */
    override fun data(bundle: Bundle, path: String, input: Value?, options: EvalOptions): DataResponse {
        val query = "data" + path.split('/').filter { it.isNotEmpty() }.joinToString("") { "[${JsonWriter.write(Str(it))}]" }
        val (result, explanation) = evaluate(bundle, query, input, options)
        return DataResponse(result.expressions.firstOrNull()?.single()?.let(::json), explanation)
    }

    override fun check(bundle: Bundle): List<RegoException> = try {
        opaErrors { bundle.compile(rego) }
        emptyList()
    } catch (e: OpaException) {
        e.errors
    }

    override fun format(name: RegoFileName, module: RegoFile): String = opaErrors { Formatter.format(module.source, name.value) }

    /** OPA's AST JSON of the module. A module that enables `not { }` writes each `not` as a `not` node. */
    override fun parse(name: RegoFileName, module: RegoFile, locations: Boolean): Value = opaErrors {
        val parsed = rego.parser.parseModule(module.source, name.value)
        AstJson(notNodes = parsed.imports.any { it.enablesNotBodies }, locations = locations).module(parsed)
    }

    /**
     * The bundle that `opa build -b .` builds: the same modules, the data in `data.json` with a newline at its end, as
     * Go's `json.Encoder` writes it, and the manifest with the revision `""`, the roots `[""]` and `rego_version` 1, if
     * the manifest does not give them.
     */
    override fun build(bundle: Bundle): Bundle = opaErrors {
        bundle.compile(rego)
        val given = bundle.manifest?.let { JsonReader.parse(it.text) as Obj } ?: Obj.EMPTY
        val manifest = given
            .with(Str("revision"), given["revision"] ?: Str(""))
            .with(Str("roots"), given["roots"] ?: Arr(listOf(Str(""))))
            .with(Str("rego_version"), Num(1))
        Bundle(
            modules = bundle.modules,
            dataFiles = mapOf(DataFileName("data.json") to listOf(DataFile(JsonWriter.write(bundle.data(rego)).append('\n').toString()))),
            manifest = Manifest(JsonWriter.write(manifest).toString()),
        )
    }

    /**
     * The partial evaluation of [query] on the policy and the data of [bundle], with `Rego.Policy.partial`. The queries
     * and the support modules are OPA's AST JSON.
     */
    override fun partial(bundle: Bundle, query: String, input: Value?, unknowns: List<String>, options: PartialOptions): PartialResponse = opaErrors {
        val result = bundle.compile(rego).partial(query, input, bundle.data(rego), unknowns, options)
        PartialResponse(result.queriesJson(), result.supportJson())
    }

    /** Runs the tests of [bundle] with the `TestRunner` of `rego4k-testing-core` and the [rego]. */
    override fun test(bundle: Bundle): List<TestResult> = opaErrors { TestRunner(rego).run(bundle) }

    /** The result of [query], and the lines of the explanation that [options] asks for. */
    private fun evaluate(bundle: Bundle, query: String, input: Value?, options: EvalOptions): Pair<QueryResult, List<String>> = opaErrors {
        val trace = ArrayList<TraceEvent>()
        val tracer = options.explain?.let { Tracer(trace::add) }
        val result = bundle.compile(rego).prepare(query).result(input, bundle.data(rego), options.strictBuiltinErrors, tracer = tracer)
        result to (options.explain?.lines(trace) ?: emptyList())
    }

    /** The [value] as OPA gives it in JSON: a set is an array, and the key of an object is a string. */
    private fun json(value: Value): Value = JsonReader.parse(JsonWriter.write(value).toString())

    /** The result of [block]. An error of Rego or of a bundle becomes an [OpaException]. */
    private fun <T> opaErrors(block: () -> T): T = try {
        block()
    } catch (e: RegoException) {
        throw OpaException(e.report, e.errors, e)
    } catch (e: BundleException) {
        throw OpaException(e.message.orEmpty(), listOf(RegoException("", e.message.orEmpty())), e)
    } catch (e: FormatException) {
        throw OpaException(e.message.orEmpty(), cause = e)
    }
}

/** The [Toolchain] with rego4k in the process. See [EmbeddedToolchain]. */
fun Toolchain.Companion.embedded(rego: Rego): Toolchain = EmbeddedToolchain(rego)
