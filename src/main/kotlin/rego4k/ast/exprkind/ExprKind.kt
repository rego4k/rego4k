package rego4k.ast.exprkind

/**
 * What an [rego4k.ast.Expr] does:
 *
 * ```rego
 * input.user == "alice"            # TermExpr: a term or call as a statement
 * some x, y                        # SomeDecl: declares local variables
 * some x in xs                     # SomeIn: iterates a collection
 * every x in xs { x > 0 }          # Every: holds for all members
 * not { a; b }                     # Block: a group, here under `not`
 * a or b                           # Logic: and/or, with `import rego.v2` or future.keywords.and/or
 * ```
 */
sealed interface ExprKind
