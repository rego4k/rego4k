package rego4k.compiler

import rego4k.values.Str
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.traversals.terms
import rego4k.optins.Rego4kVolatile

// Paths in the data document, from the refs of packages and rule heads.

/** The path of a package: `package a.b` is `["a", "b"]`. */
@Rego4kVolatile fun packagePath(ref: Ref): List<String> =
    listOf((ref.head as Var).name) + ref.path.map { ((it as Scalar).value as Str).value }

/**
 * Splits the ref of a rule head into its ground prefix (the leading names) and the terms after it.
 * For example `p.q[x]` is `["p", "q"]` and `[x]`.
 */
@Rego4kVolatile fun headPath(ref: Ref): Pair<List<String>, List<Term>> {
    val terms = if (ref.headVar?.name == "data") ref.path else listOf(Scalar(Str(ref.headVar!!.name))) + ref.path
    val ground = terms.takeWhile { it is Scalar && it.value is Str }.map { ((it as Scalar).value as Str).value }
    return ground to terms.drop(ground.size)
}
