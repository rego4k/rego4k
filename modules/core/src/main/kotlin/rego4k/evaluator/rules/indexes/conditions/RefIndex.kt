package rego4k.evaluator.rules.indexes.conditions

import rego4k.ast.sources.Location
import rego4k.ast.terms.*
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.SetV
import rego4k.values.Value
import java.util.Objects
import rego4k.optins.Rego4kVolatile

// The conditions that OPA's rule index reads from the body of a rule (`refindex` and `membership` in `v1/ast/index.go`).

/**
 * A ref that the index reads: its [root] and its [path]. The root is `input`, `data`, or `args` for the args of a
 * function call. For example, `x.a` with the first arg x is `args[0].a` (OPA's `FunctionArgRootDocument`).
 * [location] is the location of the head of the ref in the source. It orders the levels of the trie (see
 * [RefTable.sorted]), and it does not take part in `equals`.
 */
@Rego4kVolatile class IndexRef(val root: String, val path: List<Value>, val location: Location?) {
    override fun equals(other: Any?) = other is IndexRef && other.root == root && other.path == path
    override fun hashCode() = Objects.hash(root, path)

    /** This ref as a term, with the terms [rest] after its path. */
    fun toRef(rest: List<Term>) = Ref(Var(root, location), path.map { Scalar(it) } + rest)
}

/** The end of a string that a condition constrains (OPA's `affix`): none, the start or the end. */
@Rego4kVolatile enum class Affix { NONE, PREFIX, SUFFIX }

/**
 * A condition on the value at [ref] (a `refindex` in OPA). The form of [value] gives the condition:
 * - A var: the value must be defined. A var other than [ANY] also names the ref (`x := input.a`).
 * - A scalar or an array: the value must match it (see `Level`). An object or a set admits any value.
 * - With an [affix], the value must be a string that starts or ends with the string [value].
 * - If [member] is true, the value must be a collection with the scalar [value] as an element (`"a" in input.xs`).
 * - With a [glob], the value can also be a string that splits into the array [value] (`glob.match`).
 */
@Rego4kVolatile class RefIndex(
    val ref: IndexRef,
    val value: Term,
    val affix: Affix = Affix.NONE,
    val member: Boolean = false,
    val glob: GlobSplit? = null,
) {
    val isVar get() = value is Var
    val isAffix get() = affix != Affix.NONE

    /** True if the value is not a scalar, so that a level cannot key it among its alternatives (OPA's `isComposite`). */
    val isComposite get() = scalarOf(value) == null
}

/**
 * A condition that the value at [key] is a key of one of the [collections] of the base data (OPA's `membership`):
 * `data.groups.admins[input.user]`. If [each] is true, the value at [key] is a collection, and one of its elements
 * must be such a key: `x := input.users[_]; data.groups.admins[x]`.
 */
@Rego4kVolatile data class Membership(val key: IndexRef, val collections: List<IndexRef>, val each: Boolean)

/** The var of the condition "the value is defined" for a ref alone (OPA's `anyValue`). */
@Rego4kVolatile val ANY = Var("__any__")

/** The value of [t] if it is a scalar (null, a boolean, a number or a string). */
@Rego4kVolatile fun scalarOf(t: Term): Value? = (t as? Scalar)?.value?.takeIf { it !is Arr && it !is Obj && it !is SetV }

/** The items of [t] if it is an array, as terms. */
@Rego4kVolatile fun items(t: Term): List<Term>? = when (t) {
    is ArrayTerm -> t.items
    is Scalar -> (t.value as? Arr)?.items?.map(::Scalar)
    else -> null
}

/** The elements of [t] if it is a collection: the items of an array or a set, or the values of an object. */
@Rego4kVolatile fun elements(t: Term): List<Term> = when (t) {
    is ArrayTerm -> t.items
    is SetTerm -> t.items
    is ObjectTerm -> t.entries.map { it.second }
    is Scalar -> when (val v = t.value) {
        is Arr -> v.items.map(::Scalar)
        is SetV -> v.map(::Scalar)
        is Obj -> v.entries.map { Scalar(it.value) }
        else -> emptyList()
    }
    else -> emptyList()
}
