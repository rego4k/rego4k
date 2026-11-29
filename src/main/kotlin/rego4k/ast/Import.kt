package rego4k.ast

import rego4k.ast.term.*

/**
 * An `import` declaration: [path] is the imported ref and [alias] the optional `as` name.
 *
 * ```rego
 * import data.lib.utils               # Import(data.lib.utils, null): `utils` refers to it
 * import data.lib.utils as u          # Import(data.lib.utils, "u")
 * import input.request                # imports work under input too
 * import rego.v1                      # language-version and feature imports are Imports as well
 * import future.keywords.in
 * ```
 */
data class Import(val path: Ref, val alias: String?)
