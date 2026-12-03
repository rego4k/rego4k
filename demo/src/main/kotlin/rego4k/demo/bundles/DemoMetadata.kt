package rego4k.demo.bundles

import rego4k.bundles.Bundle
import rego4k.debugger.signals.packagePath
import rego4k.demo.directories.BundleDirectory
import rego4k.optins.Rego4kVolatile
import rego4k.values.Obj
import rego4k.values.Str

/**
 * What the pages of the demo tell about a bundle: its [title], a [description] of the use, and the path of its
 * [decision] in the Data API, for example `httpapi/authz/decision`.
 * - The title is the first heading `# ` of the `README.md` of the bundle, and the description is the paragraph after
 *   it. Without a heading, the title is the name of the bundle, and the description is empty.
 * - The decision is the `decision` in the `metadata` of the `.manifest`, where OPA keeps the metadata of a bundle:
 *   `{"roots": ["httpapi"], "metadata": {"decision": "httpapi/authz/decision"}}`. Without it, the decision is the
 *   package of the first module, in the order of the paths.
 */
class DemoMetadata(val title: String, val description: String, val decision: String) {
    /** The query of the [decision] for the debugger, for example `data.httpapi.authz.decision`. */
    val query: String get() = listOf("data", decision.replace('/', '.')).filter { it.isNotEmpty() }.joinToString(".")

    companion object {
        /** The metadata of the [bundle] in the [directory]. */
        @OptIn(Rego4kVolatile::class)
        fun of(directory: BundleDirectory, bundle: Bundle): DemoMetadata {
            val lines = directory.readme().orEmpty().lines()
            val heading = lines.indexOfFirst { it.startsWith("# ") }
            val title = if (heading < 0) directory.name else lines[heading].removePrefix("# ").trim()
            val description = if (heading < 0) "" else
                lines.drop(heading + 1).dropWhile { it.isBlank() }.takeWhile { it.isNotBlank() }.joinToString(" ") { it.trim() }
            val metadata = bundle.manifest?.value?.get("metadata") as? Obj
            val decision = (metadata?.get("decision") as? Str)?.value
                ?: bundle.modules.entries.minByOrNull { it.key.value }?.let { packagePath(it.value.source).joinToString("/") }
                ?: ""
            return DemoMetadata(title, description, decision)
        }
    }
}
