package rego4k.demo.bundles

import rego4k.encodings.JsonReader
import rego4k.server.bundles.HostedPolicy
import rego4k.values.Obj
import rego4k.values.Str

/**
 * What the pages of the demo tell about a bundle: its [title], a [description] of the use, and the path of its
 * [decision] in the Data API, for example `httpapi/authz/decision`. They are in the `metadata` of the `.manifest` of the
 * bundle, where OPA keeps the metadata of a bundle:
 *
 * ```json
 * {"roots": ["httpapi"], "metadata": {"title": "RBAC for an HTTP API", "description": "...", "decision": "httpapi/authz/decision"}}
 * ```
 */
class DemoMetadata(val title: String, val description: String, val decision: String) {
    /** The query of the [decision] for the debugger, for example `data.httpapi.authz.decision`. */
    val query: String get() = "data." + decision.replace('/', '.')

    companion object {
        /** The metadata in the manifest of the bundle of the [policy]. */
        fun of(policy: HostedPolicy): DemoMetadata {
            val manifest = policy.bundle.manifest ?: throw IllegalArgumentException("the bundle ${policy.name} has no manifest")
            val metadata = (JsonReader.parse(manifest.text) as Obj)["metadata"] as Obj
            fun text(key: String) = (metadata[key] as? Str)?.value ?: throw IllegalArgumentException("the metadata of the bundle ${policy.name} has no $key")
            return DemoMetadata(text("title"), text("description"), text("decision"))
        }
    }
}
