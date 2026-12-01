package rego4k.stdlib.objects

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.types.ArrayType
import rego4k.types.ObjectType
import rego4k.builtins.*
import rego4k.encodings.*
import java.math.BigDecimal
import rego4k.values.*
import rego4k.stdlib.regex.RegexCache

/**
 * A JSON Schema validator for drafts 4 to 7. It reports errors in the same shape as gojsonschema.
 * It compiles the `pattern` and `patternProperties` regexes with [regexes].
 */
internal class JsonSchema(private val regexes: RegexCache) {
    class SchemaError(msg: String) : Exception(msg)

    private val primitive = listOf("array", "boolean", "integer", "number", "null", "object", "string")

    /** gojsonschema's check of a whole schema: it must be an object or a boolean. */
    private fun checkRoot(s: Value) {
        if (s !is Obj && s !is Bool) throw SchemaError("schema is invalid")
        checkSchema(s)
    }

    private fun checkSchema(s: Value) {
        when (s) {
            is Obj -> {
                when (val t = s["type"]) {
                    is Str -> checkType(t.value)
                    is Arr -> t.items.forEach { checkType((it as? Str)?.value ?: throw SchemaError("type must be a string or array of strings")) }
                    null -> {}
                    // The words of gojsonschema, which swaps "expected" and "given" here.
                    else -> throw SchemaError("Invalid type. Expected: type, given: string/Array Of Strings")
                }
                for ((k, v) in s.entries) {
                    when ((k as? Str)?.value) {
                        "pattern" -> if (v is Str && !isValidRegex(v.value)) throw SchemaError("pattern must be a valid regex")
                        "patternProperties" -> (v as? Obj)?.entries?.forEach {
                            val regex = (it.key as Str).value
                            if (!isValidRegex(regex)) throw SchemaError("Invalid regex pattern '$regex'")
                            checkSchema(it.value)
                        }
                        "properties", "definitions", "\$defs", "dependencies" -> (v as? Obj)?.entries?.forEach { checkSchema(it.value) }
                        "items" -> if (v is Arr) v.items.forEach { checkSchema(it) } else checkSchema(v)
                        "allOf", "anyOf", "oneOf" -> (v as? Arr)?.items?.forEach { checkSchema(it) }
                        "not", "additionalProperties", "additionalItems", "if", "then", "else", "contains", "propertyNames" -> checkSchema(v)
                    }
                }
            }
            is Bool -> {}
            else -> throw SchemaError("Invalid type. Expected: object, given: ${s.typeName}")
        }
    }

    private fun isValidRegex(pattern: String) = try { regexes.compile(pattern); true } catch (e: BuiltinException) { false }

    private fun checkType(t: String) {
        if (t !in primitive) throw SchemaError("has a primitive type that is NOT VALID -- given: /$t/ Expected valid values are:[array boolean integer number null object string]")
    }

    data class Err(val field: String, val type: String, val desc: String)

    private fun goType(v: Value): String = when (v) {
        is Null -> "null"
        is Bool -> "boolean"
        is Num -> if (v.isInteger) "integer" else "number"
        is Str -> "string"
        is Arr, is SetV -> "array"
        is Obj -> "object"
    }

    private fun typeMatches(t: String, v: Value) = when (t) {
        "integer" -> v is Num && v.isInteger
        "number" -> v is Num
        else -> goType(v) == t
    }

    private fun fmtNum(d: BigDecimal) = Num.format(d)

