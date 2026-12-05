package rego4k.ast

import rego4k.ast.terms.*
import rego4k.values.Str
import rego4k.ast.sources.Location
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
data class Import @JvmOverloads constructor(
    val path: Ref,
    val alias: String?,
    /** The source text of the declaration. */
    val span: Span? = null,
    /** The location of the keyword `import`. */
    val location: Location? = null,
    /** The location of the alias after `as`, or null if the import has no alias. */
    val aliasLocation: Location? = null,
) {
    /**
     * The name that the module uses for the import (`Import.Name` in OPA): the alias, or else the last key of the path.
     * For example, `import data.lib.utils` is `utils`, and `import input` is `input`.
     */
    val name: String get() = alias ?: ((path.path.lastOrNull() as? Scalar)?.value as? Str)?.value ?: (path.head as Var).name

    /** The path as dotted text, for example `"future.keywords.in"`. A key that is not a string gives `.null`. */
    val dottedPath: String get() = (path.head as? Var)?.name + path.path.joinToString("") { "." + ((it as? Scalar)?.value as? Str)?.value }

    /**
     * True if the import enables `not { }`: `import future.keywords`, `import future.keywords.not` or `import rego.v2`.
     * In a module with such an import, OPA's AST has a `not` node for each [rego4k.ast.exprkinds.Not].
     * In other modules, OPA's AST has a negated expression.
     */
    val enablesNotBodies: Boolean get() = dottedPath in setOf("future.keywords", "future.keywords.not", "rego.v2")
}
