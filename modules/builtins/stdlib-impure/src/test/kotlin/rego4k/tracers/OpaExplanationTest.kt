package rego4k.tracers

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
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.explanations.Explanation
import rego4k.impure.impure
import rego4k.loadCases
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.toValue
import rego4k.values.Obj
import rego4k.values.Value
import rego4k.yaml.yaml
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Compares the explanations of rego4k with the explanations of OPA (`opa eval --explain <form> --format pretty`). The
 * test needs the opa binary in `OPA_BIN` or in `.bench-tools/opa`. Without it, the test does not run.
 * - [policies]: each policy in `explanations/`, with the forms `full`, `notes` and `fails`. A policy `name.rego` has its
 *   query in the comment `# query: ...`. It can have an input in the comment `# input: ...` and base data in the
 *   comment `# data: ...` (JSON).
 * - [conformance]: each case of OPA's conformance suite, with the form `full`. The file `explanations/differences.txt`
 *   lists the cases whose explanation is different, with the reasons. The test fails if a case that is not in the
 *   list is different, and if a case in the list is the same. Then remove the case from the list.
 *
 * The comparison changes the names of the vars that a compiler makes (see [normalised]), because the two compilers
 * give them other numbers. To keep the two explanations of each policy, set the environment variable
 * `EXPLANATIONS_OUT` to a directory. Then compare the files `<policy>.<form>.opa` and `<policy>.<form>.rego4k` with `diff`.
 */
