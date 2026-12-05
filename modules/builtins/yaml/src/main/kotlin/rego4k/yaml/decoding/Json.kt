@file:OptIn(rego4k.optins.Rego4kVolatile::class)

package rego4k.yaml.decoding

import rego4k.builtins.BuiltinException
import rego4k.values.*
import rego4k.yaml.golang.GoValue
import rego4k.yaml.golang.formatFloat
import rego4k.yaml.golang.formatJsonFloat
import rego4k.yaml.golang.goSyntax
import java.math.BigDecimal

/**
 * The [Value] of the JSON text of [value]. OPA converts YAML to JSON text with Go's `encoding/json`, then decodes the
 * text. Thus a number has the text that Go gives it: an int has all its digits, and a float64 has its shortest form,
 * for example `1` for `1.0`, `0.5` for `.5`, `1.2345678901234568e+22` and `1e+21`.
 */
fun toJsonValue(value: GoValue): Value = jsonValue(value)

/** A [DeepRecursiveFunction] keeps the nested calls on the heap, not on the stack, so a value can have any depth of nesting. */
private val jsonValue = DeepRecursiveFunction<GoValue, Value> { value ->
    when (value) {
        GoValue.Nil -> Null
        is GoValue.Bool -> Bool(value.value)
        is GoValue.Int -> number(value.value.toString())
        is GoValue.Uint -> number(value.value.toString())
        is GoValue.Float -> when {
            value.value.isNaN() || value.value.isInfinite() -> throw BuiltinException("json: unsupported value: ${formatFloat(value.value, 64)}")
            else -> number(formatJsonFloat(value.value))
        }
        is GoValue.Str -> Str(value.value)
        is GoValue.Time -> Str(value.rfc3339Nano)
        is GoValue.Slice -> Arr(value.items.map { callRecursive(it) })
        is GoValue.Map -> Obj(value.entries.map { (k, v) -> Str(keyString(k) ?: throw unsupportedKey(k, v)) to callRecursive(v) })
    }
}

/**
 * The JSON text of a map key, as OPA writes it, or null if a key of this type cannot be in JSON. A float64 has the
 * shortest text of a float32: `0.1234567891` becomes `0.12345679`, and `1e40` becomes `.inf`.
 */
fun keyString(key: GoValue): String? = when (key) {
    is GoValue.Str -> key.value
    is GoValue.Int -> key.value.toString()
    is GoValue.Uint -> key.value.toString()
    is GoValue.Bool -> key.value.toString()
    is GoValue.Float -> when (val text = formatFloat(key.value, 32)) {
        "+Inf" -> ".inf"
        "-Inf" -> "-.inf"
        "NaN" -> ".nan"
        else -> text
    }
    else -> null
}

private fun number(text: String) = Num(BigDecimal(text), text)

private fun unsupportedKey(key: GoValue, value: GoValue): BuiltinException {
    val type = if (key == GoValue.Nil) "%!s(<nil>)" else key.typeName
    return BuiltinException("unsupported map key of type: $type, key: ${goSyntax(key)}, value: ${goSyntax(value)}")
}
