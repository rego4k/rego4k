package rego4k.ast.traversals

import rego4k.ast.terms.*

// OPA's order of terms. The evaluator uses it to evaluate the items of sets and objects. The type checker uses it to
// find the dynamic type of an object.

/**
 * Compares two terms in OPA's order of terms (`ast.Compare`). OPA keeps the items of a set term and the entries of an
 * object term in this order. Thus it evaluates them in this order, and if two keys of an object have the same value,
 * the object keeps the value of the last one. The order is: constants (in the order of their values), template
 * strings, vars (by name), refs, arrays, objects, sets, comprehensions and calls. Refs and arrays compare their terms.
 *
 * ```rego
 * x := "a"
 * {"a": 1, x: 2}               # {"a": 2}: "a" comes before x
 * {x: 1, "a": 2}               # {"a": 1}
 * {input.nope, data.p.c}       # data.p.c is evaluated first: data comes before input
 * ```
 */
internal fun compareTerms(a: Term, b: Term): Int = compare(a to b)

/** The comparison of [compareTerms]. It is deep-recursive, so arrays nested 10000 levels deep do not overflow the stack. */
private val compare = DeepRecursiveFunction<Pair<Term, Term>, Int> { (a, b) ->
    val rank = termRank(a).compareTo(termRank(b))
    when {
        rank != 0 -> rank
        a is Scalar && b is Scalar -> a.value.compareTo(b.value)
        a is Var && b is Var -> a.name.compareTo(b.name)
        a is Ref && b is Ref -> compareLists(listOf(a.head) + a.path, listOf(b.head) + b.path)
        a is ArrayTerm && b is ArrayTerm -> compareLists(a.items, b.items)
        else -> 0
    }
}

/** Compares two lists of terms item by item, then by their sizes. See [compareTerms]. */
private suspend fun DeepRecursiveScope<Pair<Term, Term>, Int>.compareLists(a: List<Term>, b: List<Term>): Int {
    for (i in 0 until minOf(a.size, b.size)) callRecursive(a[i] to b[i]).let { if (it != 0) return it }
    return a.size.compareTo(b.size)
}

/** The rank of the kind of [t] in OPA's order of terms (`valueSortOrder`). A constant has the rank of its value type. */
private fun termRank(t: Term): Int = when (t) {
    is Scalar -> 0
    is TemplateString -> 4
    is Var -> 5
    is Ref -> 6
    is ArrayTerm -> 7
    is ObjectTerm -> 8
    is SetTerm -> 9
    is ArrayCompr -> 10
    is ObjectCompr -> 11
    is SetCompr -> 12
    is Call -> 13
}
