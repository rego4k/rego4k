package rego4k.ast.term

import rego4k.ast.*

/**
 * An object comprehension: a [key]-[value] entry for every solution of [body]. Two solutions giving the same
 * key different values is a conflict error.
 *
 * ```rego
 * {u.name: u.age | some u in input.users}
 * # ObjectCompr(key = u.name, value = u.age, body = [SomeIn(value = u, collection = input.users)])   name -> age
 *
 * {k: count(v) | some k, v in groups}
 * # ObjectCompr(key = k, value = count(v), body = [SomeIn(key = k, value = v, collection = groups)])
 * ```
 */
data class ObjectCompr(val key: Term, val value: Term, val body: Body) : Term
