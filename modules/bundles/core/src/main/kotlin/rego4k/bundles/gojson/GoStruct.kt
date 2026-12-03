package rego4k.bundles.gojson

import rego4k.bundles.errors.BundleException
import rego4k.encodings.JsonReader
import rego4k.values.*

/**
 * A JSON object that Go's `encoding/json` reads into a struct. OPA reads `.manifest`, `.signatures.json`
 * and the payload of a bundle signature in this way:
 * - A key selects the field with the same name, without case: `Files` and `FILES` select the field `files`.
 * - Go sets the field for each key in the order of the text. Thus if two keys select one field, the last key counts,
 *   and each of the two keys must have the type of the field.
 * - A key that selects no field has no effect.
 * - A `null` value sets a list, a map or a pointer to no value. It has no effect on a string, a bool or a number.
 * - A value of the wrong type is a type error, with the message of Go. The message has the key as the text has it.
 *   [read] throws the first type error in the text as a [BundleException].
 *
 * Each function gives the value of a field, or null if the object does not set it.
 * [path] is the place of the object in the error messages, for example `Manifest` or `Manifest.wasm.0`.
 *
 * ```
 * GoStruct.read("""{"Revision": "r1", "roots": "authz"}""", "bundle.Manifest") {
 *     string("revision")   // "r1"
 *     strings("roots")     // a type error: json: cannot unmarshal string into Go struct field Manifest.roots of type []string
 * }
 * ```
 *
 * The constructor is private, because the struct collects the type errors of [read] in a mutable list. `read` makes it.
 */
