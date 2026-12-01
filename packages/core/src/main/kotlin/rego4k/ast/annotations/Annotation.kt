package rego4k.ast.annotations

import rego4k.ast.sources.Location
import rego4k.values.Str
import rego4k.values.Obj
import rego4k.values.Value

/**
 * A `# METADATA` block on a package declaration or on a rule. A package or a rule can have more than one block.
 *
 * ```rego
 * # METADATA                      # Annotation({"scope": "rule", "title": "Allow"}, Location("p.rego", 3, 1))
 * # title: Allow
 * allow if input.admin
 * ```
 */
data class Annotation(
    /** The normalised annotations: an object that includes `scope`. */
    val value: Value,
    /** The place of the `# METADATA` comment. The block has the comments in column 1 on the rows below it. */
    val location: Location,
) {
    /** The scope of the block: `rule`, `document`, `package` or `subpackages`. */
    val scope: String get() = ((value as? Obj)?.get("scope") as? Str)?.value.orEmpty()
}
