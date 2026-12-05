package rego4k.ast.exprkinds

import rego4k.ast.traversals.equalNodes
import java.util.Objects
import rego4k.ast.*
import rego4k.ast.terms.*
import rego4k.ast.sources.Location
import rego4k.parser.body

/**
 * An `every` expression. It succeeds if [body] succeeds for every member of [domain].
 * If [domain] is empty, the expression always succeeds. It binds no variables outside its body.
 *
 * ```rego
 * every x in [1, 2, 3] { x > 0 }
 * # Every(key = null, value = x, domain = ArrayTerm([1, 2, 3]), body = [TermExpr(gt(x, 0))])
 *
 * every i, user in input.users {
 *     user.age >= 18
 * }
 * # Every(key = i, value = user, domain = input.users, body = [TermExpr(gte(user.age, 18))]): with the index (or object key)
 * ```
 */
data class Every @JvmOverloads constructor(
    val key: Term?,
    val value: Term,
    val domain: Term,
    val body: Body,
    /** The location of the keyword `every`, as OPA's parser gives it. It does not take part in `equals`. */
    val location: Location? = null,
) : ExprKind {
    private val hash = Objects.hash(key, value, domain, body) // The parts computed their hashes when they were made, so this needs no recursion.

    override fun equals(other: Any?) = other is Every && equalNodes(this, other)
    override fun hashCode() = hash
}
