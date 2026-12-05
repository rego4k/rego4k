package rego4k.opa.commandline

import rego4k.partial.PartialOptions
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.ast.sources.Location
import rego4k.bundles.Bundle
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.errors.RegoException
import rego4k.opa.Opa
import rego4k.opa.OpaException
import rego4k.opa.capabilities.DataResponse
import rego4k.opa.capabilities.EvalOptions
import rego4k.opa.capabilities.PartialResponse
import rego4k.opa.capabilities.QueryResponse
import rego4k.testing.Outcome
import rego4k.testing.TestCase
import rego4k.testing.TestResult
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import kotlin.io.path.createDirectories
import kotlin.io.path.inputStream
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.time.Duration.Companion.nanoseconds

/**
 * An [Opa] that runs the `opa` binary on the command line. [binary] is the path of the binary. The name `opa` finds
 * the binary on the `PATH`.
 *
 * Each call writes its files to a new temporary directory, and deletes the directory before it returns. The files of the
 * bundle go to the directory `bundle`, and OPA runs in that directory with `-b .`. Thus OPA names each module by its
 * path in the bundle, for example `authz/policy.rego`, as rego4k does. The input and the outputs are next to the
 * directory `bundle`, so OPA does not read them as files of the bundle. OPA reads a query from stdin, because a
 * command line cannot hold every text, for example a query that starts with `-`.
 *
 * The paths that OPA sees are the same for each call. This is necessary for a deterministic wasm module, because
 * `opa build -t wasm` writes the path of each module into the wasm module.
 */
class CommandLineOpa(private val binary: String) : Opa {
    override fun query(bundle: Bundle, query: String, input: Value?, options: EvalOptions): QueryResponse {
        val (output, explanation) = eval(bundle, query, input, options)
        val result = (output["result"] as Arr?)?.map { row -> bindings((row as Obj)["bindings"] as Obj?) }.orEmpty()
        return QueryResponse(result, explanation)
    }

    /** Runs `opa eval` with the query `data["authz"]["allow"]` for the path `authz/allow`. Its value is the document. */
    override fun data(bundle: Bundle, path: String, input: Value?, options: EvalOptions): DataResponse {
        val query = "data" + path.split('/').filter { it.isNotEmpty() }.joinToString("") { "[${JsonWriter.write(Str(it))}]" }
        val (output, explanation) = eval(bundle, query, input, options)
        val expressions = ((output["result"] as Arr?)?.firstOrNull() as Obj?)?.get("expressions") as Arr?
        return DataResponse((expressions?.first() as Obj?)?.get("value"), explanation)
    }

    /** Runs `opa check -b . --format json`. OPA writes the errors to stderr. */
    override fun check(bundle: Bundle): List<RegoException> = try {
        inDirectory(bundle) { dir -> run(dir.bundle, listOf("check", "-b", ".", "--format", "json")) }
        emptyList()
    } catch (e: OpaException) {
        e.errors.ifEmpty { throw e }
    }

    /** Runs `opa fmt` on the module. */
    override fun format(name: RegoFileName, module: RegoFile): String =
        inDirectory(Bundle(modules = mapOf(name to module))) { dir -> run(dir.bundle, listOf("fmt", name.value)) }

    /** Runs `opa parse --format json` on the module, with `--json-include locations` if [locations] is true. */
    override fun parse(name: RegoFileName, module: RegoFile, locations: Boolean): Value =
        inDirectory(Bundle(modules = mapOf(name to module))) { dir -> JsonReader.parse(run(dir.bundle, listOf("parse", "--format", "json") + (if (locations) listOf("--json-include", "locations") else emptyList()) + name.value)) }

    /** Runs `opa build -b . -o ../out.tar.gz`. */
    override fun build(bundle: Bundle): Bundle = inDirectory(bundle) { dir ->
        run(dir.bundle, listOf("build", "-b", ".", "-o", "../out.tar.gz"))
        dir.root.resolve("out.tar.gz").inputStream().use { Bundle.read(it) }
    }

