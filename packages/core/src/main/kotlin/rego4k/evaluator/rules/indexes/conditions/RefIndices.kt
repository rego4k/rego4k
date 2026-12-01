package rego4k.evaluator.rules.indexes.conditions

import rego4k.ast.Expr
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.evaluator.constantValue
import rego4k.evaluator.contexts.Env
import rego4k.values.Num

/**
 * The conditions of one rule or `else` branch, as OPA's index reads them from the expressions of its body
 * (`refindices` in `v1/ast/index.go`). The body has the form that OPA's compiler gives it (see `opaBody`).
 *
 * Each of the [entries] must hold. A ref can have more than one entry with a value. These values are alternatives:
 * `input.a == "a"; input.a in ["b"]` admits "a" and "b". Each of the [memberships] must hold too.
 *
 * [args] are the args of a function rule. [isVirtual] tells if a ref has rules. All the rules of an index share the
 * [table]. [elements] are the locals that are elements of a collection at a ref: see `Memberships.kt`.
 */
internal class RefIndices(val args: List<Term>?, val isVirtual: (IndexRef) -> Boolean, val table: RefTable) {
    val entries = mutableListOf<RefIndex>()
    val elements = HashMap<String, IndexRef>()
    val memberships = mutableListOf<Membership>()

    /**
     * Reads the conditions of [e] (OPA's `Update`). The index does not read an expression with `with` or `not`.
     * [constants] holds the locals with a constant value: `x := "a"` makes x a name of "a".
     */
    fun update(e: Expr, constants: MutableMap<String, Term>) {
        if (e.with.isNotEmpty() || e.kind is Not) return
        val t = (plugRefs(e, constants).kind as? TermExpr)?.term ?: return
        if (t is Ref) {
            if (!updateCollectionKey(t)) updateEq(t, ANY, mutableMapOf())
            return
        }
        if (t !is Call) return
        val operands = t.args
        when (t.opName to operands.size) {
            "eq" to 2 -> if (!updateEqWildcardRef(operands[0], operands[1], constants)) updateEq(operands[0], operands[1], constants)
            "internal.member_2" to 2 -> updateMember(operands[0], operands[1], constants)
        }
    }

    /**
     * Adds [index] to [entries], as OPA's `insert` does. A condition with a value takes the place of the first
     * condition "is defined" of the same ref. Then the var of that condition no longer names the ref. Thus
     * `x := input.a; x == "a"; x in ["b"]` reads only `input.a == "a"`.
     */
    fun insert(index: RefIndex) {
        var seen = false
        for ((pos, other) in entries.withIndex()) {
            if (other.ref != index.ref) continue
            seen = true
            if (other.member == index.member && other.value == index.value) return
            if (!index.isVar && other.isVar) {
                entries[pos] = index
                return
            }
            if (!index.isVar && !other.isVar) table.alternate(index.ref, Alternation.CONVERGING)
        }
        if (!seen) table.count(index.ref, 1)
        entries += index
    }

    /** Adds the membership [m], if the rule does not have it. */
    fun recordMembership(m: Membership) {
        if (m in memberships) return
        memberships += m
        table.count(table.intern(m.key), 1)
    }

    /**
     * The ref that the var [v] names (OPA's `resolveVarToRef`): the ref of the first condition with [v] as its value,
     * or `args[i]` if [v] is the arg i of the function.
     */
    fun resolveVarToRef(v: Var): IndexRef? =
        entries.firstOrNull { (it.value as? Var)?.name == v.name }?.ref
            ?: args?.indexOfFirst { (it as? Var)?.name == v.name }?.takeIf { it >= 0 }?.let { IndexRef("args", listOf(Num(it)), null) }

    /**
     * [ref] with the ref that its head names in place of the head (OPA's `resolveRefHead`): with `x := input`, `x.a`
     * is `input.a`. A ref with `input` or `data` as its head stays. If a var head names no ref, null.
     */
    fun resolveRefHead(ref: Ref): Ref? {
        val head = ref.head as? Var ?: return ref
        if (head.name == "input" || head.name == "data") return ref
        return resolveVarToRef(head)?.toRef(ref.path)
    }

    /**
     * [ref] as an [IndexRef], if OPA indexes it (`isValidIndexRef`): its head is `input` or `data`, its path has
     * constants only, and it has no rules.
     */
    fun validRef(ref: Ref): IndexRef? = groundRef(ref)?.takeIf { !isVirtual(it) }

    /** The ref that [t] is or names, if OPA indexes it (OPA's `resolveAndValidateRef`). */
    fun resolveAndValidateRef(t: Term): IndexRef? = when (t) {
        is Ref -> validRef(t)
        is Var -> resolveVarToRef(t)?.takeIf { it.root != "args" && !isVirtual(it) }
        else -> null
    }
}

/**
 * [ref] as an [IndexRef] if its head is `input` or `data` and its path has only constants (OPA's `IsGround`), or
 * null.
 */
internal fun groundRef(ref: Ref): IndexRef? {
    val head = ref.head as? Var ?: return null
    if (head.name != "input" && head.name != "data") return null
    return IndexRef(head.name, ref.path.map { constantValue(it, Env()) ?: return null }, head.location)
}

/**
 * [e] with each var in the path of its refs that has a constant scalar value replaced by the value (OPA's `plugRefs`):
 * `x := "a"; data.p[x].b == 1` reads as `data.p.a.b == 1`. Only the refs of the term of [e] and of the operands
 * of a call change.
 */
private fun plugRefs(e: Expr, constants: Map<String, Term>): Expr {
    val t = (e.kind as? TermExpr)?.term ?: return e
    fun plug(term: Term): Term = if (term !is Ref) term else term.copy(path = term.path.map { p ->
        (p as? Var)?.let { constants[it.name] }?.takeIf { scalarOf(it) != null } ?: p
    })
    return when (t) {
        is Ref -> e.copy(kind = TermExpr(plug(t)))
        is Call -> e.copy(kind = TermExpr(t.copy(args = t.args.map(::plug))))
        else -> e
    }
}
