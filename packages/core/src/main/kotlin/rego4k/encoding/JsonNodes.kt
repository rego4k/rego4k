package rego4k.encoding

import org.http4k.format.Json
import org.http4k.format.JsonType
import rego4k.*

// The conversion between the nodes of an http4k [Json] (Jackson, Gson, Moshi, ...) and [Value]s.
// The [Rego] API uses it for the documents that go in and come out. No JSON text is read or written here.

/** The [Value] of [node]. A string with an unpaired surrogate gets U+FFFD in its place, as in Go. */
fun <NODE> Json<NODE>.toValue(node: NODE): Value = when (typeOf(node)) {
    JsonType.Object -> Obj(fields(node).map { (k, v) -> Str(k) to toValue(v) })
    JsonType.Array -> Arr(elements(node).map { toValue(it) })
    JsonType.String -> Str(JsonReader.sanitize(text(node)))
    JsonType.Integer, JsonType.Number -> Num(decimal(node))
    JsonType.Boolean -> Bool(bool(node))
    JsonType.Null -> Null
}

/** The node of [v]. Sets become arrays. An object key that is not a string becomes its compact JSON text. */
fun <NODE> Json<NODE>.fromValue(v: Value): NODE = when (v) {
    is Null -> nullNode()
    is Bool -> boolean(v.value)
    is Num -> if (v.isInteger) number(v.value.toBigIntegerExact()) else number(v.value)
    is Str -> string(v.value)
    is Arr -> array(v.items.map { fromValue(it) })
    is SetV -> array(v.map { fromValue(it) })
    is Obj -> obj(v.entries.map { (k, x) -> (if (k is Str) k.value else JsonWriter.write(k).toString()) to fromValue(x) })
}
