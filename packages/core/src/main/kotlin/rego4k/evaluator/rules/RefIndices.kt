package rego4k.evaluator.rules

import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.values.Num
import rego4k.values.Value

// The conditions that OPA's rule index reads from the body of a rule (`refindices` in `v1/ast/index.go`).

/**
 * A ref that the index reads: its [root] and its [path]. The root is `input`, `data`, or `args` for the args of a
 * function call. For example, `x.a` with the first arg x is `args[0].a` (OPA's `FunctionArgRootDocument`).
 */
internal data class IndexRef(val root: String, val path: List<Value>)

/**
 * A condition on the value at [ref] (a `refindex` in OPA):
 * - If [value] is null, the value must be defined. [alias] is the var that names the ref, or the term that OPA moves
 *   into such a var (`__local0__ = input.a`).
 * - If [member] is false, the value must match [value] (see [matches]).
 * - If [member] is true, the value must be a collection with the scalar [value] as an element (`"a" in input.xs`).
 */
internal class RefIndex(val ref: IndexRef, val value: Term?, val alias: Term?, val member: Boolean)

/**
 * The conditions of one rule or `else` branch, as OPA's index reads them from the expressions of the body (see
 * [update]). [args] are the args of a function rule. [isVirtual] tells if a data path has rules.
 *
 * Each ref has a list of conditions in [entries], as in OPA's `insert`:
 * - A condition with a value takes the place of the first condition "is defined" of the same ref. Then the var of
 *   that condition no longer names the ref. Thus `x := input.a; x == "a"; x in ["b"]` indexes only `input.a == "a"`.
 * - The values of one ref are alternatives: `input.a == "a"; input.a in ["b"]` keeps the rule for "a" and for "b".
 */
internal class RefIndices(private val args: List<Term>?, private val isVirtual: (List<Value>) -> Boolean) {
    val entries = mutableListOf<RefIndex>()
    private val constants = HashMap<String, Term>()

    /**
     * Reads the conditions of [e], if it has no `with` and no `not`:
     * - `ref = value`, `value = ref`, `ref == value` and `ref := value`, with a constant value.
     * - `x := ref` or `x = ref`, and a ref alone: the ref must be defined. Then x names the ref.
     * - `ref in collection`, with a constant collection: the ref must have one of the values of the collection.
     * - `value in ref`, with a scalar value: the collection at the ref must hold the value.
     * - A ref in an arg of a call: the ref must be defined, because OPA moves it into `x = ref` (see [movedRefs]).
     * - `x := value`: x is a name of the constant value.
     */
    fun update(e: Expr) {
        val t = (e.kind as? TermExpr)?.term ?: return
        if (e.with.isNotEmpty()) return
        if (t is Ref) {
            indexRef(t)?.let { insert(RefIndex(it, null, t, false)) }
            return
        }
        if (t !is Call) return
        for (moved in movedRefs(t)) indexRef(moved)?.let { insert(RefIndex(it, null, moved, false)) }
        if (t.args.size != 2) return
        if (t.opName in EQUALITIES) updateEq(t)
        if (t.opName == "internal.member_2") updateMember(t.args[0], t.args[1])
    }

    private fun updateEq(t: Call) {
        for ((a, b) in listOf(t.args[0] to t.args[1], t.args[1] to t.args[0])) {
            val ref = indexRef(a)
            val value = (b as? Scalar) ?: (b as? Var)?.let { constants[it.name] }
            if (ref != null && value != null) return insert(RefIndex(ref, value, null, false))
            if (ref != null && b is Var) return insert(RefIndex(ref, null, if (t.opName == "equal") a else b, false))
            if (a is Var && isConstant(b) && t.opName != "equal") constants[a.name] = b
        }
    }

    /** `lhs in rhs` (`updateMember` in OPA). */
    private fun updateMember(lhs: Term, rhs: Term) {
        val ref = if (isVarInOpa(lhs)) resolve(lhs) else null
        if (ref != null) updateMemberRefInValue(ref, rhs) else updateMemberValueInRef(lhs, rhs)
    }

    /**
     * `ref in collection`: the ref must have one of the members of the collection. OPA indexes only a collection
     * that is constant at its top level. A member that is a var, or that OPA moves into a var, stops the index.
     */
    private fun updateMemberRefInValue(ref: IndexRef, rhs: Term) {
        val members = when (val collection = (rhs as? Var)?.let { constants[it.name] } ?: rhs) {
            is ArrayTerm -> collection.items
            is SetTerm -> collection.items
            is ObjectTerm -> collection.entries.map { it.second }
            else -> return
        }
        if (members.any(::isVarInOpa)) return
        if (members.isEmpty()) return
        insert(RefIndex(ref, members.first(), null, false))
        for (m in members.drop(1)) {
            if (entries.none { it.ref == ref && !it.member && it.value == m }) entries += RefIndex(ref, m, null, false)
        }
    }