    fun validate(root: Value, doc: Value): List<Err> {
        val errs = ArrayList<Err>()
        fun resolve(ref: String): Value {
            if (!ref.startsWith("#")) throw SchemaError("unsupported \$ref $ref")
            var cur: Value = root
            for (seg in ref.removePrefix("#").split('/').filter { it.isNotEmpty() }) {
                cur = (cur as? Obj)?.get(seg.replace("~1", "/").replace("~0", "~")) ?: throw SchemaError("unresolved \$ref $ref")
            }
            return cur
        }
        fun go(s: Value, v: Value, field: String, out: MutableList<Err>) {
            if (s is Bool) { if (!s.value) out += Err(field, "false", "False always fails validation"); return }
            if (s !is Obj) return
            (s["\$ref"] as? Str)?.let { go(resolve(it.value), v, field, out); return }
            val types = when (val t = s["type"]) { is Str -> listOf(t.value); is Arr -> t.items.map { (it as Str).value }; else -> null }
            if (types != null && types.none { typeMatches(it, v) }) {
                out += Err(field, "invalid_type", "Invalid type. Expected: ${types.joinToString("|")}, given: ${goType(v)}")
                return
            }
            s["enum"]?.let { e -> if (e is Arr && v !in e.items) out += Err(field, "enum", "$field must be one of the following: ${e.items.joinToString(", ") { JsonWriter.write(it).toString() }}") }
            s["const"]?.let { c -> if (c != v) out += Err(field, "const", "$field does not match: ${JsonWriter.write(c)}") }
            fun sub(name: String) = if (field == "(Root)") name else "$field.$name"
            when (v) {
                is Obj -> {
                    (s["required"] as? Arr)?.items?.forEach { r -> val n = (r as Str).value; if (v[n] == null) out += Err(field, "required", "$n is required") }
                    val props = s["properties"] as? Obj
                    val patterns = (s["patternProperties"] as? Obj)?.entries?.map { regexes.compile((it.key as Str).value) to it.value } ?: emptyList()
                    for ((k, x) in v.entries) {
                        val name = (k as? Str)?.value ?: k.toString()
                        var matched = false
                        props?.get(name)?.let { matched = true; go(it, x, sub(name), out) }
                        for ((p, ps) in patterns) if (p.find(name, 0) != null) { matched = true; go(ps, x, sub(name), out) }
                        if (!matched) when (val ap = s["additionalProperties"]) {
                            Bool.FALSE -> out += Err(field, "additional_property_not_allowed", "Additional property $name is not allowed")
                            is Obj -> go(ap, x, sub(name), out)
                            else -> {}
                        }
                    }
                    (s["minProperties"] as? Num)?.let { if (v.size < it.value.toInt()) out += Err(field, "array_min_properties", "Must have at least ${it} properties") }
                    (s["maxProperties"] as? Num)?.let { if (v.size > it.value.toInt()) out += Err(field, "array_max_properties", "Must have at most ${it} properties") }
                }
                is Arr -> {
                    when (val items = s["items"]) {
                        is Arr -> v.items.forEachIndexed { i, x -> if (i < items.size) go(items[i], x, sub("$i"), out) else (s["additionalItems"])?.let { ai -> if (ai == Bool.FALSE) out += Err(field, "array_no_additional_items", "No additional items allowed on array") else go(ai, x, sub("$i"), out) } }
                        null -> {}
                        else -> v.items.forEachIndexed { i, x -> go(items, x, sub("$i"), out) }
                    }
                    (s["minItems"] as? Num)?.let { if (v.size < it.value.toInt()) out += Err(field, "array_min_items", "Array must have at least $it items") }
                    (s["maxItems"] as? Num)?.let { if (v.size > it.value.toInt()) out += Err(field, "array_max_items", "Array must have at most $it items") }
                    if (s["uniqueItems"] == Bool.TRUE) {
                        loop@ for (i in v.items.indices) for (j in i + 1 until v.size) if (v[i] == v[j]) {
                            out += Err(field, "unique", "array items[$i,$j] must be unique"); break@loop
                        }
                    }
                }
                is Str -> {
                    val len = v.value.codePointCount(0, v.value.length)
                    (s["minLength"] as? Num)?.let { if (len < it.value.toInt()) out += Err(field, "string_gte", "String length must be greater than or equal to $it") }
                    (s["maxLength"] as? Num)?.let { if (len > it.value.toInt()) out += Err(field, "string_lte", "String length must be less than or equal to $it") }
                    (s["pattern"] as? Str)?.let { if (regexes.compile(it.value).find(v.value, 0) == null) out += Err(field, "pattern", "Does not match pattern '${it.value}'") }
                }
                is Num -> {
                    val n = v.value
                    (s["minimum"] as? Num)?.let { if (n < it.value) out += Err(field, "number_gte", "Must be greater than or equal to ${fmtNum(it.value)}") }
                    (s["maximum"] as? Num)?.let { if (n > it.value) out += Err(field, "number_lte", "Must be less than or equal to ${fmtNum(it.value)}") }
                    (s["exclusiveMinimum"] as? Num)?.let { if (n <= it.value) out += Err(field, "number_gt", "Must be greater than ${fmtNum(it.value)}") }
                    (s["exclusiveMaximum"] as? Num)?.let { if (n >= it.value) out += Err(field, "number_lt", "Must be less than ${fmtNum(it.value)}") }
                    (s["multipleOf"] as? Num)?.let { if (n.remainder(it.value).signum() != 0) out += Err(field, "multiple_of", "Must be a multiple of ${fmtNum(it.value)}") }
                }
                else -> {}
            }
            (s["allOf"] as? Arr)?.let { all -> val sub = ArrayList<Err>(); all.items.forEach { go(it, v, field, sub) }; if (sub.isNotEmpty()) { out += sub; out += Err(field, "number_all_of", "Must validate all the schemas (allOf)") } }
            (s["anyOf"] as? Arr)?.let { any -> if (any.items.none { x -> ArrayList<Err>().also { go(x, v, field, it) }.isEmpty() }) out += Err(field, "number_any_of", "Must validate at least one schema (anyOf)") }
            (s["oneOf"] as? Arr)?.let { one -> if (one.items.count { x -> ArrayList<Err>().also { go(x, v, field, it) }.isEmpty() } != 1) out += Err(field, "number_one_of", "Must validate one and only one schema (oneOf)") }
            s["not"]?.let { n -> if (ArrayList<Err>().also { go(n, v, field, it) }.isEmpty()) out += Err(field, "number_not", "Must not validate the schema (not)") }
        }
        go(root, doc, "(Root)", errs)
        return errs
    }