class GoStruct private constructor(
    private val members: List<Pair<String, GoJson>>,
    private val path: String,
    /** The type errors of the top struct and of each struct in it. [read] throws the first. */
    private val errors: MutableList<TypeError>,
) {
    fun string(field: String): String? = scalar(field, "string") { json, key -> (json.value as? Str ?: throw mismatch(json, key, "string")).value }

    fun bool(field: String): Boolean? = scalar(field, "bool") { json, key -> (json.value as? Bool ?: throw mismatch(json, key, "bool")).value }

    /** A field of the Go type [goType]: `int` or `int64`. The number must be an integer, in the range of 64 bits. */
    fun int(field: String, goType: String): Long? = scalar(field, goType) { json, key -> int(json, key, goType) }

    /** A field of the Go type `*int`. Unlike an `int`, a `null` value sets it to no value. Go's messages name its type `int`. */
    fun intPointer(field: String): Long? = collection(field) { json, key -> int(json, key, "int") }

    fun strings(field: String): List<String>? = collection(field) { json, key ->
        array(json, key, "[]string").mapIndexed { i, item -> (item.scalar() as? Str ?: throw mismatch(item, "$key.$i", "string", isField = false)).value }
    }

    /** A field of the Go type `map[string]interface {}`: any JSON object. */
    fun obj(field: String): Obj? = collection(field) { json, key -> (json as? GoJson.Object ?: throw mismatch(json, key, "map[string]interface {}")).value() as Obj }

    /** A field of the Go type `map[string]int`. */
    fun ints(field: String): Map<String, Long>? = collection(field) { json, key ->
        val o = json as? GoJson.Object ?: throw mismatch(json, key, "map[string]int")
        o.members.associate { (k, v) -> k to int(v, "$key.${pointer(k)}", "int") }
    }

    /** A field of the Go type `[]<goType>`, where [goType] is a struct, for example `bundle.FileInfo`. */
    fun structs(field: String, goType: String): List<GoStruct>? = collection(field) { json, key ->
        array(json, key, "[]$goType").mapIndexed { i, item ->
            GoStruct((item as? GoJson.Object ?: throw mismatch(item, "$key.$i", goType, isField = false)).members, "$path.$key.$i", errors)
        }
    }

    /** The members whose keys select [field], in the order of the text. */
    private fun members(field: String) = members.filter { (key, _) -> key.equals(field, ignoreCase = true) }

    /**
     * A field of the scalar Go type [goType]: a string, a bool or a number. [read] reads the value of each key, with the key.
     * The last key counts. A `null` value has no effect. A key with a type error has no effect, and [errors] gets the error.
     */
    private fun <T> scalar(field: String, goType: String, read: (GoJson.Scalar, String) -> T): T? {
        var result: T? = null
        for ((key, json) in members(field)) recordError {
            val scalar = json as? GoJson.Scalar ?: throw mismatch(json, key, goType)
            if (scalar.value != Null) result = read(scalar, key)
        }
        return result
    }

    /**
     * A field of a list, a map or a pointer Go type. [read] reads the value of each key, with the key.
     * The last key counts, also a `null` value. A key with a type error has no effect, and [errors] gets the error.
     */
    private fun <T> collection(field: String, read: (GoJson, String) -> T): T? {
        var result: T? = null
        for ((key, json) in members(field)) recordError { result = if (json.scalar() == Null) null else read(json, key) }
        return result
    }

    /** Runs [read]. If it finds a type error, [errors] gets the error. As Go does, the struct then reads the other keys. */
    private fun recordError(read: () -> Unit) {
        try {
            read()
        } catch (e: TypeError) {
            errors += e
        }
    }

    private fun array(json: GoJson, key: String, goType: String): List<GoJson> = (json as? GoJson.Array ?: throw mismatch(json, key, goType)).items

    private fun int(json: GoJson, field: String, goType: String): Long {
        val num = json.scalar() as? Num ?: throw mismatch(json, field, goType)
        return num.text.takeIf { it.matches(Regex("-?[0-9]+")) }?.toLongOrNull() ?: throw mismatch(json, field, goType, kind = "number ${num.text}")
    }

    /**
     * Go's type error for the value [json] in a field of the Go type [goType].
     * A struct field has the prefix `Go struct field`. An item of an array has no prefix.
     */
    private fun mismatch(json: GoJson, field: String, goType: String, isField: Boolean = true, kind: String = kind(json)) =
        TypeError(json.offset, "json: cannot unmarshal $kind into ${if (isField) "Go struct field " else ""}$path.$field of type $goType")

    /** A type error of Go, for the value at [offset] in the text. */
    private class TypeError(val offset: Int, message: String) : Exception(message)

    companion object {
        /**
         * Reads the struct of the Go type [type], for example `bundle.Manifest`, in the first JSON value of [text],
         * and gives the result of [fields] for it. The text after the value has no effect.
         * The value must be an object or `null`. As in Go, `null` sets no field.
         *
         * If the text is not valid JSON, this function throws a [JsonReader.JsonError]. If [fields] finds type errors,
         * this function throws the error that comes first in the text, as a [BundleException]. Go also reads all the keys,
         * and reports the first error in the text.
         */
        fun <T> read(text: String, type: String, fields: GoStruct.() -> T): T {
            val struct = when (val json = GoJson.parseFirst(text)) {
                is GoJson.Object -> GoStruct(json.members, type.substringAfter('.'), mutableListOf())
                else -> if (json.scalar() == Null) GoStruct(emptyList(), type.substringAfter('.'), mutableListOf())
                else throw BundleException("json: cannot unmarshal ${kind(json)} into Go value of type $type")
            }
            val result = struct.fields()
            struct.errors.minByOrNull { it.offset }?.let { throw BundleException(it.message.orEmpty()) }
            return result
        }

        private fun GoJson.scalar(): Value? = (this as? GoJson.Scalar)?.value

        /** The name of the JSON type of [json] in Go's messages. */
        private fun kind(json: GoJson) = when (json) {
            is GoJson.Object -> "object"
            is GoJson.Array -> "array"
            is GoJson.Scalar -> when (json.value) {
                is Str -> "string"
                is Num -> "number"
                is Bool -> "bool"
                else -> "object"
            }
        }

        /** A map key in a path of Go's messages, escaped as in a JSON pointer: `/` is `~1`. */
        private fun pointer(key: String) = key.replace("~", "~0").replace("/", "~1")
    }
}
