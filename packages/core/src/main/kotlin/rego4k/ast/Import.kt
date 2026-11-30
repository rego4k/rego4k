package rego4k.ast

import rego4k.ast.terms.*
import rego4k.ast.sources.Span

/**
 * An `import` declaration. [path] is the imported ref. [alias] is the optional `as` name.
 *
 * ```rego
 * import data.lib.utils               # Import(data.lib.utils, alias = null): refer to it as `utils`
 * import data.lib.utils as u          # Import(data.lib.utils, alias = "u")
 * import input.request                # Import(input.request, alias = null): imports work under input too
 * import rego.v1                      # Import(rego.v1, alias = null): version and feature imports are Imports too
 * import future.keywords.in           # Import(future.keywords.in, alias = null)
 * ```
 */
data class Import(
    val path: Ref,
    val alias: String?,
    /** The source text of the declaration. */
    val span: Span? = null,
)
