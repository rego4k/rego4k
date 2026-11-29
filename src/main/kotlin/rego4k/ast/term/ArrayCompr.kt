package rego4k.ast.term

import rego4k.ast.*

/**
 * An array comprehension: [head] collected for every solution of [body], in order.
 *
 * ```rego
 * [x * 2 | some x in [1, 2, 3]]                     # [2, 4, 6]
 * [u.name | some u in input.users; u.active]        # head: u.name, body: two expressions
 * ```
 */
data class ArrayCompr(val head: Term, val body: Body) : Term
