package rego4k.stdlib.objects

import rego4k.stdlib.objects.JsonSchema.SchemaError
import rego4k.values.*
import java.net.URLDecoder
import rego4k.optins.Rego4kVolatile

/**
 * The checks that gojsonschema makes when it compiles the schema [root] (`parseSchema` in `schema.go`), with its
 * messages. [isValidRegex] tells if a `pattern` or a key of `patternProperties` is a valid regex.
 *
 * The checks examine the keywords of each schema in the order of gojsonschema, and stop at the first error.
 * gojsonschema iterates the entries of `definitions`, `properties`, `patternProperties` and `dependencies` in the
 * random order of a Go map. Thus if two entries are not valid, its error can change from run to run. This parser
 * examines the entries in the order of their keys.
 */
@Rego4kVolatile class JsonSchemaParser(private val root: Value, private val isValidRegex: (String) -> Boolean) {
    /** The `$ref` values that the parser examined. As in gojsonschema, it examines the target of a `$ref` one time. */
    private val parsedRefs = HashSet<String>()

    /** Examines [root], or throws a [SchemaError] with the message of gojsonschema. */
    fun parse() = parseSchema(root to draftOf(root))

    /**
     * Examines a schema and its subschemas. It is deep-recursive, so a chain of 10000 `$ref` values does not overflow
     * the stack.
     */
    private val parseSchema = DeepRecursiveFunction<Pair<Value, Int>, Unit> { (node, draft) -> schema(node, draft) }

    private suspend fun DeepRecursiveScope<Pair<Value, Int>, Unit>.schema(node: Value, draft: Int) {
        if (draft >= DRAFT6 && node is Bool) return
        val m = node as? Obj ?: throw SchemaError("Expected: Valid Schema, given: Invalid JSON")
        string(m, if (draft == DRAFT4 || draft == HYBRID && m["id"] != null) "id" else "\$id")
        m["definitions"]?.let { definitions ->
            val schemas = definitions as? Obj ?: throw invalidType("Array Of Schemas", "definitions")
            for (v in schemas.entries.map { it.value }) {
                if (v !is Bool && v !is Obj) throw invalidType("Array Of Schemas", "definitions")
                callRecursive(v to draft)
            }
        }
        string(m, "title")
        string(m, "description")
        val ref = string(m, "\$ref")
        if (ref != null && parsedRefs.add(ref)) {
            val target = resolveRef(root, ref)
            if (target !is Bool && target !is Obj) throw SchemaError("Valid Schema must be of type object")
            return callRecursive(target to draft)
        }
        m["type"]?.let(::parseTypes)
        m["properties"]?.let { properties ->
            val schemas = properties as? Obj ?: throw SchemaError("Properties must be of type object")
            schemas.entries.forEach { callRecursive(it.value to draft) }
        }
        m["additionalProperties"]?.let { if (it is Obj) callRecursive(it to draft) else if (it !is Bool) throw invalidType("boolean/Valid Schema", "additionalProperties") }
        m["patternProperties"]?.let { patterns ->
            val schemas = patterns as? Obj ?: throw invalidType("Valid Schema", "patternProperties")
            for ((k, v) in schemas.entries) {
                val pattern = (k as Str).value
                if (!isValidRegex(pattern)) throw SchemaError("Invalid regex pattern '$pattern'")
                callRecursive(v to draft)
            }
        }
        if (draft >= DRAFT6) m["propertyNames"]?.let { if (it is Bool || it is Obj) callRecursive(it to draft) else throw invalidType("Valid Schema", "patternProperties") }
        m["dependencies"]?.let { parseDependencies(it, draft) }
        m["items"]?.let { items ->
            when (items) {
                is Arr -> items.items.forEach { if (it is Bool || it is Obj) callRecursive(it to draft) else throw invalidType("Valid Schema/Array Of Schemas", "items") }
                is Bool, is Obj -> callRecursive(items to draft)
                else -> throw invalidType("Valid Schema/Array Of Schemas", "items")
            }
        }
        m["additionalItems"]?.let { if (it is Obj) callRecursive(it to draft) else if (it !is Bool) throw invalidType("boolean/Valid Schema", "additionalItems") }
        m["multipleOf"]?.let { if ((it as? Num ?: throw invalidType("Number", "multipleOf")).value.signum() <= 0) throw SchemaError("multipleOf must be strictly greater than 0") }
        for (key in listOf("minimum", "maximum")) m[key]?.let { if (it !is Num) throw SchemaError("$key must be of a Number") }
        parseExclusive(m, "exclusiveMinimum", "minimum", draft)
        parseExclusive(m, "exclusiveMaximum", "maximum", draft)
        parseRange(m, "minLength", "maxLength")
        val pattern = string(m, "pattern")
        if (pattern != null && !isValidRegex(pattern)) throw SchemaError("pattern must be a valid regex")
        string(m, "format")
        parseRange(m, "minProperties", "maxProperties")
        parseUnique(m, "required") { if (it !is Str) throw invalidType("string", "required") }
        integer(m, "minItems")
        integer(m, "maxItems")
        m["uniqueItems"]?.let { if (it !is Bool) throw SchemaError("uniqueItems must be of a boolean") }
        if (draft >= DRAFT6) m["contains"]?.let { callRecursive(it to draft) }
        parseUnique(m, "enum") {}
        for (key in listOf("oneOf", "anyOf", "allOf")) array(m, key)?.forEach { callRecursive(it to draft) }
        val subschemas = if (draft >= DRAFT7) listOf("not", "if", "then", "else") else listOf("not")
        for (key in subschemas) m[key]?.let { if (it is Bool || it is Obj) callRecursive(it to draft) else throw SchemaError("$key must be of an object") }
    }

