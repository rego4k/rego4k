package rego4k.bundles.signing

import rego4k.bundles.errors.BundleException
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.values.*

/**
 * The content of `.signatures.json`: the signed [tokens], and the name of the signer [plugin]. OPA's JWT signer has the
 * name `_default`. An empty plugin also means OPA's JWT signer.
 * ```
 * {"signatures": ["eyJhbGciOiJSUzI1NiIs..."], "plugin": "my_signer"}
 * ```
 */
internal class Signatures(val tokens: List<String>, val plugin: String) {
    fun text(): String {
        val value = Obj.of("signatures" to Arr(tokens.map { Str(it) }))
        return JsonWriter.pretty(if (plugin.isEmpty()) value else value.with(Str("plugin"), Str(plugin)), "", " ")
    }

    companion object {
        fun parse(text: String): Signatures {
            val value = try {
                JsonReader.parse(text) as? Obj
            } catch (e: JsonReader.JsonError) {
                throw BundleException("${SignedBundle.SIGNATURES_FILE} is not valid JSON: ${e.message}", e)
            } ?: throw BundleException("${SignedBundle.SIGNATURES_FILE} is not a JSON object")
            val tokens = (value["signatures"] as? Arr ?: Arr.EMPTY).map { (it as? Str)?.value ?: throw BundleException("a signature must be a string") }
            return Signatures(tokens, (value["plugin"] as? Str)?.value ?: "")
        }
    }
}
