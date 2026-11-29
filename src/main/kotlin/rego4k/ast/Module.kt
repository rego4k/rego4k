package rego4k.ast

import rego4k.Value
import rego4k.ast.term.*

/**
 * One parsed `.rego` file: its package, imports and rules.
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
 * parsed from `authz.rego` is
 * ```
 * Module(
 *     pkg = app.authz,
 *     imports = [Import(data.lib.roles, alias = null)],
 *     rules = [
 *         Rule(Head(ref = allow, value = false, assign = true), body = [], isDefault = true),
 *         Rule(Head(ref = allow), body = [TermExpr(roles.is_admin(input.user))]),
 *     ],
 *     file = "authz.rego",
 *     annotations = {"scope": "package", "title": "Access policy"},
 * )
 * ```
 *
 * The AST is abbreviated, here and in the other AST classes' examples: variables and literals are written as in Rego (`x`, `"a"`, `1`),
 * refs too (`input.user` is `Ref(input, ["user"])`), calls as `op(args)` by operator name (`a + b` is
 * `plus(a, b)`), and every other node by its class.
 */
data class Module(
    /** The package path, without the `data.` prefix: `package a.b` is `a.b`. */
    val pkg: Ref,
    val imports: List<Import>,
    val rules: List<Rule>,
    /** The file name the module was parsed from; used in [Location]s and error messages. */
    val file: String,
    /** Annotations attached to the package declaration. */
    val annotations: Value? = null,
)