    /** OPA's `astValueToJSONSchemaLoader`: a JSON string, an object or an array. */
    private fun asValue(v: Value): Value = when (v) {
        is Str -> try { JsonReader.parse(v.value) } catch (e: JsonReader.JsonError) { throw SchemaError("invalid JSON string") }
        is Obj, is Arr -> v
        else -> throw SchemaError("wrong type, expected string or object")
    }

    val all = listOf(
        Builtin("json.verify_schema", Type.function("schema" to Type.anyOf(ScalarType.STRING, Type.objectOf(Type.ANY, Type.ANY)), result = "output" to ArrayType(listOf(ScalarType.BOOLEAN, Type.anyOf(ScalarType.NULL, ScalarType.STRING)), null))) { args ->
            try { checkRoot(asValue(args[0])); Arr(listOf(Bool.TRUE, Null)) } catch (e: SchemaError) { Arr(listOf(Bool.FALSE, Str("jsonschema: ${e.message}"))) }
        },
        Builtin("json.match_schema", Type.function("document" to Type.anyOf(ScalarType.STRING, Type.objectOf(Type.ANY, Type.ANY)), "schema" to Type.anyOf(ScalarType.STRING, Type.objectOf(Type.ANY, Type.ANY)), result = "output" to ArrayType(listOf(ScalarType.BOOLEAN, Type.arrayOf(ObjectType(listOf(Str("desc") to ScalarType.STRING, Str("error") to ScalarType.STRING, Str("field") to ScalarType.STRING, Str("type") to ScalarType.STRING), null))), null))) { args ->
            val errs = try {
                val doc = asValue(args[0])
                val schema = asValue(args[1])
                checkRoot(schema)
                validate(schema, doc)
            } catch (e: SchemaError) { throw BuiltinException(e.message ?: "invalid schema") }
            Arr(listOf(Bool(errs.isEmpty()), Arr(errs.map { e ->
                Obj.of("error" to Str("${e.field}: ${e.desc}"), "desc" to Str(e.desc), "field" to Str(e.field), "type" to Str(e.type))
            })))
        },
    )
}
