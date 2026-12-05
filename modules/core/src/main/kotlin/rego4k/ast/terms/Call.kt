package rego4k.ast.terms

import rego4k.ast.*
import rego4k.ast.sources.Location
import rego4k.ast.traversals.equalNodes
import java.util.Objects

/**
 * A call of a builtin or a user-defined function.
 * Operators are also calls, and each call identifies its operator by name.
 *
 * ```rego
 * count(xs)               # Call(Ref(count), [xs])
 * data.lib.check(u)       # Call(Ref(data, ["lib", "check"]), [u]): a function defined in package lib
 * a + b                   # Call(Ref(plus), [a, b]); likewise minus, mul, div, rem
 * x == y, x != y          # Call(Ref(equal), [x, y]), Call(Ref(neq), [x, y]); likewise lt, lte, gt, gte
 * s1 & s2, s1 | s2        # Call(Ref(and), [s1, s2]), Call(Ref(or), [s1, s2]): set intersection and union
 * x = y, x := y           # Call(Ref(eq), [x, y]), Call(Ref(assign), [x, y]): unification and assignment
 * -x                      # Call(Ref(minus), [0, x])
 * split(s, "/", parts)    # Call(Ref(split), [s, "/", parts]): an extra argument receives the result
 * ```
 *
 * As in OPA, the [location] of a call is the start of its term: the operator of `count(xs)`, and the left operand of `a + b`.
 */
data class Call @JvmOverloads constructor(val op: Ref, val args: List<Term>, override val location: Location? = null) : Term {
    private val hash = Objects.hash(op, args) // The parts computed their hashes when they were made, so this needs no recursion.

    override fun equals(other: Any?) = other is Call && equalNodes(this, other)
    override fun hashCode() = hash

    /**
     * The dotted name of the operator, for example `"count"`, `"plus"` or `"data.lib.check"`. The call computes it one
     * time, because the evaluator reads it at each evaluation of the call.
     */
    val opName: String = refToName(op)
}
