package rego4k.ast

import rego4k.ast.traversals.equalNodes
import java.util.Objects
import rego4k.ast.terms.*
import rego4k.ast.sources.Location

/**
 * A `with` modifier. While the evaluator evaluates the expression of the modifier, [value] replaces [target].
 * [target] is a ref under `input` or `data`, or a function name.
 *
 * ```rego
 * allow with input.user as "bob"                  # With(input.user, "bob")
 * allow with data.roles.admin as ["bob"]          # With(data.roles.admin, ArrayTerm(["bob"])): replaces part of data
 * allow with time.now_ns as 1700000000000000000   # With(time.now_ns, 1700000000000000000): a builtin replaced by a value
 * allow with http.send as mock_send               # With(http.send, mock_send): ... or by another function
 * ```
 */
data class With @JvmOverloads constructor(
    val target: Ref,
    val value: Term,
    /** The location of the modifier, from `with` to the end of the value. It does not take part in `equals`. */
    val location: Location? = null,
) {
    private val hash = Objects.hash(target, value) // The parts computed their hashes when they were made, so this needs no recursion.

    override fun equals(other: Any?) = other is With && equalNodes(this, other)
    override fun hashCode() = hash
}
