package rego4k.compiler.resolution

import rego4k.ast.Head
import rego4k.ast.Rule
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.values.Str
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
    val rule = liftHeadTerms(rule0)
    val scope = Scope(null)
    val args = rule.head.args?.map { declareArg(it, scope) }
    val body = resolveBody(rule.body, scope)
    val head = resolveHead(rule.head, args, scope)
    val bound = mutableSetOf<String>()
    args?.forEach { collectVars(it, bound, false) }
    return rule.copy(head = head, body = order(body, bound::contains, listOfNotNull(head.ref, head.key, head.value)), elseRule = null)
}

private fun Resolver.resolveHead(head: Head, args: List<Term>?, scope: Scope) = head.copy(
    ref = resolveHeadRef(head.ref, scope),
    args = args,
    key = head.key?.let { resolveTerm(it, scope) },
    value = head.value?.let { resolveTerm(it, scope) },
)

/**
 * The full ref of a rule head: `p[x]` in `package a` is `data.a.p[x]`.
 * As in OPA, an import does not change the head: after `import data.q.p`, the rule `p` is still `data.a.p`.
 */
private fun Resolver.resolveHeadRef(ref: Ref, scope: Scope): Ref {
    val base = (pkg!! + ref.headVar!!.name).map { Scalar(Str(it)) }
    return Ref(Var("data"), base + ref.path.map { resolveTerm(it, scope) })
}

/**
 * Moves the terms of the head that need an evaluation into the body (see [MovedTerms]), in the order of OPA's stages:
 * 1. Each term of the head ref that is not a var or a scalar (`rewriteRuleHeadRefs`): `r[data.d.k] := 1` becomes
 *    `r[$term0] := 1 if { $term0 = data.d.k }`.
 * 2. Each function parameter that is not a pattern, and the key and the value if they need an evaluation.
 */
private fun Resolver.liftHeadTerms(rule: Rule.Defined): Rule.Defined {
    val moved = MovedTerms(names, rule.location)
    val ref = rule.head.ref.let { r -> Ref(r.head, r.path.map { if (it is Var || it is Scalar) it else moved.move(it) }) }
    val head = rule.head.copy(
        ref = ref,
        args = rule.head.args?.map { if (isPattern(it)) it else moved.move(it) },
        key = rule.head.key?.let(moved::moveIfEvaluated),
        value = rule.head.value?.let(moved::moveIfEvaluated),
    )
    return rule.copy(head = head, body = rule.body + moved.body)
}

/** A term that a value can be unified with directly: vars, scalars, and arrays and objects of patterns. */
private fun isPattern(t: Term): Boolean = when (t) {
    is Var, is Scalar -> true
    is ArrayTerm -> t.items.all { isPattern(it) }
    is ObjectTerm -> t.entries.all { (k, v) -> k is Scalar && isPattern(v) }
    else -> false
}
