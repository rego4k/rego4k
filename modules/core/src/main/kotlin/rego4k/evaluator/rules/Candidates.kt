package rego4k.evaluator.rules

import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.compiler.compiled.RuleNode
import rego4k.evaluator.Evaluation
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.documents.baseDoc
import rego4k.evaluator.documents.indexTerm
import rego4k.evaluator.documents.meets
import rego4k.evaluator.rules.indexes.Lookup
import rego4k.evaluator.rules.indexes.conditions.IndexRef
import rego4k.values.Value
import rego4k.values.index
import rego4k.optins.Rego4kVolatile

// The rules that OPA's rule index keeps as candidates (see RuleIndex).

/**
 * The rules of [node] that OPA's rule index keeps as candidates in [ctx], for a function call with [args] (null for
 * rules). Each candidate is a rule with its `else` branches that the index keeps (see [RuleIndexes]).
 */
@Rego4kVolatile fun Evaluation.candidates(node: RuleNode, args: List<Value>?, ctx: Ctx): Lookup =
    ruleIndexes.index(node).lookup { resolve(it, args, ctx) }

/**
 * The value at [ref] in [ctx], for a function call with [args], as OPA's index reads it (`evalResolver.Resolve`). As
 * OPA's index does, it does not evaluate a lazy `with` value (see [indexTerm]).
 */
private fun Evaluation.resolve(ref: IndexRef, args: List<Value>?, ctx: Ctx): Term? =
    if (ctx.lazyOverrides.any { it.root == ref.root && meets(it.path, ref.path) }) {
        indexTerm(ref.root, ref.path, ctx)
    } else {
        when (ref.root) {
            "data" -> baseDoc(ref.path, ctx)
            "input" -> ref.path.fold(ctx.input) { v, key -> v?.index(key) }
            else -> ref.path.drop(1).fold(args?.get(ref.path.first().toString().toInt())) { v, key -> v?.index(key) }
        }?.let(::Scalar)
    }
