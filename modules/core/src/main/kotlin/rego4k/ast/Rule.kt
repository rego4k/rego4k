package rego4k.ast

import rego4k.ast.annotations.Annotation
import rego4k.ast.sources.Location
import rego4k.ast.sources.Span
import rego4k.parser.body

/**
 * A rule. It is a [Default] value or a [Defined] rule. The [head] of a [Defined] rule holds when its body succeeds.
 * For the notation in the comments, see [rego4k.ast.terms.Term].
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

    /**
     * The source text of the rule, with its `else` branches. An `else` branch has no span of its own.
     * A rule of a more body (`p if { a } { b }`) has no span: the span of the first rule holds all the bodies.
     */
    val span: Span?
    /** The `# METADATA` blocks of the rule, in the order of the source. */
    val annotations: List<Annotation>

    /**
     * The kind of the rule:
     * - If the head has arguments, the rule is a function.
     * - If the head has a `contains` key, the rule is multi-value.
     * - Otherwise, the rule is single-value.
     */
    val kind: RuleKind
        get() = when {
            head.args != null -> RuleKind.FUNCTION
            head.key != null -> RuleKind.MULTI
            else -> RuleKind.SINGLE
        }

    /**
     * `default p := v`: the value of the rule when no other definition of the rule applies.
     * A default rule has no body and no `else` branch. Its head always has a value.
     * It is a single-value rule or a function. It is never a `contains` rule.
     *
     * ```rego
     * default allow := false
     * # Rule.Default(Head(ref = allow, value = false, assign = true))
     *
     * default limit(_) := 10
     * # Rule.Default(Head(ref = limit, args = [_], value = 10, assign = true))
     * ```
     */
    data class Default @JvmOverloads constructor(
        override val head: Head,
        override val location: Location? = null,
        override val annotations: List<Annotation> = emptyList(),
        override val span: Span? = null,
    ) : Rule

    /**
     * A rule with a [body]. Its head holds for each way that the body succeeds. An empty body always succeeds.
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
    data class Defined @JvmOverloads constructor(
        override val head: Head,
        val body: Body,
        /**
         * The next `else` branch. If the body of this rule fails, the evaluator tries this branch.
         * The branch has its own head value and body.
         */
        val elseRule: Defined? = null,
        override val location: Location? = null,
        override val annotations: List<Annotation> = emptyList(),
        override val span: Span? = null,
    ) : Rule
}

/**
 * The three kinds of rule. [Rule.kind] gets the kind of a rule from its [Head]:
 *
 * ```rego
 * allow if input.admin                 # SINGLE    Head(ref = allow): one value, here true
 * max_age := 30                        # SINGLE    Head(ref = max_age, value = 30, assign = true)
 * roles[user] := r if { ... }          # SINGLE    Head(ref = roles[user], value = r, assign = true): one value per key
 * admins contains u if { ... }         # MULTI     Head(ref = admins, key = u): contributes members to a set
 * double(x) := y if { y := x * 2 }     # FUNCTION  Head(ref = double, args = [x], value = y, assign = true)
 * ```
 */
enum class RuleKind { SINGLE, MULTI, FUNCTION }
