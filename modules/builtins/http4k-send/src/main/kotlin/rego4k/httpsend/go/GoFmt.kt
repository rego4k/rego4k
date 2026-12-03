package rego4k.httpsend.go

import rego4k.encodings.JsonWriter
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/** Go's `fmt` package, for the messages of `http.send`. */
@Rego4kVolatile object GoFmt {
    /**
     * The text of `fmt.Sprintf("%q", x)`, where `x` is the Go value of [v] that OPA's `ast.JSON` gives: a string for a
     * string, a `json.Number` for a number, a slice for an array or a set, and a map for an object. For example
     * `"1"` for the number 1, `%!q(bool=true)` for `true` and `map["a":"b"]` for `{"a": "b"}`.
     */
    fun quoteValue(v: Value): String = when (v) {
        is Str -> GoStrconv.quote(v.value)
        is Num -> GoStrconv.quote(v.text)
        is Bool -> "%!q(bool=${v.value})"
        is Null -> "%!q(<nil>)"
        is Arr -> v.items.joinToString(" ", "[", "]") { quoteValue(it) }
        is SetV -> v.joinToString(" ", "[", "]") { quoteValue(it) }
        is Obj -> v.entries.joinToString(" ", "map[", "]") { (k, x) -> "${GoStrconv.quote(jsonKey(k))}:${quoteValue(x)}" }
    }

    /** The key of a Go map for the object key [k]: the string, or the JSON text of a key that is not a string. */
    private fun jsonKey(k: Value): String = (k as? Str)?.value ?: JsonWriter.write(k).toString()
}
