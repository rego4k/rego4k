package rego4k.evaluator.rules.indexes.conditions

import rego4k.ast.Expr
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.evaluator.analysis.constantValue
import rego4k.evaluator.contexts.Env
import rego4k.trampolines.checkpoint
import rego4k.values.Num
import rego4k.optins.Rego4kVolatile

/** The maximum number of paths through the trie to one rule (OPA's `maxIndexPaths`). See [RefIndices.paths]. */
private const val MAX_INDEX_PATHS = 32

/**
 * The conditions of one rule or `else` branch, as OPA's index reads them from the expressions of its body
 * (`refindices` in `v1/ast/index.go`). The body has the form that OPA's compiler gives it (see `opaBody`).
 *
 * The conditions of the rule are [entries], [disjunctions] and [memberships]:
 * - Each entry must hold. A ref can have more than one entry with a value. These values are alternatives:
 *   `input.a == "a"; input.a in ["b"]` admits "a" and "b".
 * - Each disjunction is a list of alternatives, and one of them must hold (`or`, and an iteration over a literal).
 * - Each membership must hold (see [Membership]).
 *
 * [args] are the args of a function rule. [isVirtual] tells if a ref has rules. All the rules of an index share the
 * [table]. The indices of an operand of `and` or `or` (a scratch in OPA) have the conditions of the enclosing body as
 * [outer]: a var of the operand can name their refs. A scratch does not count its refs in the table.
 * [domains] and [elements] are the locals that iterate a collection: see `Disjunctions.kt` and `Memberships.kt`.
 */
@Rego4kVolatile class RefIndices(
    val args: List<Term>?,
    val isVirtual: (IndexRef) -> Boolean,
    val table: RefTable,
    val outer: List<RefIndex>?,
    val domains: MutableMap<String, Binding>,
    val elements: MutableMap<String, IndexRef>,
) {
    val entries = mutableListOf<RefIndex>()
    val disjunctions = mutableListOf<List<List<RefIndex>>>()
    val memberships = mutableListOf<Membership>()

    /**
     * Reads the conditions of [e] (OPA's `Update`). The index does not read an expression with `with` or `not`.
     * [constants] holds the locals with a constant value: `x := "a"` makes x a name of "a". The function does a checkpoint
     * of the trampoline, so a chain of 10000 `and` or `or` does not overflow the stack.
     */
    suspend fun update(e: Expr, constants: MutableMap<String, Term>) {
        checkpoint()
        if (e.with.isNotEmpty() || e.kind is Not) return
        val expr = plugRefs(e, constants)
        iterationOf(expr)?.let { return updateIteration(expr, it, constants) }
        val t = when (val kind = expr.kind) {
            is Logic.And -> return updateLogicalAnd(kind, constants)
            is Logic.Or -> return updateLogicalOr(kind, constants)
            is TermExpr -> kind.term
            else -> return
        }
        if (t is Ref) {
            if (!updateCollectionKey(t)) updateEq(t, ANY, mutableMapOf())
            return
        }
        if (t !is Call) return
        val operands = t.args
        when (t.opName to operands.size) {
            "eq" to 2 -> if (!updateEqWildcardRef(operands[0], operands[1], constants)) updateEq(operands[0], operands[1], constants)
            "glob.match" to 3 -> updateGlobMatch(operands)
            "internal.member_2" to 2 -> updateMember(operands[0], operands[1], constants)
            "startswith" to 2 -> updateAffix(operands, Affix.PREFIX, constants)
            "strings.any_prefix_match" to 2 -> updateAnyAffixMatch(operands, Affix.PREFIX, constants)
            "endswith" to 2 -> updateAffix(operands, Affix.SUFFIX, constants)
            "strings.any_suffix_match" to 2 -> updateAnyAffixMatch(operands, Affix.SUFFIX, constants)
        }
    }

    /**
     * Each set of conditions that leads to the rule: the [entries], with one alternative of each disjunction. If there
     * are more than [MAX_INDEX_PATHS] sets, only the entries: fewer conditions admit more values, so the result stays
     * correct.
     */
    fun paths(): List<List<RefIndex>> {
        var paths = listOf(entries.toList())
        for (alts in disjunctions) {
            if (paths.size * alts.size > MAX_INDEX_PATHS) return listOf(entries.toList())
            paths = paths.flatMap { path -> alts.map { alt -> path + alt } }
        }
        return paths
    }

    /**
     * Adds [index] to [entries], as OPA's `insert` does. A condition with a value, not an affix, takes the place of the
     * first condition "is defined" of the same ref. Then the var of that condition no longer names the ref. Thus
     * `x := input.a; x == "a"; x in ["b"]` reads only `input.a == "a"`.
     */
    fun insert(index: RefIndex) {
        var seen = false
        for ((pos, other) in entries.withIndex()) {
            if (other.ref != index.ref) continue
            seen = true
            if (other.affix == index.affix && other.member == index.member && other.value == index.value) return
            if (!index.isVar && !index.isAffix && other.isVar) {
                entries[pos] = index
                return
            }
            if (!index.isVar && !other.isVar) {
                alternate(index.ref, if (index.isAffix || other.isAffix) Alternation.TERMINAL else Alternation.CONVERGING)
            }
        }
        if (!seen) count(index.ref, 1)
        entries += index
    }

    /** Records that the rule holds only if one of [alts] holds. One alternative is a set of plain entries. */
    fun require(alts: List<List<RefIndex>>) {
        when (alts.size) {
            0 -> {}
            1 -> alts[0].forEach(::insert)
            else -> {
                alts.forEach { alt -> alt.forEach { count(it.ref, 1) } }
                disjunctions += alts
            }
        }
    }

    /** Adds the membership [m], if the rule does not have it. */
    fun recordMembership(m: Membership) {
        if (m in memberships) return
        memberships += m
        count(table.intern(m.key), 1)
    }

    fun count(ref: IndexRef, n: Int) {
        if (outer == null) table.count(ref, n)
    }

    fun alternate(ref: IndexRef, kind: Alternation) {
        if (outer == null) table.alternate(ref, kind)
    }

    /**
     * The ref that the var [v] names (OPA's `resolveVarToRef`): the ref of the first condition with [v] as its value,
     * or `args[i]` if [v] is the arg i of the function.
     */
    fun resolveVarToRef(v: Var): IndexRef? =
        (entries.asSequence() + outer.orEmpty()).firstOrNull { (it.value as? Var)?.name == v.name }?.ref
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
@Rego4kVolatile fun groundRef(ref: Ref): IndexRef? {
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
