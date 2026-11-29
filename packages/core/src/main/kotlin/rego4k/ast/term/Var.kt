package rego4k.ast.term

/**
 * A variable. Unification binds it while the evaluator evaluates the body.
 *
 * ```rego
 * x := 1                      # assign(x, 1): Var("x")
 * some i; input.users[i]      # SomeDecl([Var("i")]), then input.users[i] = Ref(input, ["users", Var("i")])
 * input.users[_]              # Ref(input, ["users", Var("$_0")]): each `_` becomes a fresh wildcard, $_0, $_1, ...
 * ```
 * The parser or the compiler generates the names that start with `$`. These names never clash with user names.
 */
data class Var(val name: String) : Term {
    /**
     * True for `_`, or for a wildcard that the parser generated for `_`.
     * A wildcard matches anything and is never reported.
     */
    val isWildcard get() = name.startsWith("\$_") || name == "_"
    /**
     * True for a name that the parser or the compiler made, which starts with `$`.
     * False for a name from the source.
     */
    val isGenerated get() = name.startsWith("$")
}