    /**
     * Runs `opa build -b -t wasm -e <entrypoint>... -o ../out.tar.gz .`. With the same bundle and the same version of
     * OPA, the result has the same bytes.
     */
    override fun buildWasm(bundle: Bundle, entrypoints: List<String>): Bundle = inDirectory(bundle) { dir ->
        run(dir.bundle, listOf("build", "-b", "-t", "wasm") + entrypoints.flatMap { listOf("-e", it) } + listOf("-o", "../out.tar.gz", "."))
        dir.root.resolve("out.tar.gz").inputStream().use { Bundle.read(it) }
    }

    /**
     * Runs `opa eval -b . --partial -u <unknown>... --format json`, with the flags of the [options], and reads the member
     * `partial` of the output. The command line names the support modules `modules`, and the Compile API names them `support`.
     */
    override fun partial(bundle: Bundle, query: String, input: Value?, unknowns: List<String>, options: PartialOptions): PartialResponse = inDirectory(bundle) { dir ->
        val flags = options.disableInlining.flatMap { listOf("--disable-inlining", it) } +
            listOfNotNull("--shallow-inlining".takeIf { options.shallowInlining }, "--nondeterminstic-builtins".takeIf { options.nondeterministicBuiltins })
        val args = listOf("eval", "-b", ".", "--format", "json", "--partial") + unknowns.flatMap { listOf("-u", it) } + flags + inputArgs(dir, input) + "--stdin"
        val partial = (JsonReader.parse(run(dir.bundle, args, query)) as Obj)["partial"] as Obj?
        PartialResponse((partial?.get("queries") as Arr?)?.items.orEmpty(), (partial?.get("modules") as Arr?)?.items.orEmpty())
    }

    /**
     * Runs `opa test -b . --format json`. If a test does not pass, OPA exits with the code 2, and its output still has the
     * results. OPA runs the tests in parallel, so this function sorts the results by their files and rows.
     */
    override fun test(bundle: Bundle): List<TestResult> = inDirectory(bundle) { dir ->
        val output = run(dir.bundle, listOf("test", "-b", ".", "--format", "json"), exitCodes = setOf(0, 2))
        (JsonReader.parse(output) as Arr).map { testResult(it as Obj) }.sortedWith(compareBy({ it.location?.file }, { it.location?.row }))
    }

    /**
     * The [TestResult] of an item of the output of `opa test --format json` (OPA's `tester.Result`). OPA writes `fail`,
     * `skip`, `error` and `output` only if they have a value. The output is base64 text. The result has no trace.
     */
    private fun testResult(json: Obj): TestResult {
        val error = json["error"]?.let { OpaException.regoErrors(Arr(listOf(it))).single() }
        val outcome = when {
            json["skip"] == Bool.TRUE -> Outcome.SKIPPED
            error != null -> Outcome.ERROR
            json["fail"] == Bool.TRUE -> Outcome.FAIL
            else -> Outcome.PASS
        }
        val output = (json["output"] as Str?)?.let { String(Base64.getDecoder().decode(it.value)) }.orEmpty()
        val duration = (json["duration"] as Num).toInt64OrNull()!!.nanoseconds
        return TestResult((json["location"] as Obj?)?.let(OpaException::location), (json["package"] as Str).value, (json["name"] as Str).value, outcome, duration, error, output, emptyList(), testCases(json["sub_results"]))
    }

    /** The test cases of the member `sub_results` of a test, in the order of their names. */
    private fun testCases(subResults: Value?): List<TestCase> = (subResults as Obj?)?.entries.orEmpty()
        .map { (name, case) -> TestCase((name as Str).value, (case as Obj)["fail"] != Bool.TRUE, testCases(case["sub_results"])) }
        .sortedBy { it.name }

    /**
     * Runs `opa eval -b . --format json` with the [query], and gives the output and the lines of the explanation. The JSON
     * output has the events of the explanation, but not OPA's text. Thus, for an explanation, OPA runs one more time
     * with `--format pretty`. That output has one line for each event, and then the result. The explanation is the
     * first lines, one for each event of the JSON output.
     */
    private fun eval(bundle: Bundle, query: String, input: Value?, options: EvalOptions): Pair<Obj, List<String>> = inDirectory(bundle) { dir ->
        val args = listOf("eval", "-b", ".") + inputArgs(dir, input) + (if (options.strictBuiltinErrors) listOf("--strict-builtin-errors") else emptyList()) +
            (options.explain?.let { listOf("--explain", it.text) } ?: emptyList()) + "--stdin"
        val output = JsonReader.parse(run(dir.bundle, args + listOf("--format", "json"), query)) as Obj
        val events = (output["explanation"] as Arr?)?.items?.size ?: 0
        val explanation = if (events == 0) emptyList() else run(dir.bundle, args + listOf("--format", "pretty"), query).lines().take(events)
        output to explanation
    }

