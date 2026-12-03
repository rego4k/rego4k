package rego4k.compiler.compiled

import rego4k.ast.Body
import rego4k.ast.terms.Term
import rego4k.parser.body

/**
 * A query after compilation: its body, resolved and reordered for safety, and the vars that the results show. If the
 * query has one expression, [value] is the term of the value of the expression: a var or `true` (see
 * [rego4k.compiler.QueryCaptures.Captured]). If the query has more expressions, it is null.
 */
class CompiledQuery(val body: Body, val resultVars: List<String>, val value: Term?)
