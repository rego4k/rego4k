package rego4k.ast.exprkinds

import rego4k.ast.traversals.equalNodes
import java.util.Objects
import rego4k.ast.terms.*

/**
 * `some ... in`: it iterates over [collection]. For each member, it binds [value] one time.
 * If [key] is given, it also binds [key] one time for each member. [value] and [key] can be patterns.
 *
 * ```rego
 * some role in input.roles             # SomeIn(key = null, value = role, collection = input.roles)
 * some i, role in input.roles          # SomeIn(key = i, value = role, collection = input.roles): index and element
 * some k, v in {"a": 1}                # SomeIn(key = k, value = v, collection = ObjectTerm([("a", 1)])): key and value
 * some [name, age] in people           # SomeIn(key = null, value = ArrayTerm([name, age]), collection = people): a pattern
 * ```
 */
data class SomeIn(val key: Term?, val value: Term, val collection: Term) : ExprKind {
    private val hash = Objects.hash(key, value, collection) // The parts computed their hashes when they were made, so this needs no recursion.

    override fun equals(other: Any?) = other is SomeIn && equalNodes(this, other)
    override fun hashCode() = hash
}
