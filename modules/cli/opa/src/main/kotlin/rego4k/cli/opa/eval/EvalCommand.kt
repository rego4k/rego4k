package rego4k.cli.opa.eval

import rego4k.Rego
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Ref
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
import rego4k.partial.PartialOptions
import rego4k.values.Str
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
 *
 * With `--partial`, the command evaluates the query partially, with the documents of `-u` (by default `input`) unknown,
 * and with the options `--disable-inlining`, `--shallow-inlining` and `--nondeterminstic-builtins`. The output is the
 * JSON of the residual queries and the support modules. rego4k cannot write them as Rego text, so `--format pretty`
 * and `--format source` are errors with `--partial`. As in OPA, a partial evaluation is always undefined for `--fail`
 * and `--fail-defined`.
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
            Flag("partial", 'p', FlagType.Bool),
            Flag("unknowns", 'u', FlagType.Text),
            Flag("disable-inlining", null, FlagType.Text),
            Flag("shallow-inlining", null, FlagType.Bool),
            Flag("nondeterminstic-builtins", null, FlagType.Bool),
        ),
        Flags.unsupported(
            "--capabilities", "--compatible", "--count", "--coverage", "--coverage-runs", "--disable-early-exit", "--disable-indexing",
            "-e, --entrypoint", "--ignore", "--import", "--instrument", "--metrics", "-O, --optimize", "--optimize-store-for-read-speed",
            "--package", "--pretty-limit", "--profile", "--profile-limit", "--profile-sort", "-s, --schema", "--show-builtin-errors",
            "-S, --strict", "-t, --target", "--timeout", "--v0-compatible", "--var-values",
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
        val partial = line.bool("partial")
        val formatText = line.text("format") ?: EvalFormat.JSON.text
        if (partial && formatText !in PARTIAL_FORMATS) throw UsageException("invalid output format for partial evaluation")
        val format = EvalFormat.entries.find { it.text == formatText } ?: if (partial) throw UsageException("not supported by rego4k: --format $formatText with --partial") else throw UsageException("invalid output format for evaluation")
        if (partial && format != EvalFormat.JSON) throw UsageException("not supported by rego4k: --format $formatText with --partial")
        checkUnknowns(line.texts("unknowns"))
        val explain = Explanation.entries.find { it.text == line.text("explain") }
        if (explain != null && partial) throw UsageException("not supported by rego4k: --explain with --partial")
        if (explain != null && (format == EvalFormat.JSON || format == EvalFormat.DISCARD)) throw UsageException("not supported by rego4k: --explain with --format ${format.text}")
        val query = if (stdin) console.input.readAllBytes().toString(Charsets.UTF_8) else line.arguments.single()
        val input = try {
            input(line, console)
        } catch (e: InputException) {
            console.err.println(e.message)
            return 2
        }
        val sources = PolicySources(line.texts("data"), line.texts("bundle"))
        val output = if (partial) evaluatePartially(sources, query, input, line.texts("unknowns").ifEmpty { listOf("input") }, partialOptions(line))
        else evaluate(sources, query, input, line.bool("strict-builtin-errors"), explain, console)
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
        } catch (e: Exception) {
            errors(e)
        }
        return EvalOutput(emptyList(), errors, explain?.lines(trace).orEmpty())
    }

    /** The output of the partial evaluation of [query], with the [unknowns] and the [options]: the residual queries, or the errors. */
    private fun evaluatePartially(sources: PolicySources, query: String, input: Value?, unknowns: List<String>, options: PartialOptions): EvalOutput = try {
        val bundle = sources.load(rego)
        val result = bundle.compile(rego).partial(query, input, bundle.data(rego), unknowns, options)
        EvalOutput(emptyList(), emptyList(), emptyList(), result)
    } catch (e: Exception) {
        EvalOutput(emptyList(), errors(e), emptyList())
    }

    /** The errors of the output for [e]: an error of Rego, of a load or of a bundle. Another exception is thrown again. */
    private fun errors(e: Exception): List<OutputError> = when (e) {
        is RegoException -> OutputError.of(e.errors)
        is LoadException -> loadErrors(e)
        is BundleException -> listOf(OutputError.of(e.message.orEmpty()))
        else -> throw e
    }

    /** The options of a partial evaluation in the flags of [line]. */
    private fun partialOptions(line: CommandLine) =
        PartialOptions(line.texts("disable-inlining"), line.bool("shallow-inlining"), line.bool("nondeterminstic-builtins"))

    /**
     * Examines the refs of `-u` as OPA does: `input` is correct, and the first other unknown must be a ref. OPA stops at
     * the first ref, so it does not examine the unknowns after it.
     */
    private fun checkUnknowns(unknowns: List<String>) {
        for (unknown in unknowns.filter { it != "input" }) {
            val term = try {
                (rego.parser.parseQuery(unknown).singleOrNull()?.kind as? TermExpr)?.term
            } catch (e: RegoException) {
                throw UsageException("failed to parse term: ${e.report}")
            }
            if (term is Ref) return
            throw UsageException("illegal argument with --unknowns, specify string with one or more --unknowns")
        }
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
        val bytes = when {
            line.bool("stdin-input") -> console.input.readAllBytes()
            else -> line.text("input")?.let { path ->
                if (!Files.isRegularFile(Path.of(path))) throw InputException("open $path: no such file or directory")
                Files.readAllBytes(Path.of(path))
            } ?: return null
        }
        val text = inputText(bytes)
        return try {
            JsonReader.parse(text)
        } catch (e: JsonReader.JsonError) {
            if ("yaml.unmarshal" in rego.builtins.types) yaml(text) else throw InputException("unable to parse input: ${e.message}")
        }
    }

    /** The YAML document [text]. As in OPA, an input that is not JSON is YAML. */
    private fun yaml(text: String): Value = try {
        rego.compileModules(emptyList()).query("x := yaml.unmarshal(input)", Str(text), strictBuiltinErrors = true).single().getValue("x")
    } catch (e: RegoException) {
        throw InputException("unable to parse input: ${e.message.removePrefix("yaml.unmarshal: ")}")
    }

    /** The text of an input without its byte order mark. A text with the byte order mark of UTF-16 is UTF-16, as PowerShell writes it. */
    private fun inputText(bytes: ByteArray): String {
        val utf16 = bytes.size >= 2 && setOf(bytes[0], bytes[1]) == setOf(0xfe.toByte(), 0xff.toByte())
        return String(bytes, if (utf16) Charsets.UTF_16 else Charsets.UTF_8).removePrefix("\uFEFF")
    }

    private class InputException(message: String) : RuntimeException(message)

    private companion object {
        /** The formats that OPA permits with `--partial`. rego4k gives only `json` of them. */
        val PARTIAL_FORMATS = setOf("json", "pretty", "source")
    }
}
