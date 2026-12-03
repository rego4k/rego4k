package rego4k.cli.opa.eval

import rego4k.ast.sources.Location
import rego4k.cli.opa.outputs.JsonStruct
import rego4k.cli.opa.outputs.OutputError
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * The output of `opa eval`, as OPA's `presentation.Output`: the [results] of the query, or the [errors], and the lines
 * of the [explanation] (`--explain`).
 */
class EvalOutput(val results: List<EvalResult>, val errors: List<OutputError>, val explanation: List<String>) {
    /** OPA's JSON of the output (`--format json`): the members `errors` and `result`, if they are not empty. */
    fun json(): JsonStruct = JsonStruct(
        listOfNotNull(
            errors.takeIf { it.isNotEmpty() }?.let { "errors" to it.map(OutputError::json) },
            results.takeIf { it.isNotEmpty() }?.let { "result" to it.map(EvalResult::json) },
        ),
    )
}

/** One solution of the query, as OPA's `rego.Result`: the value of each expression, and the values of the vars. */
class EvalResult(val expressions: List<ExpressionValue>, val bindings: Map<String, Value>) {
    fun json(): JsonStruct = JsonStruct(
        listOfNotNull(
            "expressions" to expressions.map(ExpressionValue::json),
            bindings.takeIf { it.isNotEmpty() }?.let { "bindings" to Obj(it.map { (name, value) -> Str(name) to value }) },
        ),
    )
}

/** The value of one expression of the query, with its source [text] and its [location], as OPA's `rego.ExpressionValue`. */
class ExpressionValue(val value: Value, val text: String, private val location: Location) {
    fun json(): JsonStruct = JsonStruct(
        listOf("value" to value, "text" to Str(text), "location" to JsonStruct(listOf("row" to Num(location.row), "col" to Num(location.col)))),
    )
}
