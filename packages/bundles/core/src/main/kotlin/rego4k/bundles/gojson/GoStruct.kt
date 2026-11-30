package rego4k.bundles.gojson

import rego4k.bundles.errors.BundleException
import rego4k.values.*

/**
 * A JSON object that Go's `encoding/json` reads into a struct. OPA reads `.manifest`, `.signatures.json`
 * and the payload of a bundle signature in this way:
 * - A key selects the field with the same name, without case: `Files` and `FILES` select the field `files`.
 *   If two keys select one field, the key that comes last in the order of the [Obj] counts.
 * - A key that selects no field has no effect. A `null` value is the same as no key.
 * - A value of the wrong type causes a [BundleException], with the message of Go.
 *
 * Each function gives the value of a field, or null if the object does not set it.
 * [path] is the place of the object in the error messages, for example `Manifest` or `Manifest.wasm.0`.
 *
 * ```
 * GoStruct.of(JsonReader.parse("""{"Revision": "r1", "roots": "authz"}"""), "bundle.Manifest").run {
 *     string("revision")   // "r1"
 *     strings("roots")     // BundleException: json: cannot unmarshal string into Go struct field Manifest.roots of type []string
 * }
 * ```
 */
class GoStruct private constructor(private val obj: Obj, private val path: String) {
    fun string(field: String): String? = value(field)?.let { it as? Str ?: throw mismatch(it, field, "string") }?.value

    fun bool(field: String): Boolean? = value(field)?.let { it as? Bool ?: throw mismatch(it, field, "bool") }?.value

    /** A field of the Go type [goType]: `int` or `int64`. The number must be an integer, in the range of 64 bits. */
    fun int(field: String, goType: String): Long? = value(field)?.let { int(it, field, goType) }

    fun strings(field: String): List<String>? = array(field, "[]string")?.items?.mapIndexed { i, item ->
        (item as? Str ?: throw mismatch(item, "$field.$i", "string", isField = false)).value
    }

    /** A field of the Go type `map[string]interface {}`: any JSON object. */
    fun obj(field: String): Obj? = value(field)?.let { it as? Obj ?: throw mismatch(it, field, "map[string]interface {}") }

    /** A field of the Go type `map[string]int`. */
    fun ints(field: String): Map<String, Long>? = value(field)?.let { value ->
        val o = value as? Obj ?: throw mismatch(value, field, "map[string]int")
        o.entries.associate { (k, v) -> (k as Str).value.let { key -> key to int(v, "$field.${pointer(key)}", "int") } }
    }

    /** A field of the Go type `[]<goType>`, where [goType] is a struct, for example `bundle.FileInfo`. */
    fun structs(field: String, goType: String): List<GoStruct>? = array(field, "[]$goType")?.items?.mapIndexed { i, item ->
        GoStruct(item as? Obj ?: throw mismatch(item, "$field.$i", goType, isField = false), "$path.$field.$i")
    }

    private fun array(field: String, goType: String): Arr? = value(field)?.let { it as? Arr ?: throw mismatch(it, field, goType) }

    private fun value(field: String): Value? =
        obj.entries.lastOrNull { (k, _) -> (k as Str).value.equals(field, ignoreCase = true) }?.value?.takeIf { it != Null }

    private fun int(value: Value, field: String, goType: String): Long {
        val num = value as? Num ?: throw mismatch(value, field, goType)
        val text = num.text ?: num.toString()
        return text.takeIf { it.matches(Regex("-?[0-9]+")) }?.toLongOrNull() ?: throw mismatch(value, field, goType, kind = "number $text")
    }

    /**
     * Go's message for a value of the wrong type. A struct field has the prefix `Go struct field`.
     * An item of an array has no prefix.
     */
    private fun mismatch(value: Value, field: String, goType: String, isField: Boolean = true, kind: String = kind(value)) =
        BundleException("json: cannot unmarshal $kind into ${if (isField) "Go struct field " else ""}$path.$field of type $goType")

    companion object {
        /**
         * The struct of the Go type [type], for example `bundle.Manifest`, in [value].
         * [value] must be an object or `null`. As in Go, `null` sets no field.
         */
        fun of(value: Value, type: String): GoStruct {
            val obj = if (value == Null) Obj.EMPTY else value as? Obj ?: throw BundleException("json: cannot unmarshal ${kind(value)} into Go value of type $type")
            return GoStruct(obj, type.substringAfter('.'))
        }

        /** The name of the JSON type of [value] in Go's messages. */
        private fun kind(value: Value) = when (value) {
            is Str -> "string"
            is Num -> "number"
            is Bool -> "bool"
            is Arr -> "array"
            else -> "object"
        }

        /** A map key in a path of Go's messages, escaped as in a JSON pointer: `/` is `~1`. */
        private fun pointer(key: String) = key.replace("~", "~0").replace("/", "~1")
    }
}