    /**
     * `value in ref`: the collection at the ref must hold the scalar value. If the value is a var, the ref must
     * only be defined, and the var names the ref. OPA does not index a ref to the args of a function here.
     */
    private fun updateMemberValueInRef(lhs: Term, rhs: Term) {
        val value = (lhs as? Var)?.let { constants[it.name] } ?: lhs
        if (!isVarInOpa(value) && scalarOf(value) == null) return
        val ref = (if (isVarInOpa(rhs)) resolve(rhs) else null)?.takeIf(::isValid) ?: return
        insert(if (isVarInOpa(value)) RefIndex(ref, null, value, false) else RefIndex(ref, value, null, true))
    }

    /** Adds [index] to [entries], as OPA's `insert` does (see [RefIndices]). */
    private fun insert(index: RefIndex) {
        for ((pos, other) in entries.withIndex()) {
            if (other.ref != index.ref) continue
            if (other.member == index.member && other.value == index.value && other.alias == index.alias) return
            if (index.value != null && other.value == null) {
                entries[pos] = index
                return
            }
        }
        entries += index
    }

    /**
     * The ref of [t] that the index reads: a ref with a path of constants, a var that names a ref, an arg of the
     * function, or `input` or `data`. OPA does not index a ref to rules.
     */
    private fun indexRef(t: Term): IndexRef? = when (t) {
        is Var -> resolve(t) ?: if (t.name == "input" || t.name == "data") indexRef(Ref(t, emptyList())) else null
        is Ref -> {
            val head = (t.head as? Var)?.name
            val path = t.path.map { p -> (p as? Scalar)?.value ?: ((p as? Var)?.let { constants[it.name] } as? Scalar)?.value ?: return null }
            when (head) {
                null -> null
                "input", "data" -> IndexRef(head, path).takeIf(::isValid)
                else -> resolve(Var(head))?.let { IndexRef(it.root, it.path + path) }?.takeIf(::isValid)
            }
        }
        else -> null
    }

    /** The ref that [t] names (OPA's `resolveVarToRef`): by a condition "is defined" with [t] as its alias, or as an arg. */
    private fun resolve(t: Term): IndexRef? =
        entries.firstOrNull { it.value == null && it.alias == t }?.ref
            ?: args?.indexOf(t)?.takeIf { it >= 0 }?.let { IndexRef("args", listOf(Num(it))) }

    /** Returns true if OPA indexes [ref] (`isValidIndexRef`): `input`, or `data` without rules. */
    private fun isValid(ref: IndexRef) = ref.root == "input" || ref.root == "data" && !isVirtual(ref.path)
}

private val EQUALITIES = setOf("eq", "assign", "equal")

/**
 * Returns true if OPA's index sees [t] as a var: a var, or a term that OPA moves into a var before its index reads
 * the body (a ref, a call or a comprehension).
 */
private fun isVarInOpa(t: Term) = t !is Scalar && t !is ArrayTerm && t !is SetTerm && t !is ObjectTerm

/** Returns true if [t] has no var, no ref, no call and no comprehension (OPA's `IsConstant`). */
private fun isConstant(t: Term): Boolean = when (t) {
    is Scalar -> true
    is ArrayTerm -> t.items.all(::isConstant)
    is SetTerm -> t.items.all(::isConstant)
    is ObjectTerm -> t.entries.all { (k, v) -> isConstant(k) && isConstant(v) }
    else -> false
}

/**
 * The refs of the call [t] that OPA moves into expressions of their own, `__localN__ = ref` (`rewriteDynamics`), before
 * its index reads the body. Thus each of these refs must be defined. They are the refs in the args of a call, in
 * composites too, but not in closures. `input` and `data` alone are refs too. An operand of an equality that is a ref stays, but the refs in its path move.
 * The equalities are `=` and `:=`, and also `==` in a module, because OPA makes it `=` there.
 */
private fun movedRefs(t: Call): List<Term> {
    val out = mutableListOf<Term>()
    fun moved(term: Term) {
        when (term) {
            is Ref -> { term.path.forEach(::moved); out += term }
            is Var -> if (term.name == "input" || term.name == "data") out += term
            is ArrayTerm -> term.items.forEach(::moved)
            is SetTerm -> term.items.forEach(::moved)
            is ObjectTerm -> term.entries.forEach { (k, v) -> moved(k); moved(v) }
            else -> {}
        }
    }
    for (arg in t.args) {
        if (t.opName !in EQUALITIES) moved(arg) else if (arg is Ref) arg.path.forEach(::moved) else if (arg !is Var) moved(arg)
    }
    return out
}
