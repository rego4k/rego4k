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
 * ```
 * is two [Expr]s, as is `[x | some x in xs; x > 1]`'s.
 */
typealias Body = List<Expr>
