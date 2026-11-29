package rego4k.ast

import rego4k.Value
import rego4k.ast.term.*

/**
 * One parsed `.rego` file: its package, imports and rules.
 *
 * ```rego
 * # METADATA
 * # title: Access policy                    -> annotations
 * package app.authz                         -> pkg = Ref(app, ["authz"]), i.e. data.app.authz
 *
 * import data.lib.roles                     -> imports
 *
 * default allow := false                    -> rules
 * allow if roles.is_admin(input.user)
 * ```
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
