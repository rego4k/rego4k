package rego4k.ast

import rego4k.ast.exprkinds.*
import rego4k.ast.sources.Location

/**
 * One expression of a [Body]. It holds:
 * - What the expression does ([kind]). `not` is a kind too: [Not].
 * - Any `with` modifiers. While the evaluator evaluates the expression, these modifiers replace parts of `input`
 *   or `data`, or a function.
 *
 * ```rego
 * input.user == "alice"                # Expr(TermExpr(equal(input.user, "alice")))
 * not deny                             # Expr(Not(Expr(TermExpr(deny))))
 * allow with input.user as "bob"       # Expr(TermExpr(allow), with = [With(input.user, "bob")])
 * ```
 */
data class Expr(
    val kind: ExprKind,
    /** The `with target as value` modifiers. The evaluator applies them in order. */
    val with: List<With> = emptyList(),
    val location: Location? = null,
)
