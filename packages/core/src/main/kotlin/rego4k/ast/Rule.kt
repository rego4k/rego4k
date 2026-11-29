package rego4k.ast

import rego4k.Value

/**
 * A rule: either a [Default] value or a [Defined] rule, whose [head] holds when its body succeeds.
 * (Notation in the comments: see [rego4k.ast.term.Term].)
 *
 * ```rego
 * default allow := false
 * # Rule.Default(Head(ref = allow, value = false, assign = true))
 *
 * allow if {
 *     some role in input.roles
 *     role == "admin"
 * }
 * # Rule.Defined(Head(ref = allow), body = [SomeIn(value = role, collection = input.roles), TermExpr(equal(role, "admin"))])
 * ```
 */
sealed interface Rule {
    val head: Head
    val location: Location?
    /** Normalised `# METADATA` annotations (an object including `scope`), if any. */
    val annotations: Value?

    /** Function if the head has arguments, multi-value if it has a `contains` key, otherwise single-value. */
    val kind: RuleKind
        get() = when {
            head.args != null -> RuleKind.FUNCTION
            head.key != null -> RuleKind.MULTI
            else -> RuleKind.SINGLE
        }

    /**
     * `default p := v`: the value when no other definition of the rule applies. It has no body and no `else`,
     * and its head always has a value; it is a single-value rule or a function, never a `contains` rule.
     *
     * ```rego
     * default allow := false
     * # Rule.Default(Head(ref = allow, value = false, assign = true))
     *
     * default limit(_) := 10
     * # Rule.Default(Head(ref = limit, args = [_], value = 10, assign = true))
     * ```
     */
    data class Default(
        override val head: Head,
        override val location: Location? = null,
        override val annotations: Value? = null,
    ) : Rule

    /**
     * A rule with a [body]: its head holds for each way the body succeeds. An empty body always succeeds.
     *
     * ```rego
     * allow if input.user == "admin"
     * # Rule.Defined(Head(ref = allow), body = [TermExpr(equal(input.user, "admin"))])
     *
     * grade(score) := "A" if score >= 90
     * else := "B" if score >= 80
     * else := "C"
     * # Rule.Defined(Head(ref = grade, args = [score], value = "A", assign = true), body = [TermExpr(gte(score, 90))],
     * #     elseRule = Rule.Defined(Head(ref = grade, args = [score], value = "B", assign = true), body = [TermExpr(gte(score, 80))],
     * #         elseRule = Rule.Defined(Head(ref = grade, args = [score], value = "C", assign = true), body = [])))
     * ```
     */
    data class Defined(
        override val head: Head,
        val body: Body,
        /** The next `else` branch, tried when this rule's body fails; it has its own head value and body. */
        val elseRule: Defined? = null,
        override val location: Location? = null,
        override val annotations: Value? = null,
    ) : Rule
}
