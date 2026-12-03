package rego4k.ast

/**
 * The body of a rule or a comprehension. It is a list of expressions that must all succeed.
 * The evaluator evaluates the expressions in order. Before that, the compiler changes their order for safety.
 * A body puts each expression on its own line, or separates the expressions with `;`.
 * For example, the body of the `allow` rule below has two [Expr]s.
 * The body of `[x | some x in xs; x > 1]` also has two [Expr]s:
 *
 * ```rego
 * allow if {
 *     input.user == "alice"
 *     input.method == "GET"
 * }
 * # body = [TermExpr(equal(input.user, "alice")), TermExpr(equal(input.method, "GET"))]
 *
 * [x | some x in xs; x > 1]
 * # body = [SomeIn(value = x, collection = xs), TermExpr(gt(x, 1))]
 * ```
 * Each element is an [Expr]. The comments show the kind of each [Expr].
 * For the notation, see [rego4k.ast.terms.Term].
 */
typealias Body = List<Expr>
