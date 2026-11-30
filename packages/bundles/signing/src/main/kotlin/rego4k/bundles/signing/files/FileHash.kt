package rego4k.bundles.signing.files

import rego4k.Rego
import rego4k.bundles.errors.BundleException
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.values.*

/**
 * The digest of a file of a bundle, as OPA computes it for a signature.
 * - A structured file (`data.json`, `data.yaml`, `data.yml` or `.manifest`) is parsed. The digest is of its canonical
 *   JSON form: object keys in order, no whitespace, no HTML escapes, and each number with its original text.
 *   Thus a change to the whitespace or the key order of a JSON file does not change the digest.
 * - Each other file is hashed as its bytes.
 *
 * ```
 * data.json: { "b": 1.0,  "a": [true] }   is hashed as   {"a":[true],"b":1.0}
 * ```
 * A YAML file needs the `yaml.unmarshal` builtin in [rego].
 */
fun fileDigest(path: String, content: ByteArray, algorithm: HashAlgorithm, rego: Rego): ByteArray {
    val bytes = if (isStructured(path)) canonical(parse(path, String(content), rego)).toByteArray() else content
    return algorithm.digest().digest(bytes)
}

/** The hex form of a digest, with lowercase digits. */
fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

private fun isStructured(path: String) = path.substringAfterLast('/') in setOf("data.json", "data.yaml", "data.yml", ".manifest")

private fun parse(path: String, text: String, rego: Rego): Value = try {
    if (path.endsWith(".yaml") || path.endsWith(".yml")) {
        rego.compileModules(emptyList()).eval("yaml.unmarshal(input)", Str(text)) ?: throw BundleException("$path is not valid YAML")
    } else {
        JsonReader.parse(text)
    }
} catch (e: JsonReader.JsonError) {
    throw BundleException("$path is not valid JSON: ${e.message}", e)
}

/** The canonical JSON form of [v]. A number keeps its original text, as Go's `json.Number` does. */
private fun canonical(v: Value, sb: StringBuilder = StringBuilder()): String {
    when (v) {
        is Num -> sb.append(v.text ?: Num.format(v.value))
        is Arr -> { sb.append('['); v.items.forEachIndexed { i, x -> if (i > 0) sb.append(','); canonical(x, sb) }; sb.append(']') }
        is Obj -> {
            sb.append('{')
            v.entries.forEachIndexed { i, (k, x) ->
                if (i > 0) sb.append(',')
                JsonWriter.quote(JsonWriter.keyString(k), sb, escapeHtml = false)
                sb.append(':')
                canonical(x, sb)
            }
            sb.append('}')
        }
        else -> JsonWriter.write(v, sb, escapeHtml = false)
    }
    return sb.toString()
}
