package rego4k.ast.terms

import rego4k.ast.*
import rego4k.parser.body

/**
 * An array comprehension. It collects [head] for each solution of [body], in order.
 *
 * ```rego
 * [x * 2 | some x in [1, 2, 3]]
 * # ArrayCompr(head = mul(x, 2), body = [SomeIn(value = x, collection = ArrayTerm([1, 2, 3]))])   evaluates to [2, 4, 6]
 *
 * [u.name | some u in input.users; u.active]
 * # ArrayCompr(head = u.name, body = [SomeIn(value = u, collection = input.users), TermExpr(u.active)])
 * ```
 */
data class ArrayCompr(val head: Term, val body: Body) : Term
