package rego4k.bundles.files

import rego4k.bundles.errors.BundleException
import rego4k.encodings.JsonReader
import rego4k.values.*

/**
 * The text of the `.manifest` file of a bundle: a JSON object, for example `{"revision": "r1", "roots": ["authz"]}`.
 * The bundle keeps the original text, so a bundle that rego4k writes again has the same manifest bytes.
 * A manifest that declares v0 Rego (`rego_version` or `file_rego_versions` with the value 0) causes a [BundleException].
 */
@JvmInline
value class Manifest(val text: String) {
    init {
        val value = value
        if (value["rego_version"] == Num.ZERO || (value["file_rego_versions"] as? Obj)?.entries?.any { it.value == Num.ZERO } == true) {
            throw BundleException("v0 Rego is not supported. rego4k supports only Rego v1")
        }
    }

    /** The `roots` of the manifest. If it has none, the bundle owns the whole data document: [Roots.ALL]. */
    val roots: Roots
        get() = (value["roots"] as? Arr)?.let { roots ->
            Roots(roots.map { root -> ((root as? Str)?.value ?: throw BundleException("a manifest root must be a string")).split('/').filter { it.isNotEmpty() } })
        } ?: Roots.ALL

    /** The manifest as a JSON object. */
    val value: Obj
        get() {
            val value = try {
                JsonReader.parse(text)
            } catch (e: JsonReader.JsonError) {
                throw BundleException("$FILE_NAME is not valid JSON: ${e.message}", e)
            }
            return value as? Obj ?: throw BundleException("$FILE_NAME is not a JSON object")
        }

    companion object {
        const val FILE_NAME = ".manifest"
    }
}