    private fun parseTypes(types: Value) {
        val names = when (types) {
            is Str -> listOf(types)
            is Arr -> types.items
            else -> throw invalidType("type", "string/Array Of Strings")
        }
        val seen = HashSet<String>()
        for (t in names) {
            // The words of gojsonschema, which swaps "expected" and "given" here.
            val name = (t as? Str)?.value ?: throw invalidType("type", "string/Array Of Strings")
            if (name !in PRIMITIVES) {
                throw SchemaError("has a primitive type that is NOT VALID -- given: /$name/ Expected valid values are:[${PRIMITIVES.joinToString(" ")}]")
            }
            if (!seen.add(name)) throw SchemaError("$name type is duplicated")
        }
    }

    private suspend fun DeepRecursiveScope<Pair<Value, Int>, Unit>.parseDependencies(dependencies: Value, draft: Int) {
        val entries = dependencies as? Obj ?: throw SchemaError("dependencies must be of type object")
        for (v in entries.entries.map { it.value }) {
            when (v) {
                is Arr -> if (v.items.any { it !is Str }) throw SchemaError("Dependency must be of type Schema Or Array Of Strings")
                is Bool, is Obj -> callRecursive(v to draft)
                else -> throw SchemaError("Dependency must be of type Schema Or Array Of Strings")
            }
        }
    }

    /**
     * `exclusiveMinimum` or `exclusiveMaximum` ([key]). In draft 4 it is a boolean that needs [limit]. From draft 6, it
     * is a number. The default draft of gojsonschema accepts both.
     */
    private fun parseExclusive(m: Obj, key: String, limit: String, draft: Int) {
        val v = m[key] ?: return
        val expected = when (draft) {
            DRAFT4 -> "boolean"
            HYBRID -> "boolean/number"
            else -> "number"
        }
        val ok = when (draft) {
            DRAFT4 -> v is Bool
            HYBRID -> v is Bool || v is Num
            else -> v is Num
        }
        if (!ok) throw invalidType(expected, key)
        if (v is Bool && m[limit] == null) throw SchemaError("$key cannot be used without $limit")
    }

    /** `minLength` and `maxLength`, or `minProperties` and `maxProperties`: integers, the minimum not greater. */
    private fun parseRange(m: Obj, min: String, max: String) {
        val low = integer(m, min)
        val high = integer(m, max)
        if (low != null && high != null && low > high) throw SchemaError("$min cannot be greater than $max")
    }