    /** The flags that give OPA the [input]: the file `../input.json`. With no input, no flags. */
    private fun inputArgs(dir: WorkDirectory, input: Value?): List<String> {
        if (input == null) return emptyList()
        dir.root.resolve("input.json").writeText(JsonWriter.write(input))
        return listOf("--input", "../input.json")
    }

    /** The bindings of a solution of `opa eval`. OPA writes no `bindings` if a solution has none. */
    private fun bindings(bindings: Obj?): Map<String, Value> = bindings?.entries?.associate { (name, value) -> (name as Str).value to value }.orEmpty()

    /** A temporary directory: the [root], and the directory [bundle] below it with the files of a bundle. */
    private class WorkDirectory(val root: Path) {
        val bundle: Path = root.resolve("bundle")
    }

    /** Calls [block] with a new [WorkDirectory] that holds the files of [bundle], and then deletes the directory. */
    private fun <T> inDirectory(bundle: Bundle, block: (WorkDirectory) -> T): T {
        val dir = WorkDirectory(Files.createTempDirectory("rego4k-opa-"))
        try {
            for ((path, bytes) in bundle.files()) dir.bundle.resolve(path.removePrefix("/")).apply { parent.createDirectories() }.writeBytes(bytes)
            dir.bundle.createDirectories()
            return block(dir)
        } finally {
            dir.root.toFile().deleteRecursively()
        }
    }

    /**
     * Runs `opa` with [args] in [dir], with [stdin] as its standard input, and gives its standard output. If `opa` does
     * not start, or if it exits with a code that is not in [exitCodes], this function throws an [OpaException]. If OPA
     * wrote its errors as JSON, the exception has them.
     */
    private fun run(dir: Path, args: List<String>, stdin: String = "", exitCodes: Set<Int> = setOf(0)): String {
        val stdout = dir.resolveSibling("stdout")
        val stderr = dir.resolveSibling("stderr")
        val command = listOf(binary) + args
        val process = try {
            ProcessBuilder(command).directory(dir.toFile())
                .redirectInput(dir.resolveSibling("stdin").apply { writeText(stdin) }.toFile())
                .redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start()
        } catch (e: java.io.IOException) {
            throw OpaException("cannot start $binary: ${e.message}", cause = e)
        }
        val exitCode = process.waitFor()
        val out = stdout.toFile().readText()
        if (exitCode in exitCodes) return out
        val err = stderr.toFile().readText()
        val text = (out + err).trim()
        val errors = listOf(out, err).firstNotNullOfOrNull { regoErrors(it) }.orEmpty()
        throw OpaException("${command.joinToString(" ")} failed with exit code $exitCode: $text", errors)
    }

    /**
     * The errors of Rego in the [output] of OPA, or null if the output has none. Most commands write the errors as JSON.
     * `opa fmt` and `opa build` write them only as text, for example `g.rego:3: rego_parse_error: unexpected eof token`.
     * The text has no column, so the location of such an error has the column 0.
     */
    private fun regoErrors(output: String): List<RegoException>? {
        if (output.trimStart().startsWith("{")) return ((JsonReader.parse(output) as Obj)["errors"])?.let(OpaException::regoErrors)
        return TEXT_ERROR.findAll(output).map { match ->
            val (file, row, code, message) = match.destructured
            RegoException(code, message, Location(file, row.toInt(), 0))
        }.toList().ifEmpty { null }
    }

    private companion object {
        /** An error of Rego in OPA's text: `file:row: code: message`, at the start of a line or after `occurred: `. */
        val TEXT_ERROR = Regex("""(?m)(?:^|occurred: )([^\s:]+):(\d+): ((?:rego|eval)_[a-z_]+): (.*)$""")
    }
}

/** The [Opa] that runs the `opa` binary at [binary] on the command line. The default finds `opa` on the `PATH`. See [CommandLineOpa]. */
@JvmOverloads fun Opa.Companion.cli(binary: String = "opa"): Opa = CommandLineOpa(binary)
