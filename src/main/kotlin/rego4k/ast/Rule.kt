package rego4k.ast

import rego4k.Value

/**
 * A rule: a [head] that holds when its [body] succeeds. (Notation in the comments: see [rego4k.ast.term.Term].)
 *
 * ```rego
 * default allow := false
 * # Rule(Head(ref = allow, value = false, assign = true), body = [], isDefault = true)
 *
 * allow if {
 *     some role in input.roles
 *     role == "admin"
 * }
 * # Rule(Head(ref = allow), body = [SomeIn(value = role, collection = input.roles), TermExpr(equal(role, "admin"))])
 *
 * grade(score) := "A" if score >= 90
 * else := "B" if score >= 80
 * else := "C"
 * # Rule(Head(ref = grade, args = [score], value = "A", assign = true), body = [TermExpr(gte(score, 90))],
 * #      elseRule = Rule(Head(ref = grade, args = [score], value = "B", assign = true), body = [TermExpr(gte(score, 80))],
 * #          elseRule = Rule(Head(ref = grade, args = [score], value = "C", assign = true), body = [])))
 * ```
 */
data class Rule(
    val head: Head,
    val body: Body,
    /** `default p := v`: the value when no other definition of the rule applies. */
    val isDefault: Boolean = false,
    /** The next `else` branch, tried when this rule's body fails; it has its own head value and body. */
    val elseRule: Rule? = null,
    val location: Location? = null,
    /** Normalised `# METADATA` annotations (an object including `scope`), if any. */
    val annotations: Value? = null,
) {
    /** Function if the head has arguments, multi-value if it has a `contains` key, otherwise single-value. */
    val kind: RuleKind
        get() = when {
            head.args != null -> RuleKind.FUNCTION
            head.key != null -> RuleKind.MULTI
            else -> RuleKind.SINGLE
        }
}
