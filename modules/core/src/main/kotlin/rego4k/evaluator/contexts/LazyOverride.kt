package rego4k.evaluator.contexts

import rego4k.ast.terms.Term
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/**
 * A `with` value that the evaluator evaluates only when a ref reads its target, as OPA does in a nested body of a query.
 * The [term] replaces the document at [path] in [root] (`input` or `data`). [env] holds the vars of the term.
 * Each [Ctx] evaluates the term in its own documents. See [rego4k.evaluator.documents.readLazy].
 *
 * ```rego
 * x := [1 | true with input as data.nope]     # [1]: no ref reads the input, so data.nope is not evaluated
 * ```
 */
@Rego4kVolatile class LazyOverride(val root: String, val path: List<Value>, val term: Term, val env: Env)
