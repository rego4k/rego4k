package rego4k.ast.exprkinds

import rego4k.ast.traversals.equalNodes
import java.util.Objects
import rego4k.ast.terms.*
import rego4k.ast.sources.Location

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
data class SomeIn @JvmOverloads constructor(
    val key: Term?,
    val value: Term,
    val collection: Term,
    /** The location of the keyword `some`, as OPA's parser gives it. It does not take part in `equals`. */
    val location: Location? = null,
    /**
     * The location of the membership after `some`, for example `x in xs`. OPA's parser keeps the membership as a call of
     * `internal.member_2` or `internal.member_3`, and this is the location of the call. It does not take part in `equals`.
     */
    val membershipLocation: Location? = null,
    /** The location of the keyword `in`: the location of the operator of the call. It does not take part in `equals`. */
    val inLocation: Location? = null,
) : ExprKind {
    private val hash = Objects.hash(key, value, collection) // The parts computed their hashes when they were made, so this needs no recursion.

    override fun equals(other: Any?) = other is SomeIn && equalNodes(this, other)
    override fun hashCode() = hash
}
