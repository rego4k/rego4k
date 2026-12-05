package rego4k.ast.traversals

import rego4k.ast.terms.*
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.SetV

// OPA's order of terms. The evaluator uses it to evaluate the items of sets and objects. The type checker uses it to
// find the dynamic type of an object.

/**
 * Compares two terms in OPA's order of terms (`ast.Compare`). OPA keeps the items of a set term and the entries of an
 * object term in this order. Thus it evaluates them in this order, and if two keys of an object have the same value,
 * the object keeps the value of the last one. The order is: constants (in the order of their values), template
 * strings, vars (by name), refs, arrays, objects, sets, comprehensions and calls. Refs and arrays compare their terms.
 * `input` and `data` alone are refs in OPA.
 *
 * ```rego
 * x := "a"
 * {"a": 1, x: 2}               # {"a": 2}: "a" comes before x
 * {x: 1, "a": 2}               # {"a": 1}
 * {input.nope, data.p.c}       # data.p.c is evaluated first: data comes before input
 * ```
 */
fun compareTerms(a: Term, b: Term): Int = BY_NAME.compare(a, b)

/** The order of [compareTerms], with the vars in the order of their names. */
private val BY_NAME = TermOrder(compareBy { it.name })

/**
 * OPA's order of terms (see [compareTerms]), with [vars] as the order of two vars. OPA gives new names to some vars
 * before it compares terms, and [vars] can show the order of these names. The comparison is deep-recursive, so arrays
 * nested 10000 levels deep do not overflow the stack.
 */
class TermOrder(private val vars: Comparator<Var>) : Comparator<Term> {
    override fun compare(a: Term, b: Term): Int = comparison(a to b)

    private val comparison = DeepRecursiveFunction<Pair<Term, Term>, Int> { (a, b) ->
        val rank = termRank(a).compareTo(termRank(b))
        when {
            rank != 0 -> rank
            a is Scalar && b is Scalar -> a.value.compareTo(b.value)
            a is Var && b is Var -> vars.compare(a, b)
            termRank(a) == REF_RANK -> compareRefs(asRef(a), asRef(b))
            a is ArrayTerm && b is ArrayTerm -> compareLists(a.items, b.items)
            else -> 0
        }
    }

    /** Compares the heads of two refs, then their paths. The head `input` or `data` is a var here, not a ref. */
    private suspend fun DeepRecursiveScope<Pair<Term, Term>, Int>.compareRefs(a: Ref, b: Ref): Int {
        val (x, y) = a.head to b.head
        val heads = if (x is Var && y is Var) vars.compare(x, y) else callRecursive(x to y)
        return if (heads != 0) heads else compareLists(a.path, b.path)
    }

    /** Compares two lists of terms item by item, then by their sizes. */
    private suspend fun DeepRecursiveScope<Pair<Term, Term>, Int>.compareLists(a: List<Term>, b: List<Term>): Int {
        for (i in 0 until minOf(a.size, b.size)) callRecursive(a[i] to b[i]).let { if (it != 0) return it }
        return a.size.compareTo(b.size)
    }
}

/**
 * The rank of the kind of [t] in OPA's order of terms (`valueSortOrder`). A constant array, object or set, for example
 * the value of `rego.metadata.rule()`, has the rank of its kind of term.
 */
private fun termRank(t: Term): Int = when (t) {
    is Scalar -> when (t.value) {
        is Arr -> 7
        is Obj -> 8
        is SetV -> 9
        else -> 0
    }
    is TemplateString -> 4
    is Var -> if (isRootDocument(t)) REF_RANK else 5
    is Ref -> REF_RANK
    is ArrayTerm -> 7
    is ObjectTerm -> 8
    is SetTerm -> 9
    is ArrayCompr -> 10
    is ObjectCompr -> 11
    is SetCompr -> 12
    is Call -> 13
}

private const val REF_RANK = 6

/** True for `input` or `data` alone. OPA's AST has a ref for each of them. */
fun isRootDocument(v: Var) = v.name == "input" || v.name == "data"

/** The ref [t], or `input` or `data` alone as a ref without a path. */
private fun asRef(t: Term): Ref = t as? Ref ?: Ref(t, emptyList())
