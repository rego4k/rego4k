package rego4k.compiler

import rego4k.ast.Rule
import rego4k.ast.RuleKind
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.values.Bool
import rego4k.optins.Rego4kVolatile

/**
 * True if [rules], the rules at one path of the data document, always give a value, as OPA's compiler sees it
 * (`isRefToKnownDefinedRule`). This is so if one of the rules is a default rule, if the rules are multi-value rules,
 * or if there is only one rule and it is constant. Functions never give a value at a path.
 *
 * In a template string, OPA puts the set of a ref to such rules, not a closure (see `placeholder` in the resolution).
 */
@Rego4kVolatile fun alwaysDefined(rules: List<Rule>): Boolean {
    val first = rules.firstOrNull() ?: return false
    if (first.kind == RuleKind.FUNCTION) return false
    return rules.any { it is Rule.Default } || first.kind == RuleKind.MULTI || (rules.size == 1 && isConstantRule(first))
}

/**
 * True if [rule] has no body, and only scalars in its head (`isConstantRule` in OPA). As in OPA, the body `true`
 * is no body. A default rule has no body.
 *
 * ```rego
 * r := 1          # constant
 * r.a := "x"      # constant
 * r := [1]        # not constant: OPA counts only scalars
 * ```
 */
@Rego4kVolatile fun isConstantRule(rule: Rule): Boolean {
    val body = (rule as? Rule.Defined)?.body.orEmpty()
    val noBody = body.isEmpty() || body.singleOrNull()?.let { it.with.isEmpty() && it.kind == TermExpr(Scalar(Bool.TRUE)) } == true
    val head = rule.head
    return noBody && isScalar(head.key) && isScalar(head.value) && head.ref.path.all { it is Scalar }
}

/** True if [t] is absent or a scalar. */
private fun isScalar(t: Term?) = t == null || t is Scalar
