package rego4k.ast

/**
 * A rule or comprehension body: expressions that must all succeed, evaluated in order (after the compiler has
 * reordered them for safety). Written as lines or `;`-separated, e.g. the body of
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
 * is two [Expr]s, as is `[x | some x in xs; x > 1]`'s. Each element is an [Expr]; the comments show its kind
 * (notation: see [rego4k.ast.term.Term]).
 */
typealias Body = List<Expr>
