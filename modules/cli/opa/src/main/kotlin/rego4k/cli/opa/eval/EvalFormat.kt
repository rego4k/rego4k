package rego4k.cli.opa.eval

import rego4k.cli.Console
import rego4k.cli.opa.outputs.OutputError
import rego4k.encodings.JsonWriter
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * The output formats of `opa eval` (`--format`), as OPA's package `presentation` writes them. In each format except
 * `json` and `discard`, the errors go to the error stream as text.
 */
enum class EvalFormat(val text: String) {
    /** The JSON of the output, with the value, the text and the location of each expression. */
    JSON("json") {
        override fun print(output: EvalOutput, console: Console) = console.out.print(output.json().indented())
    },

    /** For each result, a JSON array with the value of each expression. */
    VALUES("values") {
        override fun print(output: EvalOutput, console: Console) = results(output, console) { result ->
            console.out.println(indented(Arr(result.expressions.map { it.value })))
        }
    },

    /** For each result, a JSON object with the value of each var. */
    BINDINGS("bindings") {
        override fun print(output: EvalOutput, console: Console) = results(output, console) { result ->
            console.out.println(indented(Obj(result.bindings.map { (name, value) -> Str(name) to value })))
        }
    },

    /**
     * The explanation, then the value of the one expression as JSON, or a table of the vars and the expressions that
     * are not `true`. An undefined query prints `undefined`.
     */
    PRETTY("pretty") {
        override fun print(output: EvalOutput, console: Console) {
            output.explanation.forEach(console.out::println)
            when {
                output.errors.isNotEmpty() -> console.err.println(OutputError.text(output.errors))
                output.results.isEmpty() -> console.out.println("undefined")
                else -> console.out.print(pretty(output.results))
            }
        }
    },

    /** For each result, the value of each expression on one line: a string as it is, and another value as compact JSON. */
    RAW("raw") {
        override fun print(output: EvalOutput, console: Console) = results(output, console) { result ->
            console.out.println(result.expressions.joinToString(" ") { (it.value as? Str)?.value ?: JsonWriter.write(it.value).toString() })
        }
    },

    /** The JSON of the output with the text `discarded` in place of the results. Go writes it from a map, so the keys are sorted. */
    DISCARD("discard") {
        override fun print(output: EvalOutput, console: Console) {
            val value = output.json().value() as Obj
            console.out.println(indented(if (output.results.isEmpty()) value else value.with(Str("result"), Str("discarded"))))
        }
    };

    abstract fun print(output: EvalOutput, console: Console)

    protected fun indented(value: Value): String = JsonWriter.pretty(value, "", "  ")

    /** Prints each result with [print], or the errors as text. */
    protected fun results(output: EvalOutput, console: Console, print: (EvalResult) -> Unit) {
        if (output.errors.isNotEmpty()) console.err.println(OutputError.text(output.errors)) else output.results.forEach(print)
    }

    /**
     * The value of the one expression of one result with no bindings, as JSON. If all the expressions are `true` or
     * `false`, the value of the first. Else the table of OPA's `prettyResult`.
     */
    protected fun pretty(results: List<EvalResult>): String {
        val first = results.first()
        if (results.size == 1 && first.bindings.isEmpty() && (first.expressions.size == 1 || first.expressions.all { it.value is Bool })) {
            return indented(first.expressions.first().value) + "\n"
        }
        return PrettyTable.of(results)
    }
}
