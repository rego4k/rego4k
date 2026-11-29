package rego4k.ast.term

/**
 * An object literal. Keys may be any terms, not only strings.
 *
 * ```rego
 * {}                              # ObjectTerm([])
 * {"user": u, "admin": true}      # ObjectTerm([Scalar("user") to Var("u"), Scalar("admin") to Scalar(true)])
 * {1: "one", [1, 2]: "pair"}      # non-string keys
 * ```
 */
data class ObjectTerm(val entries: List<Pair<Term, Term>>) : Term
