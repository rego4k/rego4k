package rego4k.fuzz.engines

import rego4k.fuzz.comparison.residualRows
import rego4k.fuzz.FuzzCase
import rego4k.fuzz.comparison.Json
import rego4k.fuzz.comparison.Outcome
import rego4k.partial.PartialOptions
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * Evaluates a case with the command `opa eval`. It is slower than [OpaServer], because it starts a process for each
 * case (about 5 ms). But it can do what the server API cannot do:
 * - It keeps the calls of `print`. The server removes them, and thus also the errors of their arguments.
 * - It reads the input `null`. The server reads an input `null` as no input.
 * - It has strict builtin errors (`--strict-builtin-errors`). The query API of the server does not have them.
 *
 * The engine writes the data, the input and the modules to files in its own directory, and runs OPA in that directory,
 * so that a message names a module only by its file name, for example `m0.rego:4`. OPA reads the query from stdin,
 * because a command line cannot hold every text, for example a query that starts with `-`. As [OpaServer], the engine
 * does not change the query. `print` writes to stderr, and the engine ignores it.
 * A case with unknowns runs with `--partial` and `-u`. Its outcome holds the residual queries and the support modules
 * (see [residualRows]).
 * If OPA writes no result, the outcome is [Outcome.Unsupported] with the first line of stderr.
 * If OPA gives no result after 15 s, the outcome is [Outcome.Unsupported].
 */
class OpaEval(private val opa: File) : Engine {
    private val dir = Files.createTempDirectory("fuzz-opa-eval").toFile()

    override fun eval(case: FuzzCase): Outcome {
        dir.listFiles()!!.forEach { it.delete() }
        val files = listOf(File(dir, "data.json").apply { writeText(case.data) }) +
            case.modules.mapIndexed { i, m -> File(dir, "m$i.rego").apply { writeText(m) } }
        val input = case.input?.let { File(dir, "input.json").apply { writeText(it) } }
        val command = listOf(opa.absolutePath, "eval", "--format", "json") + (if (case.strict) listOf("--strict-builtin-errors") else emptyList()) + files.flatMap { listOf("--data", it.name) } +
            (input?.let { listOf("--input", it.name) } ?: emptyList()) +
            (case.unknowns?.let { unknowns -> listOf("--partial") + unknowns.flatMap { listOf("-u", it) } + flags(case.options) } ?: emptyList()) + "--stdin"
        val query = File(dir, "query.txt").apply { writeText(case.query) }
        val result = File(dir, "result.json")
        val errors = File(dir, "stderr.txt")
        val process = ProcessBuilder(command).directory(dir).redirectInput(query).redirectError(errors).redirectOutput(result).start()
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
            process.destroyForcibly().waitFor()
            return Outcome.Unsupported("timeout")
        }
        val output = result.readText()
        if (output.isBlank()) return Outcome.Unsupported("opa eval: ${errors.readLines().firstOrNull()}")
        val response = Json.parse(output) as Json.Object
        if (response["errors"] != null) return opaFailure(response)
        if (case.unknowns != null) {
            val partial = response["partial"] as Json.Object?
            fun items(name: String) = (partial?.get(name) as Json.Array?)?.items.orEmpty()
            return Outcome.Solutions(residualRows(case.query, items("queries"), items("modules")))
        }
        val rows = (response["result"] as Json.Array?)?.items ?: emptyList()
        return Outcome.Solutions(rows.map { ((it as Json.Object)["bindings"] ?: Json.Object(emptyMap())).text() })
    }

    private fun flags(options: PartialOptions) = options.disableInlining.flatMap { listOf("--disable-inlining", it) } +
        listOfNotNull("--shallow-inlining".takeIf { options.shallowInlining }, "--nondeterminstic-builtins".takeIf { options.nondeterministicBuiltins })

    override fun close() {
        dir.deleteRecursively()
    }
}
