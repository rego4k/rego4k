@file:JvmName("Http4kJson")

package rego4k.http4k

import org.http4k.format.Json
import org.http4k.format.JsonType
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.values.*
import java.math.BigDecimal

// The conversion between the nodes of an http4k [Json] (Jackson, Gson, Moshi, Kondor, ...) and [Value]s.
// Use it at the edge of the application: convert the input and data to Values for [Rego], and the results back.
// The application's JSON library reads and writes the JSON text. Rego never sees it.
//
//     val input = Moshi.parseValue(body)
//     val result = policy.eval("data.authz.allow", input)?.let { Moshi.fromValue(it) }

/**
 * The [Value] of [node]. A string with an unpaired surrogate gets U+FFFD in its place, as in Go. An integer comes from
 * the JSON text of its node, because some formats cannot give an integer node as a decimal (Moshi throws an exception),
 * and the text keeps all the digits of a large integer.
 */
fun <NODE> Json<NODE>.toValue(node: NODE): Value = when (typeOf(node)) {
    JsonType.Object -> Obj(fields(node).map { (k, v) -> Str(k) to toValue(v) })
    JsonType.Array -> Arr(elements(node).map { toValue(it) })
    JsonType.String -> Str(JsonReader.sanitize(text(node)))
    JsonType.Integer -> Num(BigDecimal(compact(node)))
    JsonType.Number -> Num(decimal(node))
    JsonType.Boolean -> Bool(bool(node))
    JsonType.Null -> Null
}

/** The [Value] of the JSON text [text], as this [Json] parses it. See [toValue]. */
fun <NODE> Json<NODE>.parseValue(text: String): Value = toValue(parse(text))

/**
 * The node of [v]. Sets become arrays. An object key that is not a string becomes its compact JSON text.
 * An integer larger than a `Long` becomes a decimal node: some http4k formats change a `BigInteger` to a `Long`
 * without a check (Moshi gives a wrong number), but all of them keep a `BigDecimal` or change it to a `Double`.
 */
fun <NODE> Json<NODE>.fromValue(v: Value): NODE = when (v) {
    is Null -> nullNode()
    is Bool -> boolean(v.value)
    is Num -> when {
        !v.isInteger -> number(v.value)
        v.value.toBigIntegerExact().bitLength() < 64 -> number(v.value.toBigIntegerExact())
        else -> number(v.value.setScale(0)) // scale 0, so that the text has all the digits and no exponent
    }
    is Str -> string(v.value)
    is Arr -> array(v.items.map { fromValue(it) })
    is SetV -> array(v.map { fromValue(it) })
    is Obj -> obj(v.entries.map { (k, x) -> (if (k is Str) k.value else JsonWriter.write(k).toString()) to fromValue(x) })
}
