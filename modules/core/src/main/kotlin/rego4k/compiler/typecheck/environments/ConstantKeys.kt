package rego4k.compiler.typecheck.environments

import rego4k.ast.traversals.compareTerms
import rego4k.ast.terms.*
import rego4k.values.Arr
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/**
 * The JSON value of the constant term [t] (`ast.JSON` in OPA), or null if [t] is not a constant. OPA uses this value as
 * a static key of the type of an object. A set is an array, and a key of an object that is not a string is its JSON text.
 */
@Rego4kVolatile fun constantKey(t: Term): Value? = constantKeys(t)

/** The function of [constantKey]. It is deep-recursive, so a deep term does not overflow the stack. */
private val constantKeys = DeepRecursiveFunction<Term, Value?> { t ->
    when (t) {
        is Scalar -> t.value
        is ArrayTerm -> Arr(t.items.map { callRecursive(it) ?: return@DeepRecursiveFunction null })
        is SetTerm -> Arr(t.items.sortedWith(::compareTerms).map { callRecursive(it) ?: return@DeepRecursiveFunction null })
        is ObjectTerm -> Obj(t.entries.map { (k, v) ->
            (callRecursive(k)?.let { if (it is Str) it else Str(jsonText(it)) } ?: return@DeepRecursiveFunction null) to
                (callRecursive(v) ?: return@DeepRecursiveFunction null)
        })
        else -> null
    }
}

/** [v] as Go's `encoding/json` writes it:without spaces, with sorted keys, and with `<`, `>` and `&` escaped. */
private fun jsonText(v: Value): String = jsonTexts(v)

/** The function of [jsonText]. It is deep-recursive, so a deep value does not overflow the stack. */
private val jsonTexts = DeepRecursiveFunction<Value, String> { v ->
    when (v) {
        is Str -> buildString {
            append('"')
            for (c in v.value) when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                c == '\t' -> append("\\t")
                c == '\b' -> append("\\b")
                c == '\u000c' -> append("\\f")
                c < ' ' || c in "<>&\u2028\u2029" -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
            append('"')
        }
        is Arr -> v.items.map { callRecursive(it) }.joinToString(",", "[", "]")
        is Obj -> v.entries.map { (k, x) -> callRecursive(k) + ":" + callRecursive(x) }.joinToString(",", "{", "}")
        is Num -> v.text
        // `null` and the booleans. The constant key has no sets.
        else -> v.toString()
    }
}
