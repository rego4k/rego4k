package rego4k.bundles.signing

import rego4k.bundles.errors.BundleException
import rego4k.bundles.gojson.GoStruct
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
        /**
         * The signatures in [text], as OPA reads them into its Go struct (see [GoStruct]).
         * Null if [text] sets no `signatures` and no `plugin`, for example `{}` or `null`. OPA then reads the bundle as unsigned.
         */
        fun parse(text: String): Signatures? = try {
            val struct = GoStruct.of(JsonReader.parseFirst(text), "bundle.SignaturesConfig")
            val tokens = struct.strings("signatures")
            val plugin = struct.string("plugin").orEmpty()
            if (tokens == null && plugin.isEmpty()) null else Signatures(tokens.orEmpty(), plugin)
        } catch (e: JsonReader.JsonError) {
            throw BundleException("bundle load failed on signatures decode: ${e.message}", e)
        } catch (e: BundleException) {
            throw BundleException("bundle load failed on signatures decode: ${e.message}", e)
        }
    }
}
