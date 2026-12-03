package rego4k.tracers

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.encodings.JsonReader
import rego4k.errors.RegoException
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.explanations.Explanation
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.values.Obj
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Compares the explanation of rego4k with the explanation of OPA (`opa eval --explain full --format pretty`) for each
 * policy in `explanations/`. A policy `name.rego` has its query in the comment `# query: ...`. It can have an input in
 * the comment `# input: ...` and base data in the comment `# data: ...` (JSON). The test needs the opa binary in `OPA_BIN` or in `.bench-tools/opa`. Without it,
 * the test does not run.
 *
 * The comparison changes the names of the vars that a compiler makes (see [normalised]), because the two compilers
 * give them other numbers. To keep the two explanations of each case, set the environment variable `EXPLANATIONS_OUT`
 * to a directory. Then compare the files `<case>.<explanation>.opa` and `<case>.<explanation>.rego4k` with `diff`.
 */
class OpaExplanationTest {
    private val opa = File(System.getenv("OPA_BIN") ?: "../../../.bench-tools/opa")
    private val rego = Rego(Builtins.stdlib + Builtins.provided + Builtins.impure)

    @TestFactory
    fun explanations(): List<DynamicTest> {
        assumeTrue(opa.canExecute(), "no opa binary")
        return File(POLICIES).listFiles { f -> f.extension == "rego" }!!.sorted().flatMap { file ->
            COMPARED.map { explanation ->
                DynamicTest.dynamicTest("${file.name} ${explanation.text}") {
                    val expected = normalised(opaExplanation(file, explanation))
                    val actual = normalised(explanation.lines(trace(file)))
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

    /** The events of the trace of rego4k. An error ends the trace. */
    private fun trace(file: File): List<TraceEvent> {
        val events = ArrayList<TraceEvent>()
        val policy = rego.compile(mapOf(RegoFileName(file.name) to RegoFile(file.readText())))
        try {
            val data = comment(file, "data")?.let(JsonReader::parse) ?: Obj.EMPTY
            policy.query(comment(file, "query")!!, comment(file, "input")?.let(JsonReader::parse), data, tracer = events::add)
        } catch (_: RegoException) {
            // The trace ends with the error.
        }
        return events
    }

    /** The lines of the [explanation] of OPA, without the result after them. */
    private fun opaExplanation(file: File, explanation: Explanation): List<String> {
        val input = comment(file, "input")?.let(::jsonFile)
        val data = comment(file, "data")?.let(::jsonFile)
        val command = listOf(opa.absolutePath, "eval", "--explain", explanation.text, "--format", "pretty", "-d", file.name) +
            (data?.let { listOf("-d", it.absolutePath) } ?: emptyList()) +
            (input?.let { listOf("-i", it.absolutePath) } ?: emptyList()) + comment(file, "query")!!
        val process = ProcessBuilder(command).directory(file.parentFile).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val text = process.inputStream.bufferedReader().readText()
        check(process.waitFor(30, TimeUnit.SECONDS)) { "opa eval did not end" }
        return text.lines().takeWhile { TRACE_LINE.containsMatchIn(it) }
    }

    /** A temporary file with the JSON [text]. */
    private fun jsonFile(text: String) = File.createTempFile("document", ".json").apply { writeText(text); deleteOnExit() }

    private fun comment(file: File, name: String) = Regex("^# $name: (.*)$", RegexOption.MULTILINE).find(file.readText())?.groupValues?.get(1)

    companion object {
        /**
         * The explanations that the test compares. The `debug` explanation of OPA has a `Unify` event for each step of
         * OPA's unification, and rego4k gives only some of them (see "Divergences from OPA" in `README.md`).
         */
        private val COMPARED = listOf(Explanation.FULL, Explanation.NOTES, Explanation.FAILS)

        /** The policies and their queries. Gradle runs the tests in the directory of the module. */
        private const val POLICIES = "src/test/kotlin/rego4k/tracers/explanations"

        /** The start of a line of an explanation: a location, or the spaces of an event with no location. */
        private val TRACE_LINE = Regex("""^(query:\d+ |\S+\.rego:\d+ | )""")

        private val LOCAL = Regex("""(__localq?)\d+__""")

        /**
         * The [lines] as one text, with the vars that a compiler made renamed in the order of their first use:
         * `__local0__`, `__localq1__` and so on. OPA and rego4k give these vars other numbers.
         */
        fun normalised(lines: List<String>): String {
            val names = HashMap<String, String>()
            return lines.joinToString("\n") { line -> LOCAL.replace(line) { names.getOrPut(it.value) { "${it.groupValues[1]}${names.size}__" } } }
        }
    }
}
