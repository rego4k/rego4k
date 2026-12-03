package rego4k.ast.exprkinds

/**
 * The kind of an [rego4k.ast.Expr]. It tells what the expression does:
 *
 * ```rego
 * input.user == "alice"            # TermExpr(equal(input.user, "alice")): a term or call as a statement
 * some x, y                        # SomeDecl([x, y]): declares local variables
 * some x in xs                     # SomeIn(value = x, collection = xs): iterates a collection
 * every x in xs { x > 0 }          # Every(value = x, domain = xs, body = [TermExpr(gt(x, 0))])
 * not deny                         # Not(Expr(TermExpr(deny)))
 * not { a; b }                     # Not(Expr(Block([TermExpr(a), TermExpr(b)]))): with `import rego.v2`
 * a or b                           # Logic.Or(Expr(TermExpr(a)), Expr(TermExpr(b))): with `import rego.v2`
 * ```
 *
 * The `#` comments show the AST in a short notation:
 * - Variables and literals have the same form as in Rego, for example `x`, `"a"` and `1`.
 * - Refs also have the same form as in Rego. For example, `input.user` means `Ref(input, ["user"])`.
 * - A call has the form `op(args)`, where `op` is the operator name. For example, `a + b` is `plus(a, b)`.
 * - Each other node shows the name of its class.
 */
sealed interface ExprKind
