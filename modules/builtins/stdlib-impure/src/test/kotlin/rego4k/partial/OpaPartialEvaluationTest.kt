package rego4k.partial

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import rego4k.OPA_TESTS
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.errors.RegoException
import rego4k.loadCases
import rego4k.toValue
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import rego4k.yaml.yaml
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import rego4k.re2.Re2Engine
import rego4k.full.stdlib

/**
 * Compares the partial evaluation of rego4k with OPA's (`opa eval --partial --format json`). The test needs the opa
 * binary in `OPA_BIN` or in `.bench-tools/opa`. Without it, the test does not run.
 * - [policies]: each policy in `policies/`. A policy `name.rego` has its query in the comment `# query: ...` and its
 *   unknowns in the comment `# unknowns: ...` (separated by spaces, by default `input`). It can have an input in the
 *   comment `# input: ...` and base data in the comment `# data: ...` (JSON). The comment `# options: ...` holds the
 *   options of `opa eval` for the inlining (see [options]).
 * - [conformance]: each case of OPA's conformance suite, with `input` unknown.
 * - [shallowConformance]: each case of OPA's conformance suite, with `input` unknown and `--shallow-inlining`.
 *
 * The file `differences.txt` lists the cases whose result is different from OPA's. The test fails if a case that is
 * not in the list is different, and if a case in the list is the same. The comparison renames the vars that the two
 * evaluators make (see [normalised]). Set the environment variable `PARTIAL_OUT` to a directory to keep the two
 * results of each case as `<id>.opa` and `<id>.rego4k`.
 */
