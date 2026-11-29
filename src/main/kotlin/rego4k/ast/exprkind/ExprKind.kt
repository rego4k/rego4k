package rego4k.ast.exprkind

/**
 * What an [rego4k.ast.Expr] does:
 *
 * ```rego
 * input.user == "alice"            # TermExpr(equal(input.user, "alice")): a term or call as a statement
 * some x, y                        # SomeDecl([x, y]): declares local variables
 * some x in xs                     # SomeIn(value = x, collection = xs): iterates a collection
 * every x in xs { x > 0 }          # Every(value = x, domain = xs, body = [TermExpr(gt(x, 0))])
 * not { a; b }                     # Block([TermExpr(a), TermExpr(b)]), in a negated Expr
 * a or b                           # Logic.Or(Expr(TermExpr(a)), Expr(TermExpr(b))): with `import rego.v2`
 * ```
 *
 * In the `#` comments the AST is abbreviated: variables and literals are written as in Rego (`x`, `"a"`, `1`),
 * refs too (`input.user` is `Ref(input, ["user"])`), calls as `op(args)` by operator name (`a + b` is
 * `plus(a, b)`), and every other node by its class.
 */
sealed interface ExprKind
