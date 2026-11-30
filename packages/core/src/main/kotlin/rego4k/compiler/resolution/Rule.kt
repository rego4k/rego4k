package rego4k.compiler.resolution

import rego4k.ast.Expr
import rego4k.ast.Head
import rego4k.ast.Rule
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.Call
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.traversals.collectVars
import rego4k.evaluator.documents.isPattern
import rego4k.parser.body

// The resolution of rules: the head, the parameters of functions, and the body.

internal fun Resolver.resolveDefault(rule: Rule.Default): Rule.Default {
    val scope = Scope(null)
    val args = rule.head.args?.map { declareArg(it, scope) }
    return rule.copy(head = resolveHead(rule.head, args, scope))
}

/** Resolves one branch of a rule. Its `else` branches are resolved separately, so the result has no `else` branches. */
internal fun Resolver.resolveDefined(rule0: Rule.Defined): Rule.Defined {
    val rule = liftArgs(rule0)
    val scope = Scope(null)
    val args = rule.head.args?.map { declareArg(it, scope) }
    val body = resolveBody(rule.body, scope)
    val head = resolveHead(rule.head, args, scope)
    val bound = mutableSetOf<String>()
    args?.forEach { collectVars(it, bound, false) }
    return rule.copy(head = head, body = safety.reorder(body, bound), elseRule = null)
}

private fun Resolver.resolveHead(head: Head, args: List<Term>?, scope: Scope) = head.copy(
    ref = resolveHeadRef(head.ref, scope),
    args = args,
    key = head.key?.let { resolveTerm(it, scope) },
    value = head.value?.let { resolveTerm(it, scope) },
)

/** The full ref of a rule head: `p[x]` in `package a` is `data.a.p[x]`. */
private fun Resolver.resolveHeadRef(ref: Ref, scope: Scope): Ref {
    val head = ref.headVar!!.name
    val base = globals[head] ?: Ref(Var("data"), emptyList()) // This case does not occur for packages.
    return Ref(base.head, base.path + ref.path.map { resolveTerm(it, scope) })
}

/**
 * Moves each function parameter that is not a pattern into the body.
 * `f($"{x}") := 1 if { x = "a" }` becomes `f($arg0) := 1 if { x = "a"; $arg0 = $"{x}" }`.
 */
private fun Resolver.liftArgs(rule: Rule.Defined): Rule.Defined {
    val args = rule.head.args ?: return rule
    if (args.all { isPattern(it) }) return rule
    val extra = mutableListOf<Expr>()
    val newArgs = args.map { a ->
        if (isPattern(a)) a else {
            val v = Var("\$arg${names.next()}")
            extra += Expr(TermExpr(Call(Ref(Var("eq"), emptyList()), listOf(v, a), rule.location)), location = rule.location)
            v
        }
    }
    return rule.copy(head = rule.head.copy(args = newArgs), body = rule.body + extra)
}

/** A term that a value can be unified with directly: vars, scalars, and arrays and objects of patterns. */
private fun isPattern(t: Term): Boolean = when (t) {
    is Var, is Scalar -> true
    is ArrayTerm -> t.items.all { isPattern(it) }
    is ObjectTerm -> t.entries.all { (k, v) -> k is Scalar && isPattern(v) }
    else -> false
}
