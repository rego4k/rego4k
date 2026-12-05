package rego4k.compiler.typecheck

import rego4k.ast.terms.Var
import rego4k.ast.traversals.TermOrder
import rego4k.optins.Rego4kVolatile

/**
 * OPA's order of terms in the type checker. Before the type check, OPA gives each local var the name `__localN__`
 * (`__localqN__` in a query). Thus the order of two terms can change, because it compares the names of their vars.
 * The type checker uses this order to find the dynamic type of an object term. `DynamicTerms` uses it to move the
 * refs out of a set term or an object term in OPA's order.
 *
 * ```rego
 * f(v) := 1 if { x := {v[0]: data.p.a, data.p.a: 1} }   # OPA: __local0__[0] comes before data.p.a
 * ```
 */
@Rego4kVolatile val REWRITTEN_TERM_ORDER = TermOrder(::compareRewrittenVars)

/**
 * OPA's order of two vars after the rewrites. `Expansion` gives a declared var (an argument, or a var of `:=`, `some`
 * or `every`) a name that ends with `$eN`, for example `x$e0`. It gives a var that it makes the name `$eN`, and
 * `DynamicTerms` gives the name `$dN`. N is in the order of the rewrites.
 *
 * OPA rewrites the declared vars first, so their numbers are the lowest. Thus a declared var comes before a var that
 * the compiler makes, and two vars of the same kind come in the order of N. Such a var comes before a var of the source
 * whose name comes after `__local` in the order of text.
 *
 * OPA compares the names as text, so `__local10__` comes before `__local9__`. Thus a var of another rule can change the
 * result of OPA. rego4k compares the numbers, and does not copy this fault.
 */
@Rego4kVolatile fun compareRewrittenVars(a: Var, b: Var): Int {
    val ra = rewrittenRank(a)
    val rb = rewrittenRank(b)
    if (ra != null && rb != null) return compareValuesBy(ra, rb, { it.first }, { it.second })
    return (if (ra != null) "__local" else a.name).compareTo(if (rb != null) "__local" else b.name)
}

/**
 * The rank of a var that OPA renames: 0 and N for a declared var, 1 and N for a var that the compiler makes.
 * Null for another var.
 */
private fun rewrittenRank(v: Var): Pair<Int, Int>? {
    val match = REWRITTEN_NAME.find(v.name) ?: return null
    return (if (match.range.first == 0) 1 else 0) to match.groupValues[1].toInt()
}

private val REWRITTEN_NAME = Regex("""\$[ed](\d+)$""")
