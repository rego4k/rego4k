package rego4k.signing.verifier.inclusions

import rego4k.signing.verifier.Sha256
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * The source of a policy: the text of each `.rego` file and of the `.manifest` of its bundle, by the path in the bundle,
 * for example `authz/policy.rego` and `.manifest`. It does not hold the data files, the wasm modules or the examples.
 *
 * A signed decision always has the [sha256] of the source, and it can include the [files]. `Bundle.hash` covers all
 * the files of the bundle, also the data files, so a verifier cannot compute it from the source alone.
 */
data class PolicySource(val files: Map<String, String>) {
    /** The JSON object of the [files]: each path is a key, and its text is the value. */
    fun json(): Obj = Obj.of(*files.map { (path, text) -> path to Str(text) }.toTypedArray())

    /** The SHA-256 of the canonical JSON form of [json]. */
    val sha256: Sha256 get() = Sha256.of(json())

    companion object {
        /** The source in [json], an object of strings, or null if [json] is not such an object. */
        fun of(json: Value): PolicySource? {
            val files = (json as? Obj)?.entries?.map { (path, text) -> ((path as? Str)?.value ?: return null) to ((text as? Str)?.value ?: return null) }
            return files?.let { PolicySource(it.toMap()) }
        }
    }
}
