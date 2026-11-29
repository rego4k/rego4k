package rego4k.ast

import rego4k.ast.exprkind.*

/**
 * One expression of a [Body]: what it does ([kind]), whether it is negated with `not`, and any `with`
 * modifiers that replace parts of `input` or `data` (or a function) while it is evaluated.
 *
 * ```rego
 * input.user == "alice"                # Expr(TermExpr(equal(input.user, "alice")))
 * not deny                             # Expr(TermExpr(deny), negated = true)
 * allow with input.user as "bob"       # Expr(TermExpr(allow), with = [With(input.user, "bob")])
 * not allow with data.admins as []     # Expr(TermExpr(allow), negated = true, with = [With(data.admins, ArrayTerm([]))])
 * ```
 */
data class Expr(
    val kind: ExprKind,
    /** `not expr`: succeeds, binding nothing, when [kind] has no solution. */
    val negated: Boolean = false,
    /** `with target as value` modifiers, applied in order. */
    val with: List<With> = emptyList(),
    val location: Location? = null,
)
