package rego4k.ast

import rego4k.ast.annotations.Annotation
import rego4k.ast.terms.*
import rego4k.ast.sources.Comment
import rego4k.ast.sources.Location
import rego4k.ast.sources.Span

/**
 * One parsed `.rego` file. It holds the package, the imports and the rules of the file.
 *
 * ```rego
 * # METADATA
 * # title: Access policy
 * package app.authz
 *
 * import data.lib.roles
 *
 * default allow := false
 * allow if roles.is_admin(input.user)
 * ```
 * If the parser parses this module from `authz.rego`, the result is:
 * ```
 * Module(
 *     pkg = app.authz,
 *     imports = [Import(data.lib.roles, alias = null)],
 *     rules = [
 *         Rule.Default(Head(ref = allow, value = false, assign = true)),
 *         Rule.Defined(Head(ref = allow), body = [TermExpr(roles.is_admin(input.user))]),
 *     ],
 *     annotations = [Annotation({"scope": "package", "title": "Access policy"})],
 * )
 * ```
 *
 * This example and the examples in the other AST classes show the AST in a short notation:
 * - Variables and literals have the same form as in Rego, for example `x`, `"a"` and `1`.
 * - Refs also have the same form as in Rego. For example, `input.user` means `Ref(input, ["user"])`.
 * - A call has the form `op(args)`, where `op` is the operator name. For example, `a + b` is `plus(a, b)`.
 * - Each other node shows the name of its class.
 */
data class Module @JvmOverloads constructor(
    /** The package path without the `data.` prefix. For example, `package a.b` gives `a.b`. */
    val pkg: Ref,
    val imports: List<Import>,
    val rules: List<Rule>,
    /** The `# METADATA` blocks on the package declaration, in the order of the source. */
    val annotations: List<Annotation> = emptyList(),
    /** The source text of the package declaration. */
    val packageSpan: Span? = null,
    /** The location of the keyword `package`. */
    val packageLocation: Location? = null,
    /** The comments of the module, in the order of the source. */
    val comments: List<Comment> = emptyList(),
)
