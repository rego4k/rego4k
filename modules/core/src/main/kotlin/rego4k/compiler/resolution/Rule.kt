package rego4k.compiler.resolution

import rego4k.ast.Head
import rego4k.ast.Rule
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.values.Str
import rego4k.ast.traversals.collectVars
import rego4k.ast.traversals.isRootDocument
import rego4k.trampolines.Trampoline
import rego4k.parser.body
import rego4k.optins.Rego4kVolatile

// The resolution of rules: the head, the parameters of functions, and the body.

@Rego4kVolatile fun Resolver.resolveDefault(rule: Rule.Default): Rule.Default = Trampoline.run {
    val scope = Scope(null)
    val args = rule.head.args?.map { declareArg(it, scope) }
    rule.copy(head = resolveHead(rule.head, args, scope))
}

/** Resolves one branch of a rule. Its `else` branches are resolved separately, so the result has no `else` branches. */
@Rego4kVolatile fun Resolver.resolveDefined(rule0: Rule.Defined): Rule.Defined = Trampoline.run {
    val rule = liftHeadTerms(rule0)
    val scope = Scope(null)
    val args = rule.head.args?.map { declareArg(it, scope) }
    val body = resolveBody(rule.body, scope)
    val head = resolveHead(rule.head, args, scope)
    val bound = mutableSetOf<String>()
    args?.forEach { collectVars(it, bound, false) }
    rule.copy(head = head, body = order(body, bound::contains, listOfNotNull(head.ref, head.key, head.value)), elseRule = null)
}

private suspend fun Resolver.resolveHead(head: Head, args: List<Term>?, scope: Scope) = head.copy(
    ref = resolveHeadRef(head.ref, scope),
    args = args,
    key = head.key?.let { resolveTerm(it, scope) },
    value = head.value?.let { resolveTerm(it, scope) },
)

/**
 * The full ref of a rule head: `p[x]` in `package a` is `data.a.p[x]`.
 * As in OPA, an import does not change the head: after `import data.q.p`, the rule `p` is still `data.a.p`.
 */
private suspend fun Resolver.resolveHeadRef(ref: Ref, scope: Scope): Ref {
    val base = (pkg!! + ref.headVar!!.name).map { Scalar(Str(it)) }
    return Ref(Var("data"), base + ref.path.map { resolveTerm(it, scope) })
}

/**
 * Moves the terms of the head that need an evaluation into the body (see [MovedTerms]), in the order of OPA's stages:
 * 1. Each term of the head ref that is not a var or a scalar (`rewriteRuleHeadRefs`): `r[data.d.k] := 1` becomes
 *    `r[$term0] := 1 if { $term0 = data.d.k }`. `input` and `data` move too, because they are refs in OPA.
 * 2. The calls of each function parameter (`rewriteExprTermsInHead`), also in a key of an object or in a set. Then
 *    each parameter, the key and the value if they need an evaluation (`rewriteRefsInHead`). A var of a moved call
 *    stays in the parameter, and it is not bound when the args are unified. Thus such a function never matches, as in OPA.
 *
 * ```rego
 * f({upper("a"): 1}) := 1      # f({$term0: 1}) := 1 if { $term0 = upper("a") }
 * f({input.k: 1}) := 1         # f($term0) := 1 if { $term0 = {input.k: 1} }
 * ```
 */
private fun Resolver.liftHeadTerms(rule: Rule.Defined): Rule.Defined {
    val moved = MovedTerms(names, rule.location)
    val ref = rule.head.ref.let { r -> Ref(r.head, r.path.map { if ((it is Var && !isRootDocument(it)) || it is Scalar) it else moved.move(it) }) }
    val head = rule.head.copy(
        ref = ref,
        args = rule.head.args?.map { moved.moveIfEvaluated(moved.moveCalls(it)) },
        key = rule.head.key?.let(moved::moveIfEvaluated),
        value = rule.head.value?.let(moved::moveIfEvaluated),
    )
    return rule.copy(head = head, body = rule.body + moved.body)
}
