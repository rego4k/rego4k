package rego4k.ast.terms

import rego4k.ast.sources.Location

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
data class Var @JvmOverloads constructor(val name: String, override val location: Location? = null) : Term {
    override fun equals(other: Any?) = other is Var && other.name == name
    override fun hashCode() = name.hashCode()

    /**
     * True for `_`, or for a wildcard that the parser generated for `_`.
     * A wildcard matches anything and is never reported.
     */
    val isWildcard get() = name.startsWith("\$_") || name == "_"
}
