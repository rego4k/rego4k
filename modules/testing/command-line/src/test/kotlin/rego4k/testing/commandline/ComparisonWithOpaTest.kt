package rego4k.testing.commandline

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.util.concurrent.TimeUnit

/**
 * Compares `rego4k-test` with `opa test` on the policies in `policies/`. Each line of `commands.txt` names a directory
 * and the flags of `opa test`. The test runs both commands, and compares the exit codes, the errors and the text. It
 * needs the opa binary in `OPA_BIN` or in `.bench-tools/opa`. Without it, the test does not run.
 *
 * The comparison changes the text in these ways (see [normalised]):
 * - Each time is `(TIME)`, because the times are different in each run.
 * - It renames the vars of the compiler in each result, because the two compilers give them other numbers.
 * - It removes the `Traceback:` of an error and its lines, because rego4k does not record the stack of an error.
 * - It removes the list of the values of a conflict, because the conflict errors of rego4k do not list them.
 * - OPA runs the tests in parallel, so their order changes from run to run. Thus the comparison sorts the results, and
 *   the failures after `FAILURES`. It removes the empty lines at the end of each result, because OPA writes an empty
 *   line before a result when its file is not the file of the result before it.
 */
class ComparisonWithOpaTest {
    private val opa = File(System.getenv("OPA_BIN") ?: "../../../.bench-tools/opa")
    private val command = TestCommand(Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml))

    @TestFactory
    fun commands(): List<DynamicTest> {
        assumeTrue(opa.canExecute(), "no opa binary")
        return File(DIR, "commands.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
            DynamicTest.dynamicTest(line) {
                val words = line.split(" ")
                val args = words.drop(1) + "$DIR/policies/${words[0]}"
                val expected = opaTest(args)
                val actual = rego4kTest(args)
                assertEquals(expected.exitCode, actual.exitCode) { "exit code\n${actual.out}\n${actual.err}" }
                assertEquals(expected.err, actual.err)
                assertEquals(normalised(expected.out), normalised(actual.out))
            }
        }
    }

    private class Run(val exitCode: Int, val out: String, val err: String)

    private fun opaTest(args: List<String>): Run {
        val process = ProcessBuilder(listOf(opa.absolutePath, "test") + args).start()
        val out = process.inputStream.bufferedReader().readText()
        val err = process.errorStream.bufferedReader().readText()
        check(process.waitFor(60, TimeUnit.SECONDS)) { "opa test did not stop" }
        return Run(process.exitValue(), out, err)
    }

    private fun rego4kTest(args: List<String>): Run {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val exitCode = command.run(TestOptions.parse(args), PrintStream(out, true, Charsets.UTF_8), PrintStream(err, true, Charsets.UTF_8))
        return Run(exitCode, out.toString(Charsets.UTF_8), err.toString(Charsets.UTF_8))
    }

    /** The parts of the [text] of `opa test`: the sorted results, the sorted failures and the summary. See [ComparisonWithOpaTest]. */
    private fun normalised(text: String): List<List<String>> {
        val lines = ArrayList<String>()
        var traceback = false
        var conflict = false
        for (line in text.replace(TIME, "(TIME)").lines()) {
            traceback = line == "  Traceback:" || traceback && line.startsWith("    ")
            if (traceback || conflict && CONFLICTING_VALUE.matches(line)) continue
            conflict = CONFLICT.containsMatchIn(line)
            lines += line.removeSuffix(":").takeIf { conflict } ?: line
        }
        val rules = lines.indices.filter { lines[it] == RULE }
        val failures = rules.size >= 2 && lines[rules[0] + 1] == "FAILURES"
        val results = lines.subList(0, rules.firstOrNull() ?: lines.size)
        val failed = if (failures) lines.subList(rules[1] + 1, rules.last()) else emptyList()
        val summary = rules.lastOrNull()?.let { lines.subList(it + 1, lines.size) } ?: lines
        return listOf(blocks(results, LOCATION), blocks(failed, HEADER), summary)
    }

    /** The [lines] in blocks that each start with a line that [start] matches, without the empty lines at their ends, sorted. */
    private fun blocks(lines: List<String>, start: Regex): List<String> {
        val blocks = ArrayList<StringBuilder>()
        for (line in lines) {
            if (line.matches(start) || blocks.isEmpty()) blocks += StringBuilder()
            blocks.last().append(line).append('\n')
        }
        return blocks.map { renamed(it.toString().trimEnd('\n')) }.sorted()
    }

    /** The [block] with the vars of the compiler renamed in the order of their first use: `__local0__`, `__local1__`, ... */
    private fun renamed(block: String): String {
        val names = LinkedHashMap<String, String>()
        return LOCAL.replace(block) { names.getOrPut(it.value) { "__local${names.size}__" } }
    }

    companion object {
        private const val DIR = "src/test/kotlin/rego4k/testing/commandline"
        private val TIME = Regex("""\((\d+h)?(\d+m)?\d+(\.\d+)?(ns|µs|ms|s)\)""")
        private val RULE = "-".repeat(80)
        private val LOCATION = Regex("""\S+:\d+:""")
        private val CONFLICT = Regex("""produced conflicting values( for the same inputs)?:$""")
        private val CONFLICTING_VALUE = Regex("""  .* at \S+:\d+|  \.\.\.""")
        private val LOCAL = Regex("""__local\d+__""")
        private val HEADER = Regex("""data\.\S+: (PASS|FAIL|ERROR|SKIPPED).*""")
    }
}
