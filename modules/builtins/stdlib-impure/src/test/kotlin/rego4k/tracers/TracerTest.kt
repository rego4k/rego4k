package rego4k.tracers

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.encodings.JsonReader
import rego4k.errors.RegoException
import rego4k.evaluator.tracers.TraceEvent
import rego4k.stdlib.stdlib
import java.io.File
import rego4k.re2.Re2Engine

/**
 * Compares the trace of each policy in `traces/` with its golden file. A policy `name.rego` has its query in the comment
 * `# query: ...` and can have an input in the comment `# input: ...` (JSON). Its golden file `name.trace` holds the
 * string form of each event, one on each line.
 *
 * To write the golden files again after a change of the trace, set the environment variable `GOLDEN_UPDATE=true`. Then examine
 * the change of each golden file with `git diff`.
 */
class TracerTest {
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine))

    @TestFactory
    fun traces(): List<DynamicTest> = File(TRACES).listFiles { f -> f.extension == "rego" }!!.sorted().map { file ->
        DynamicTest.dynamicTest(file.name) {
            val golden = File(file.parentFile, file.nameWithoutExtension + ".trace")
            val trace = trace(file).joinToString("\n", postfix = "\n")
            if (System.getenv("GOLDEN_UPDATE") == "true") golden.writeText(trace)
            assertEquals(golden.readText(), trace)
        }
    }

    /** The events of the query of the policy [file], with strict builtin errors. An error is the last event. */
    private fun trace(file: File): List<TraceEvent> {
        val source = file.readText()
        fun comment(name: String) = Regex("^# $name: (.*)$", RegexOption.MULTILINE).find(source)?.groupValues?.get(1)
        val events = ArrayList<TraceEvent>()
        val policy = rego.compile(mapOf(RegoFileName(file.name) to RegoFile(source)))
        try {
            policy.query(comment("query")!!, comment("input")?.let(JsonReader::parse), strictBuiltinErrors = true, tracer = events::add)
        } catch (_: RegoException) {
            // The trace ends with the error.
        }
        return events
    }
}

/** The policies and their golden files. Gradle runs the tests in the directory of the module. */
private const val TRACES = "src/test/kotlin/rego4k/tracers/traces"