class OpaExplanationTest {
    private val opa = File(System.getenv("OPA_BIN") ?: "../../../.bench-tools/opa")
    private val rego = Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml)

    /** A query of the comparison: the [modules] in the directory [dir] by their file names, the [query], the [input] and the [data]. */
    private class Case(val dir: File, val modules: Map<String, String>, val query: String, val input: Value?, val data: Value)

    @TestFactory
    fun policies(): List<DynamicTest> {
        assumeTrue(opa.canExecute(), "no opa binary")
        return File(POLICIES).listFiles { f -> f.extension == "rego" }!!.sorted().flatMap { file ->
            val text = file.readText()
            fun comment(name: String) = Regex("^# $name: (.*)$", RegexOption.MULTILINE).find(text)?.groupValues?.get(1)
            val case = Case(
                file.parentFile, mapOf(file.name to text), comment("query")!!,
                comment("input")?.let(JsonReader::parse), comment("data")?.let(JsonReader::parse) ?: Obj.EMPTY,
            )
            COMPARED.map { explanation ->
                DynamicTest.dynamicTest("${file.name} ${explanation.text}") {
                    val expected = normalised(opaExplanation(case, explanation))
                    val actual = normalised(explanation.lines(trace(case)))
                    System.getenv("EXPLANATIONS_OUT")?.let { out ->
                        File(out).mkdirs()
                        File(out, "${file.name}.${explanation.text}.opa").writeText(expected + "\n")
                        File(out, "${file.name}.${explanation.text}.rego4k").writeText(actual + "\n")
                    }
                    assertEquals(expected, actual)
                }
            }
        }
    }

    /**
     * The `full` explanation of each case of OPA's suite. A case with an input term has no JSON input for `opa eval`,
     * and a case that expects an error is not in the comparison: `opa eval` evaluates the query a second time after an
     * error, and its explanation has the steps of both evaluations. The cases run in parallel.
     */
    @TestFactory
    fun conformance(): List<DynamicTest> {
        assumeTrue(opa.canExecute(), "no opa binary")
        val known = File(DIFFERENCES).readLines().filter { it.isNotBlank() && !it.startsWith("#") }.toSet()
        val cases = OPA_TESTS.walkTopDown().filter { it.name.endsWith(".yaml") }.sortedBy { it.path }.flatMap(::loadCases)
            .filter { it["input_term"] == null && it["want_error_code"] == null && it["want_error"] == null }.toList()
        val pool = Executors.newFixedThreadPool(8)
        val explanations = cases.map { c -> c["__id"] as String to pool.submit<Pair<String, String>> { compared(c) } }
        pool.shutdown()
        return explanations.map { (id, explanation) ->
            DynamicTest.dynamicTest(id) {
                val (expected, actual) = explanation.get(120, TimeUnit.SECONDS)
                if (id in known) assertNotEquals(expected, actual) { "the explanation is the same as OPA's: remove $id from $DIFFERENCES" }
                else assertEquals(expected, actual)
            }
        }
    }

    /** The `full` explanations of OPA and of rego4k for the case [c] of OPA's suite, normalised. */
    @Suppress("UNCHECKED_CAST")
    private fun compared(c: Map<String, Any?>): Pair<String, String> {
        val dir = Files.createTempDirectory("explanation").toFile()
        try {
            val modules = ((c["modules"] as List<String>?) ?: emptyList()).mapIndexed { i, m -> "test-$i.rego" to m }.toMap()
            modules.forEach { (name, text) -> File(dir, name).writeText(text) }
            val input = if (c.containsKey("input")) toValue(c["input"]) else null
            val case = Case(dir, modules, c["query"] as String, input, c["data"]?.let(::toValue) ?: Obj.EMPTY)
            return normalised(opaExplanation(case, Explanation.FULL)) to normalised(Explanation.FULL.lines(trace(case)))
        } finally {
            dir.deleteRecursively()
        }
    }

    /** The events of the trace of rego4k. An error ends the trace. */
    private fun trace(case: Case): List<TraceEvent> {
        val events = ArrayList<TraceEvent>()
        val policy = rego.compile(case.modules.map { (name, text) -> RegoFileName(name) to RegoFile(text) }.toMap())
        try {
            policy.query(case.query, case.input, case.data, tracer = events::add)
        } catch (_: Exception) {
            // The trace ends with the error.
        }
        return events
    }

    /** The lines of the [explanation] of OPA, without the result after them. */
    private fun opaExplanation(case: Case, explanation: Explanation): List<String> {
        val data = jsonFile(case.data)
        val input = case.input?.let(::jsonFile)
        try {
            val command = listOf(opa.absolutePath, "eval", "--explain", explanation.text, "--format", "pretty") +
                case.modules.keys.flatMap { listOf("-d", it) } + listOf("-d", data.absolutePath) +
                (input?.let { listOf("-i", it.absolutePath) } ?: emptyList()) + case.query
            val process = ProcessBuilder(command).directory(case.dir).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            val text = process.inputStream.bufferedReader().readText()
            check(process.waitFor(60, TimeUnit.SECONDS)) { "opa eval did not end" }
            return text.lines().takeWhile { TRACE_LINE.containsMatchIn(it) }
        } finally {
            data.delete()
            input?.delete()
        }
    }

    /** A temporary file with the JSON of [value]. */
    private fun jsonFile(value: Value) = File.createTempFile("document", ".json").apply { writeText(JsonWriter.write(value).toString()) }

    companion object {
        /**
         * The explanations that the test compares. The `debug` explanation of OPA has a `Unify` event for each step of
         * OPA's unification, and rego4k gives only some of them (see "Divergences from OPA" in `README.md`).
         */
        private val COMPARED = listOf(Explanation.FULL, Explanation.NOTES, Explanation.FAILS)

        /** The policies and their queries. Gradle runs the tests in the directory of the module. */
        private const val POLICIES = "src/test/kotlin/rego4k/tracers/explanations"

        /** The cases of OPA's suite whose explanation is different from OPA's, with the reasons. */
        private const val DIFFERENCES = "$POLICIES/differences.txt"

        /** The start of a line of an explanation: a location, or the spaces of an event with no location. */
        private val TRACE_LINE = Regex("""^(query:\d+ |\S+\.rego:\d+ | )""")

        private val LOCAL = Regex("""(__localq?)\d+__""")

        /**
         * The [lines] as one text, with the vars that a compiler made renamed in the order of their first use:
         * `__local0__`, `__localq1__` and so on. OPA and rego4k give these vars other numbers.
         */
        private fun normalised(lines: List<String>): String {
            val names = HashMap<String, String>()
            return lines.joinToString("\n") { line -> LOCAL.replace(line) { names.getOrPut(it.value) { "${it.groupValues[1]}${names.size}__" } } }
        }
    }
}