    /** `required` or `enum` ([key]): an array whose items are unique. [check] examines each item. */
    private fun parseUnique(m: Obj, key: String, check: (Value) -> Unit) {
        val seen = HashSet<Value>()
        for (item in array(m, key) ?: return) {
            check(item)
            if (!seen.add(item)) throw SchemaError("$key items must be unique")
        }
    }

    /**
     * The integer at [key], or null if [m] does not have it. As gojsonschema does (`mustBeInteger`), it reads the
     * text of the number as an int64, so `1.0` and `1e2` are not integers.
     */
    private fun integer(m: Obj, key: String): Long? {
        val v = m[key] ?: return null
        val n = (v as? Num)?.text?.toLongOrNull() ?: throw SchemaError("$key must be of an integer")
        if (n < 0) throw SchemaError("$key must be greater than or equal to 0")
        return n
    }

    private fun array(m: Obj, key: String): List<Value>? =
        m[key]?.let { (it as? Arr ?: throw SchemaError("$key must be of an array")).items }

    private fun string(m: Obj, key: String): String? =
        m[key]?.let { (it as? Str ?: throw invalidType("string", key)).value }

    private fun invalidType(expected: String, given: String) = SchemaError("Invalid type. Expected: $expected, given: $given")

    private companion object {
        const val DRAFT4 = 4
        const val DRAFT6 = 6
        const val DRAFT7 = 7

        /** gojsonschema's default draft, which accepts the keywords of all drafts. */
        const val HYBRID = Int.MAX_VALUE

        val PRIMITIVES = listOf("array", "boolean", "integer", "number", "null", "object", "string")

        val DRAFTS = mapOf(
            "http://json-schema.org/draft-04/schema" to DRAFT4,
            "http://json-schema.org/draft-06/schema" to DRAFT6,
            "http://json-schema.org/draft-07/schema" to DRAFT7,
        )

        /** The draft that the `$schema` of [root] names (`parseSchemaURL`). A schema must be an object or a boolean. */
        fun draftOf(root: Value): Int {
            if (root is Bool) return HYBRID
            val m = root as? Obj ?: throw SchemaError("schema is invalid")
            val url = m["\$schema"]?.let { it as? Str ?: throw SchemaError("\$schema must be of type string") } ?: return HYBRID
            return DRAFTS[url.value.removeSuffix("#")] ?: HYBRID
        }
    }
}

/**
 * The part of [root] that the `$ref` value [ref] names, as gojsonschema finds it in the same document:
 * - A fragment that starts with `/` is a JSON pointer, with gojsonpointer's errors. Another fragment names [root].
 * - A ref without a scheme and with a path must be canonical. rego4k does not load a schema from the network.
 */
@Rego4kVolatile fun resolveRef(root: Value, ref: String): Value {
    if (!ref.startsWith("#") && ref.isNotEmpty()) {
        if ("://" in ref) throw SchemaError("unsupported \$ref $ref")
        throw SchemaError("Reference /${ref.removePrefix("/")} must be canonical")
    }
    val raw = ref.removePrefix("#")
    val fragment = try { URLDecoder.decode(raw.replace("+", "%2B"), Charsets.UTF_8) } catch (e: IllegalArgumentException) { raw }
    if (!fragment.startsWith("/")) return root
    var cur = root
    for (token in fragment.substring(1).split('/').map { it.replace("~1", "/").replace("~0", "~") }) {
        cur = when (cur) {
            is Obj -> cur[token] ?: throw SchemaError("Object has no key '$token'")
            is Arr -> {
                val i = token.toIntOrNull() ?: throw SchemaError("Invalid array index '$token'")
                cur.items.getOrNull(i) ?: throw SchemaError("Out of bound array[0,${cur.size}] index '$i'")
            }
            else -> throw SchemaError("Invalid token reference '$token'")
        }
    }
    return cur
}
