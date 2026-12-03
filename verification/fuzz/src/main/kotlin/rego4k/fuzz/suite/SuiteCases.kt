package rego4k.fuzz.suite

import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import rego4k.Rego
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.fuzz.FuzzCase
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import java.io.File
import java.math.BigDecimal
import java.math.BigInteger

/**
 * Reads the cases of the OPA conformance suite in [root], and makes the mutations of each case:
 * - `original`: no change. OPA must agree with itself, thus this checks the harness.
 * - `reversed`: the query expressions in the opposite order.
 * - `swapped`: `a = b` becomes `b = a` in each query expression where this is possible.
 *
 * The [rego] engine evaluates the `input_term` of a case. The engines read the input and the data as JSON text. Thus the
 * function skips a case whose input has a value that JSON cannot hold, for example a set.
 *
 * The function also skips a case that calls a builtin of [UNSUPPORTED]: the `opa` binary cannot give the result that the
 * suite expects.
 */
fun suiteCases(root: File, rego: Rego): List<FuzzCase> = root.walkTopDown().filter { it.isFile && it.name.endsWith(".yaml") }
    .sortedBy { it.path }.flatMap { f -> cases(f).withIndex().flatMap { (i, c) -> mutations(c, "${f.parentFile.name}/${f.name}#$i", rego) } }.toList()

@Suppress("UNCHECKED_CAST") // The suite is YAML. Its structure is fixed.
private fun cases(f: File): List<Map<String, Any?>> =
    (Load(LoadSettings.builder().build()).loadFromString(f.readText()) as Map<String, Any?>)["cases"] as List<Map<String, Any?>>? ?: emptyList()

@Suppress("UNCHECKED_CAST")
private fun mutations(c: Map<String, Any?>, id: String, rego: Rego): List<FuzzCase> {
    val modules = c["modules"] as List<String>? ?: emptyList()
    if ((modules + c["query"] as String).any { UNSUPPORTED.containsMatchIn(it) }) return emptyList()
    val input = when {
        c["input_term"] != null -> runCatching { rego.evalTerm(c["input_term"] as String) }.getOrNull() ?: return emptyList()
        c.containsKey("input") -> value(c["input"])
        else -> null
    }?.let { json(it) ?: return emptyList() }
    val data = json(c["data"]?.let(::value) ?: Obj.EMPTY) ?: return emptyList()
    val original = FuzzCase("$id/original", modules, c["query"] as String, input, data, c["strict_error"] == true)
    val expressions = expressions(original.query)
    val swapped = expressions.map { swapped(it) ?: it }
    return listOfNotNull(
        original,
        if (expressions.size < 2) null else original.copy(name = "$id/reversed", query = expressions.reversed().joinToString("; ")),
        if (swapped == expressions) null else original.copy(name = "$id/swapped", query = swapped.joinToString("; ")),
    )
}

/**
 * The calls of the builtins that the `opa` binary cannot evaluate as the suite expects:
 * - `test.sleep`: only the test runner of OPA has it. `opa eval` gives "undefined function test.sleep".
 * - `opa.runtime`: its value in `opa eval` has the environment of the process. The suite expects the value of its test runner.
 */
private val UNSUPPORTED = Regex("\\b(test\\.sleep|opa\\.runtime)\\b")

/** The JSON text of [v], or null if JSON cannot hold [v]. */
private fun json(v: Value): String? = JsonWriter.write(v, escapeHtml = false).toString().takeIf { JsonReader.parse(it) == v }

private fun value(o: Any?): Value = when (o) {
    null -> Null
    is Boolean -> Bool(o)
    is Int -> Num(o)
    is Long -> Num(o)
    is BigInteger -> Num(o)
    is Double, is Float -> Num(BigDecimal(o.toString()))
    is String -> Str(JsonReader.sanitize(o))
    is List<*> -> Arr(o.map(::value))
    is Map<*, *> -> Obj(o.map { (k, v) -> Str(k.toString()) to value(v) })
    else -> throw IllegalArgumentException("unsupported YAML value ${o.javaClass}")
}
