package rego4k.cli.opa.eval

import rego4k.Rego
import rego4k.ast.sources.Location
import rego4k.bundles.errors.BundleException
import rego4k.cli.Command
import rego4k.cli.Console
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flag
import rego4k.cli.flags.FlagType
import rego4k.cli.flags.Flags
import rego4k.cli.flags.UsageException
import rego4k.cli.opa.outputs.OutputError
import rego4k.cli.opa.sources.LoadException
import rego4k.cli.opa.sources.PolicySources
import rego4k.encodings.JsonReader
import rego4k.errors.RegoException
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.Tracer
import rego4k.evaluator.tracers.explanations.Explanation
import rego4k.values.Value
import java.nio.file.Files
import java.nio.file.Path

/**
 * `opa eval <query>`: it evaluates the query with the policy files of `-d` and `-b` and the input of `-i`, and prints the
 * results in the format of `--format`. The exit code is OPA's exit code:
 * - 0: the query has a result, or it is undefined.
 * - 1: `--fail` and the query is undefined, or `--fail-defined` and the query has a result.
 * - 2: an error, for example a parse error or a compile error.
 *
 * `--explain` works only with the text formats, because rego4k cannot give the JSON of the events of a trace.
 */
class EvalCommand(private val rego: Rego) : Command {
    override val name = "eval"
    override val arguments = "<query>"
    override val flags = Flags(
        listOf(
            Flag("bundle", 'b', FlagType.Text),
            Flag("data", 'd', FlagType.Text),
            Flag("input", 'i', FlagType.Text),
            Flag("stdin", null, FlagType.Bool),
            Flag("stdin-input", 'I', FlagType.Bool),
            Flag("format", 'f', FlagType.Choice(listOf("json", "values", "bindings", "pretty", "source", "raw", "discard"))),
            Flag("strict-builtin-errors", null, FlagType.Bool),
            Flag("explain", null, FlagType.Choice(listOf("off") + Explanation.entries.map { it.text })),
            Flag("fail", null, FlagType.Bool),
            Flag("fail-defined", null, FlagType.Bool),
        ),
        Flags.unsupported(
            "--capabilities", "--compatible", "--count", "--coverage", "--coverage-runs", "--disable-early-exit", "--disable-indexing",
            "--disable-inlining", "-e, --entrypoint", "--ignore", "--import", "--instrument", "--metrics", "--nondeterminstic-builtins",
            "-O, --optimize", "--optimize-store-for-read-speed", "--package", "-p, --partial", "--pretty-limit", "--profile", "--profile-limit",
            "--profile-sort", "-s, --schema", "--shallow-inlining", "--show-builtin-errors", "-S, --strict", "-t, --target", "--timeout",
            "-u, --unknowns", "--v0-compatible", "--var-values",
        ),
    )

    override fun run(line: CommandLine, console: Console): Int {
        val stdin = line.bool("stdin")
        when {
            line.arguments.isNotEmpty() && stdin -> throw UsageException("specify query argument or --stdin but not both")
            line.arguments.isEmpty() && !stdin -> throw UsageException("specify query argument or --stdin")
            line.arguments.size > 1 -> throw UsageException("specify at most one query argument")
            stdin && line.bool("stdin-input") -> throw UsageException("specify --stdin or --stdin-input but not both")
            line.bool("stdin-input") && line.text("input") != null -> throw UsageException("specify --stdin-input or --input but not both")
            line.bool("fail") && line.bool("fail-defined") -> throw UsageException("specify --fail or --fail-defined but not both")
        }
        val format = EvalFormat.entries.find { it.text == line.text("format") } ?: if (line.text("format") == null) EvalFormat.JSON else throw UsageException("invalid output format for evaluation")
        val explain = Explanation.entries.find { it.text == line.text("explain") }
        if (explain != null && (format == EvalFormat.JSON || format == EvalFormat.DISCARD)) throw UsageException("not supported by rego4k: --explain with --format ${format.text}")
        val query = if (stdin) console.input.readAllBytes().toString(Charsets.UTF_8) else line.arguments.single()
        val input = try {
            input(line, console)
        } catch (e: InputException) {
            console.err.println(e.message)
            return 2
        }
        val output = evaluate(PolicySources(line.texts("data"), line.texts("bundle")), query, input, line.bool("strict-builtin-errors"), explain, console)
        format.print(output, console)
        val defined = output.results.isNotEmpty()
        return when {
            output.errors.isNotEmpty() -> 2
            line.bool("fail") && !defined || line.bool("fail-defined") && defined -> 1
            else -> 0
        }
    }

    /** The output of the [query]: the results, or the errors, and the lines of the explanation. */
    private fun evaluate(sources: PolicySources, query: String, input: Value?, strict: Boolean, explain: Explanation?, console: Console): EvalOutput {
        val trace = ArrayList<TraceEvent>()
        val errors = try {
            val bundle = sources.load(rego)
            val policy = bundle.compile(rego)
            val data = bundle.data(rego)
            val expressions = rego.parser.parseQuery(query)
            val tracer = explain?.let { Tracer(trace::add) }
            val result = policy.prepare(query).result(input, data, strict, tracer = tracer, printHook = console.err::println)
            val results = result.solutions.zip(result.expressions) { bindings, values ->
                EvalResult(values.zip(expressions) { value, e -> ExpressionValue(value, text(e.location), e.location ?: Location("", 1, 1)) }, bindings)
            }
            return EvalOutput(results, emptyList(), explain?.lines(trace).orEmpty())
        } catch (e: RegoException) {
            OutputError.of(e.errors)
        } catch (e: LoadException) {
            loadErrors(e)
        } catch (e: BundleException) {
            listOf(OutputError.of(e.message.orEmpty()))
        }
        return EvalOutput(emptyList(), errors, explain?.lines(trace).orEmpty())
    }

    /** The errors of a load, as `opa eval` gives them. */
    private fun loadErrors(e: LoadException): List<OutputError> = when {
        e is LoadException.Parse || e is LoadException.Missing && !e.bundle -> e.errors
        else -> listOf(OutputError.of("loading error: ${e.text}"))
    }

    /** The source text of an expression, as OPA's `ExpressionValue` gives it. */
    private fun text(location: Location?): String = location?.text?.toString().orEmpty()

    /** The input of `-i` or of `--stdin-input`, or null if there is none. */
    private fun input(line: CommandLine, console: Console): Value? {
        val text = when {
            line.bool("stdin-input") -> console.input.readAllBytes().toString(Charsets.UTF_8)
            else -> line.text("input")?.let { path ->
                if (!Files.isRegularFile(Path.of(path))) throw InputException("open $path: no such file or directory")
                Files.readString(Path.of(path))
            } ?: return null
        }
        return try {
            JsonReader.parse(text)
        } catch (e: JsonReader.JsonError) {
            throw InputException("unable to parse input: ${e.message}")
        }
    }

    private class InputException(message: String) : RuntimeException(message)
}
