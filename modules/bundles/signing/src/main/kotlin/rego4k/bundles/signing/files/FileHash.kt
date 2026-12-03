package rego4k.bundles.signing.files

import rego4k.Rego
import rego4k.bundles.errors.BundleException
import rego4k.encodings.JsonReader
import rego4k.signing.encodings.CanonicalJson
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/**
 * The digest of a file of a bundle, as OPA computes it for a signature.
 * - A structured file (`data.json`, `data.yaml`, `data.yml` or `.manifest`) is parsed. The digest is of its canonical
 *   JSON form (see [CanonicalJson]). Thus a change to the whitespace or the key order of a JSON file does not change the digest.
 * - Each other file is hashed as its bytes.
 *
 * ```
 * data.json: { "b": 1.0,  "a": [true] }   is hashed as   {"a":[true],"b":1.0}
 * ```
 * A YAML file needs the `yaml.unmarshal` builtin in [rego].
 */
@OptIn(Rego4kVolatile::class)
fun fileDigest(path: String, content: ByteArray, algorithm: HashAlgorithm, rego: Rego): ByteArray {
    val bytes = if (isStructuredFile(path)) CanonicalJson.write(parse(path, String(content), rego)).toByteArray() else content
    return algorithm.digest().digest(bytes)
}

/** The hex form of a digest, with lowercase digits. */
fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

/**
 * True if OPA hashes the file at [path] in its canonical JSON form: `data.json`, `data.yaml`, `data.yml` or `.manifest`
 * in any directory. Else OPA hashes the bytes of the file.
 */
@Rego4kVolatile fun isStructuredFile(path: String): Boolean = path.substringAfterLast('/') in setOf("data.json", "data.yaml", "data.yml", ".manifest")

private fun parse(path: String, text: String, rego: Rego): Value = try {
    if (path.endsWith(".yaml") || path.endsWith(".yml")) {
        rego.compileModules(emptyList()).eval("yaml.unmarshal(input)", Str(text)) ?: throw BundleException("$path is not valid YAML")
    } else {
        JsonReader.parse(text)
    }
} catch (e: JsonReader.JsonError) {
    throw BundleException("$path is not valid JSON: ${e.message}", e)
}
