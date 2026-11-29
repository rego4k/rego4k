package rego4k.ast.exprkind

import rego4k.ast.*
import rego4k.ast.term.*

/**
 * `every`: succeeds if [body] holds for every member of [domain] (vacuously for an empty one). Binds nothing
 * outside its body.
 *
 * ```rego
 * every x in [1, 2, 3] { x > 0 }               # Every(key = null, value = x, domain = [1, 2, 3], body = [x > 0])
 * every i, user in input.users {               # with the index (or object key) as well
 *     user.age >= 18
 * }
 * ```
 */
data class Every(val key: Term?, val value: Term, val domain: Term, val body: Body) : ExprKind
