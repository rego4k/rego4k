package rego4k.ast.terms

import rego4k.ast.*
import rego4k.parser.body

/**
 * A set comprehension. It collects [head] for each solution of [body], without duplicates.
 *
 * ```rego
 * {r | some u in input.users; some r in u.roles}
 * # SetCompr(head = r, body = [SomeIn(value = u, collection = input.users), SomeIn(value = r, collection = u.roles)])
 * # every role anyone has
 * ```
 */
data class SetCompr(val head: Term, val body: Body) : Term
