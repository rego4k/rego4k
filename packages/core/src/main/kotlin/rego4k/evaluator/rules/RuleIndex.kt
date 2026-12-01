package rego4k.evaluator.rules

import rego4k.ast.Rule
import rego4k.compiler.compiled.CompiledRule
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.ast.traversals.terms
import rego4k.evaluator.Evaluator
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.documents.baseDoc
import rego4k.evaluator.documents.indexTerm
import rego4k.evaluator.documents.meets
import rego4k.parser.body
import rego4k.values.Num
import rego4k.values.Str
import rego4k.values.Value
import rego4k.values.index

// The rule index of OPA (`v1/ast/index.go`): it excludes the rules whose conditions on the input, the base data or the
// args of a function cannot hold. OPA does not evaluate these rules, so their errors and conflicts do not occur.

/**
 * Returns true if OPA's rule index keeps [branch] (a rule or an `else` branch) as a candidate, in [ctx], for a
 * function call with [args] (null for a rule). The evaluator supports the conditions that the index of OPA reads from
 * an expression of the body without `with` and `not`:
 * - `ref = value`, `value = ref`, `ref == value` and `ref := value`, with a constant value: the ref must have this value.
 * - `x := ref` or `x = ref`, and a ref alone: the ref must be defined. Then x is a name of the ref.
 * - A ref in an arg of a call: the ref must be defined, because OPA moves it into `x = ref` (see [movedRefs]).
 * - `x := value`: x is a name of the constant value.
 *
 * A ref is `input` or `data` with a path of constants (OPA does not index a ref to rules), an arg of the function, or
 * a name of such a ref. A rule with a `print` call is always a candidate, because OPA must not lose its output.
 * An excluded rule cannot succeed, so the index changes only which errors occur.
 *
 * ```rego
 * allow if {
 *     1 / 0 == 1
 *     input.role == "admin"
 * }
 * # With input.role = "user", OPA does not evaluate the rule, so the error of 1 / 0 does not occur.
 * ```
 */
internal fun Evaluator.indexKeeps(branch: Rule.Defined, args: List<Value>?, ctx: Ctx): Boolean {
    if (branch.terms().any { it is Call && it.opName == "print" }) return true
    val names = HashMap<String, IndexRef>()
    val constants = HashMap<String, Value>()
    fun indexRef(t: Term): IndexRef? = when (t) {
        is Var -> names[t.name] ?: branch.head.args?.indexOf(t)?.takeIf { it >= 0 }?.let { IndexRef("args", listOf(Num(it))) }
            ?: if (t.name == "input" || t.name == "data") indexRef(Ref(t, emptyList())) else null
        is Ref -> {
            val head = (t.head as? Var)?.name ?: return null
            val path = t.path.map { p -> (p as? Scalar)?.value ?: (p as? Var)?.let { v -> constants[v.name] } ?: return null }
            when (head) {
                "input", "data" -> IndexRef(head, path).takeIf { head == "input" || !isVirtual(path) }
                else -> names[head]?.let { IndexRef(it.root, it.path + path) }
            }
        }
        else -> null
    }
    fun constant(t: Term): Value? = (t as? Scalar)?.value ?: (t as? Var)?.let { constants[it.name] }
    for (e in branch.body) {
        val t = (e.kind as? TermExpr)?.term ?: continue
        if (e.with.isNotEmpty()) continue
        if (t is Ref) {
            val ref = indexRef(t)
            if (ref != null && !holds(ref, null, args, ctx)) return false
            continue
        }
        if (t !is Call) continue
        if (movedRefs(t).any { moved -> indexRef(moved)?.let { !holds(it, null, args, ctx) } == true }) return false
        if (t.args.size != 2 || t.opName !in EQUALITIES) continue
        for ((a, b) in listOf(t.args[0] to t.args[1], t.args[1] to t.args[0])) {
            val ref = indexRef(a)
            val value = constant(b)
            if (ref != null && value != null) {
                if (!holds(ref, value, args, ctx)) return false
                break
            }
            if (ref != null && b is Var) {
                if (!holds(ref, null, args, ctx)) return false
                if (t.opName != "equal") names.putIfAbsent(b.name, ref)
                break
            }
            if (a is Var && b is Scalar && t.opName != "equal") constants[a.name] = b.value
        }
    }
    return true
}

private val EQUALITIES = setOf("eq", "assign", "equal")

/**
 * The refs of the call [t] that OPA moves into expressions of their own, `__localN__ = ref` (`rewriteDynamics`), before
 * its index reads the body. Thus each of these refs must be defined. They are the refs in the args of a call, in
 * composites too, but not in closures. An operand of an equality that is a ref stays, but the refs in its path move.
 * The equalities are `=` and `:=`, and also `==` in a module, because OPA makes it `=` there.
 */
private fun movedRefs(t: Call): List<Ref> {
    val out = mutableListOf<Ref>()
    fun moved(term: Term) {
        when (term) {
            is Ref -> { term.path.forEach(::moved); out += term }
            is ArrayTerm -> term.items.forEach(::moved)
            is SetTerm -> term.items.forEach(::moved)
            is ObjectTerm -> term.entries.forEach { (k, v) -> moved(k); moved(v) }
            else -> {}
        }
    }
    for (arg in t.args) if (t.opName in EQUALITIES && arg is Ref) arg.path.forEach(::moved) else moved(arg)
    return out
}

/**
 * The branches of each of the [rules] that OPA's rule index keeps as candidates (see [indexKeeps]), for a function call
 * with [args] (null for rules). A rule with no candidate branch is not in the list. An excluded branch is not
 * evaluated, and the next `else` branch takes its place, as in OPA (`baseDocEqIndex.gather`).
 */
internal fun Evaluator.candidates(rules: List<CompiledRule>, args: List<Value>?, ctx: Ctx): List<List<Rule.Defined>> =
    rules.map { r -> r.elseChain.filter { indexKeeps(it, args, ctx) } }.filter { it.isNotEmpty() }

/**
 * A ref that the index reads: its [root] and its [path]. The root is `input`, `data`, or `args` for the args of a
 * function call. For example, `x.a` with the first arg x is `args[0].a` (OPA's `FunctionArgRootDocument`).
 */
private class IndexRef(val root: String, val path: List<Value>)

/**
 * Returns true if [ref] is defined in [ctx], for a function call with [args], and if [value] is not null, if [ref] has
 * [value]. As OPA's index does, it does not evaluate a lazy `with` value (see [indexTerm]).
 */
private fun Evaluator.holds(ref: IndexRef, value: Value?, args: List<Value>?, ctx: Ctx): Boolean {
    if (ctx.lazyOverrides.any { it.root == ref.root && meets(it.path, ref.path) }) {
        val term = indexTerm(ref.root, ref.path, ctx) ?: return false
        return value == null || (term as? Scalar)?.value == value
    }
    val found = when (ref.root) {
        "data" -> baseDoc(ref.path, ctx)
        "input" -> ref.path.fold(ctx.input) { v, key -> v?.index(key) }
        else -> ref.path.drop(1).fold(args?.get(ref.path.first().toString().toInt())) { v, key -> v?.index(key) }
    } ?: return false
    return value == null || found == value
}

/** Returns true if the data path [path] has rules, so OPA does not index it (`TreeNode.isVirtual`). */
private fun Evaluator.isVirtual(path: List<Value>): Boolean {
    var node = root
    for (key in path) {
        node = (key as? Str)?.let { node.children[it.value] } ?: return false
        if (node.rules.isNotEmpty()) return true
    }
    return true
}
