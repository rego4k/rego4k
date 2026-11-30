package rego4k.ast.terms

/**
 * An object literal. Its keys can be any terms, not only strings.
 *
 * ```rego
 * {}                              # ObjectTerm([])
 * {"user": u, "admin": true}      # ObjectTerm([("user", u), ("admin", true)])
 * {1: "one", [1, 2]: "pair"}      # ObjectTerm([(1, "one"), (ArrayTerm([1, 2]), "pair")]): keys needn't be strings
 * ```
 */
data class ObjectTerm(val entries: List<Pair<Term, Term>>) : Term
