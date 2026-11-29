package rego4k.ast.term

import rego4k.ast.*

/**
 * A call of a builtin or a user-defined function. Operators are calls too, by name.
 *
 * ```rego
 * count(xs)               # Call(Ref(count), [xs])
 * data.lib.check(u)       # a function defined in package lib
 * a + b                   # plus(a, b); also minus, mul, div, rem
 * x == y, x != y          # equal, neq; also lt, lte, gt, gte
 * s1 & s2, s1 | s2        # and, or (set intersection and union)
 * x = y, x := y           # eq, assign (as statements)
 * -x                      # minus(0, x)
 * split(s, "/", parts)    # an extra argument receives the result: parts := split(s, "/")
 * ```
 */
data class Call(val op: Ref, val args: List<Term>, val location: Location? = null) : Term {
    /** The operator's dotted name, e.g. `"count"`, `"plus"`, `"data.lib.check"`. */
    val opName: String get() = refToName(op)
}