class OpaPartialEvaluationTest {
    private val opa = File(System.getenv("OPA_BIN") ?: "../../../.bench-tools/opa")
    private val rego = Rego(Builtins.stdlib(Re2Engine))
    private val known = File(DIFFERENCES).readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.substringBefore(" ") }.toSet()

    /**
     * A case of the comparison: the [modules] by their file names, the [query], the [input], the [data], the [unknowns]
     * and the [flags] of `opa eval` for the inlining.
     */
    private class Case(
        val id: String,
        val modules: Map<String, String>,
        val query: String,
        val input: Value?,
        val data: Value,
        val unknowns: List<String>,
        val flags: List<String> = emptyList(),
    )

    @TestFactory
    fun policies(): List<DynamicTest> {
        assumeTrue(opa.canExecute(), "no opa binary")
        val cases = File(POLICIES).listFiles { f -> f.extension == "rego" }!!.sorted().map { file ->
            val text = file.readText()
            fun comment(name: String) = Regex("^# $name: (.*)$", RegexOption.MULTILINE).find(text)?.groupValues?.get(1)
            Case(
                file.name, mapOf(file.name to text), comment("query")!!, comment("input")?.let(JsonReader::parse),
                comment("data")?.let(JsonReader::parse) ?: Obj.EMPTY, comment("unknowns")?.split(" ") ?: listOf("input"),
                comment("options")?.split(" ").orEmpty(),
            )
        }
        return compare(cases)
    }

    /** Each case of OPA's suite without an input term and without an expected error, with `input` unknown. */
    @TestFactory
    fun conformance(): List<DynamicTest> = compare(conformanceCases(emptyList()))

    /** Each case of [conformance], with `--shallow-inlining`. The id of a case starts with `shallow:`. */
    @TestFactory
    fun shallowConformance(): List<DynamicTest> = compare(conformanceCases(listOf("--shallow-inlining")))

    @Suppress("UNCHECKED_CAST")
    private fun conformanceCases(flags: List<String>): List<Case> {
        assumeTrue(opa.canExecute(), "no opa binary")
        return OPA_TESTS.walkTopDown().filter { it.name.endsWith(".yaml") }.sortedBy { it.path }.flatMap(::loadCases)
            .filter { it["input_term"] == null && it["want_error_code"] == null && it["want_error"] == null }
            .map { c ->
                val modules = ((c["modules"] as List<String>?) ?: emptyList()).mapIndexed { i, m -> "test-$i.rego" to m }.toMap()
                val id = c["__id"] as String
                Case(if (flags.isEmpty()) id else "shallow:$id", modules, c["query"] as String, null, c["data"]?.let(::toValue) ?: Obj.EMPTY, listOf("input"), flags)
            }.toList()
    }

    /** A test for each of the [cases]. The cases run in parallel. */
    private fun compare(cases: List<Case>): List<DynamicTest> {
        val pool = Executors.newFixedThreadPool(8)
        val results = cases.map { c -> c to pool.submit<Pair<String, String>> { opaResult(c) to rego4kResult(c) } }
        pool.shutdown()
        return results.map { (case, result) ->
            DynamicTest.dynamicTest(case.id) {
                val (expected, actual) = result.get(120, TimeUnit.SECONDS)
                System.getenv("PARTIAL_OUT")?.let { out ->
                    val name = case.id.replace("/", "__")
                    File(out).mkdirs()
                    File(out, "$name.opa").writeText(expected + "\n")
                    File(out, "$name.rego4k").writeText(actual + "\n")
                }
                if (case.id in known) assertNotEquals(expected, actual) { "the result is the same as OPA's: remove ${case.id} from $DIFFERENCES" }
                else assertEquals(expected, actual)
            }
        }
    }

    /** The result of rego4k: the normalised queries and support modules, or the code of the error. */
    private fun rego4kResult(case: Case): String = try {
        val policy = rego.compile(case.modules.map { (name, text) -> RegoFileName(name) to RegoFile(text) }.toMap())
        val result = policy.partial(case.query, case.input, case.data, case.unknowns, options(case.flags))
        normalised(case.query, Arr(result.queriesJson()), Arr(result.supportJson()))
    } catch (e: RegoException) {
        "error: ${e.errors.firstOrNull()?.code ?: e.code}"
    } catch (e: Exception) {
        "exception: $e"
    }

    /** The result of OPA: the normalised queries and support modules, or the code of the error. */
    private fun opaResult(case: Case): String {
        val dir = Files.createTempDirectory("partial").toFile()
        try {
            case.modules.forEach { (name, text) -> File(dir, name).writeText(text) }
            File(dir, "data.json").writeText(JsonWriter.write(case.data).toString())
            case.input?.let { File(dir, "input.json").writeText(JsonWriter.write(it).toString()) }
            val command = listOf(opa.absolutePath, "eval", "--partial", "--format", "json", "--stdin") +
                case.flags + case.unknowns.flatMap { listOf("-u", it) } + case.modules.keys.flatMap { listOf("-d", it) } + listOf("-d", "data.json") +
                (if (case.input != null) listOf("-i", "input.json") else emptyList())
            val process = ProcessBuilder(command).directory(dir).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            process.outputStream.use { it.write(case.query.toByteArray()) }
            val text = process.inputStream.bufferedReader().readText()
            check(process.waitFor(60, TimeUnit.SECONDS)) { "opa eval did not end" }
            val output = JsonReader.parse(text) as Obj
            (output["errors"] as Arr?)?.let { return "error: ${((it.items.first() as Obj)["code"] as Str).value}" }
            val partial = output["partial"] as Obj?
            return normalised(case.query, partial?.get("queries") as Arr? ?: Arr.EMPTY, partial?.get("modules") as Arr? ?: Arr.EMPTY)
        } finally {
            dir.deleteRecursively()
        }
    }

    companion object {
        /**
         * The options of rego4k for the [flags] of `opa eval`: `--disable-inlining <ref>` (more than one time),
         * `--shallow-inlining` and `--nondeterminstic-builtins`.
         */
        private fun options(flags: List<String>): PartialOptions {
            val disabled = flags.zipWithNext().filter { it.first == "--disable-inlining" }.map { it.second }
            return PartialOptions(disabled, "--shallow-inlining" in flags, "--nondeterminstic-builtins" in flags)
        }

        /** The policies and their queries. Gradle runs the tests in the directory of the module. */
        private const val POLICIES = "src/test/kotlin/rego4k/partial/policies"

        /** The cases whose result is different from OPA's, with the reasons. */
        private const val DIFFERENCES = "src/test/kotlin/rego4k/partial/differences.txt"

        /** The vars that the evaluators make: OPA's locals, wildcards, and the vars with the number of a query. */
        private val GENERATED = Regex("""^(__local.*|\$.*|.*\d)$""")

        private val NOT_RULE = Regex("""^__not\d+_\d+_\d+__$""")

        /**
         * The [queries] and the support [modules] as text, with the generated vars renamed in the order of their first
         * use in each query and in each rule, and the support rules of negations renamed in the order of their first
         * use. A var of the [query] keeps its name. The rules of a module are in the order of their texts.
         */
        fun normalised(query: String, queries: Arr, modules: Arr): String {
            val keep = Regex("[A-Za-z_][A-Za-z0-9_]*").findAll(query).map { it.value }.toSet()
            val notRules = HashMap<String, String>()
            fun rename(v: Value, vars: HashMap<String, String>): Value = when (v) {
                is Str -> if (NOT_RULE.matches(v.value)) Str(notRules.getOrPut(v.value) { "__not${notRules.size}__" }) else v
                is Obj -> {
                    val type = (v["type"] as? Str)?.value
                    val value = v["value"]
                    when {
                        type == "var" && value is Str && value.value !in keep && GENERATED.matches(value.value) ->
                            v.with(Str("value"), Str(vars.getOrPut(value.value) { "v${vars.size}" }))
                        (type == "call") && value is Arr -> v.with(Str("value"), Arr(listOf(value.items.first()) + value.items.drop(1).map { rename(it, vars) }))
                        else -> Obj(v.entries.map { (k, x) ->
                            k to if (k == Str("terms") && x is Arr) Arr(listOf(x.items.first()) + x.items.drop(1).map { rename(it, vars) }) else rename(x, vars)
                        })
                    }
                }
                is Arr -> Arr(v.items.map { rename(it, vars) })
                else -> v
            }
            val q = queries.items.map { JsonWriter.write(rename(it, HashMap())).toString() }
            val m = modules.items.map { module ->
                val rules = ((module as Obj)["rules"] as Arr).items.map { JsonWriter.write(rename(it, HashMap())).toString() }.sorted()
                JsonWriter.write(module["package"]!!).toString() + "\n  " + rules.joinToString("\n  ")
            }.sorted()
            return (q.map { "query: $it" } + m.map { "module: $it" }).joinToString("\n")
        }
    }
}
