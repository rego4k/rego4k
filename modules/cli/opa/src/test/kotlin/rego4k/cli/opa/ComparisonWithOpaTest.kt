package rego4k.cli.opa

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import rego4k.bundles.archives.BundleArchive
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.io.path.copyToRecursively
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.inputStream
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isRegularFile
import kotlin.io.path.readBytes
import kotlin.io.path.relativeTo

/**
 * Compares rego4k's command line with `opa`. Each line of `commands.txt` is the arguments of one command line. The test
 * runs them with the opa binary, and with the `main` of `OpaCli.kt` in a new JVM. Each command runs in its own copy of the directory
 * `files`, so the paths in the outputs are the same, and a command that writes files does not change `files`.
 *
 * The test compares the exit codes, the output, the errors, and the files that the command wrote or changed. It reads
 * a bundle that a command wrote as its files, each with its content. It needs the opa binary in `OPA_BIN` or in
 * `.bench-tools/opa`. Without it, the test does not run.
 *
 * A line that starts with `!` is a known difference: the test checks that the outputs are still different. The
 * comment above it tells why. The comparison changes the texts of OPA in these ways (see [normalised]):
 * - After an error of the command line, OPA prints its help. The comparison keeps only the error.
 * - OPA's errors of an evaluation have a stack trace (`stack_trace` in JSON, `Traceback:` in text). rego4k does not
 *   record the stack of an error, so the comparison removes the stack traces.
 * - OPA's JSON of a type error has details, the types of the arguments. rego4k gives them only as text, so the
 *   comparison removes the details from the JSON, except the details of a parse error.
 * - rego4k writes the keys of a `.manifest` in another order, so the comparison reads it as a JSON value.
 * - For `test`, [TestText] changes the times, the order of the tests, the names of the vars of the compiler, the
 *   tracebacks and the values of a conflict.
 */
class ComparisonWithOpaTest {
    private val opa = File(System.getenv("OPA_BIN") ?: "../../../.bench-tools/opa")

    @TestFactory
    fun commands(): List<DynamicTest> {
        assumeTrue(opa.canExecute(), "no opa binary")
        val lines = File(DIR, "commands.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        val pool = Executors.newFixedThreadPool(4)
        val runs = lines.map { line ->
            val args = words(line.removePrefix("!"))
            pool.submit(Callable { run(listOf(opa.absolutePath), args) to run(REGO4K, args) })
        }
        pool.shutdown()
        return lines.zip(runs).map { (line, future) ->
            DynamicTest.dynamicTest(line) {
                val (expected, actual) = future.get()
                if (line.startsWith("!")) {
                    assertNotEquals(expected, actual) { "the difference is gone: remove the ! of the line\n$actual" }
                } else {
                    assertEquals(expected.exitCode, actual.exitCode) { "exit code\n${actual.out}\n${actual.err}" }
                    assertEquals(expected.err, actual.err)
                    assertEquals(expected.out, actual.out)
                    assertEquals(expected.files, actual.files)
                }
            }
        }
    }

    /** The normalised results of one command: the exit code, the output, the errors, and the files that it wrote. */
    private data class Run(val exitCode: Int, val out: String, val err: String, val files: Map<String, String>)

    /**
     * Runs [command] with [args] in a copy of the directory `files`. If the last two of the [args] are `<` and a file,
     * the input stream of the command is that file.
     */
    @OptIn(kotlin.io.path.ExperimentalPathApi::class)
    private fun run(command: List<String>, args: List<String>): Run {
        val directory = createTempDirectory("rego4k-cli")
        try {
            Path.of(DIR, "files").copyToRecursively(directory, followLinks = false, overwrite = false)
            val input = args.takeIf { it.size >= 2 && it[it.size - 2] == "<" }?.last()
            val builder = ProcessBuilder(command + (if (input != null) args.dropLast(2) else args)).directory(directory.toFile())
            builder.redirectInput(input?.let { directory.resolve(it).toFile() } ?: File("/dev/null"))
            val process = builder.start()
            val out = process.inputStream.bufferedReader().readText()
            val err = process.errorStream.bufferedReader().readText()
            check(process.waitFor(60, TimeUnit.SECONDS)) { "the command did not stop: $args" }
            val test = args.firstOrNull() == "test"
            return Run(process.exitValue(), normalised(out, test), normalised(err, test = false), written(directory))
        } finally {
            directory.deleteRecursively()
        }
    }

    /** The files of [directory] that are not in `files`, or that have other content, with their content. */
    private fun written(directory: Path): Map<String, String> = Files.walk(directory).use { paths ->
        paths.filter { it.isRegularFile() }.toList().map { it.relativeTo(directory).invariantSeparatorsPathString to it }
            .filter { (name, file) -> Path.of(DIR, "files", name).let { original -> !original.isRegularFile() || !original.readBytes().contentEquals(file.readBytes()) } }
            .associate { (name, file) -> name to if (name.endsWith(".tar.gz")) archive(file) else Files.readString(file) }
    }

    /** The files of the bundle archive [file], each with its content. The manifest is a JSON value, with sorted keys. */
    private fun archive(file: Path): String = file.inputStream().use(BundleArchive::read).sortedBy { it.first }.joinToString("\n") { (name, bytes) ->
        val text = String(bytes)
        "$name: " + if (name.endsWith(".manifest")) JsonWriter.write(JsonReader.parse(text)) else text
    }

    /** The [text] without the parts of OPA's text that rego4k does not give. See [ComparisonWithOpaTest]. */
    private fun normalised(text: String, test: Boolean): String {
        val usage = text.takeIf { it.startsWith("Error: ") }?.indexOf("\nUsage:\n")?.takeIf { it > 0 }
        if (usage != null) return text.substring(0, usage + 1)
        val lines = text.lines()
        val kept = ArrayList<String>()
        var i = 0
        while (i < lines.size) {
            val member = JSON_MEMBER.matchEntire(lines[i])
            val removed = member != null && (member.groupValues[2] == "stack_trace" || member.groupValues[2] == "details" && "\"line\"" !in lines[i + 1])
            if (!removed) {
                kept += lines[i++]
                continue
            }
            // The member ends at the line with its closing bracket and its indent. If it was the last member, the member before it is the last now.
            val close = member.groupValues[1] + (if (member.groupValues[3] == "[") "]" else "}")
            val end = (i + 1 until lines.size).first { lines[it].startsWith(close) }
            if (!lines[end].endsWith(",")) kept[kept.size - 1] = kept.last().removeSuffix(",")
            i = end + 1
        }
        val joined = kept.joinToString("\n").replace(TRACEBACK, "")
        return if (test) TestText.normalised(joined) else joined
    }

    /** The words of a command line: words with spaces in them are in single quotes. */
    private fun words(line: String): List<String> = WORD.findAll(line).map { it.value.removeSurrounding("'") }.toList()

    companion object {
        private const val DIR = "src/test/kotlin/rego4k/cli/opa"

        /** the `main` of `OpaCli.kt` in a new JVM, with the classpath of the tests. */
        private val REGO4K = listOf(
            ProcessHandle.current().info().command().get(), "-XX:TieredStopAtLevel=1", "-cp", System.getProperty("java.class.path"), "rego4k.cli.opa.OpaCliKt",
        )

        private val WORD = Regex("""'[^']*'|\S+""")

        /** A member of an indented JSON object whose value starts on the line: its indent, its key and its first character. */
        private val JSON_MEMBER = Regex("""(\s*)"([a-z_]+)": ([\[{])""")

        /** OPA's stack trace of an error in text: an empty line, `Traceback:`, and a line for each call. */
        private val TRACEBACK = Regex("""\n\nTraceback:(\n {2}[^\n]*)*""")
    }
}
