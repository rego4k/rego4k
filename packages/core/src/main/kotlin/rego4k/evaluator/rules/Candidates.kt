package rego4k.evaluator.rules

import rego4k.ast.Rule
import rego4k.ast.RuleKind
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.compiler.compiled.RuleNode
import rego4k.evaluator.Evaluator
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.documents.baseDoc
import rego4k.evaluator.documents.indexTerm
import rego4k.evaluator.documents.meets
import rego4k.evaluator.rules.indexes.Candidate
import rego4k.evaluator.rules.indexes.RuleIndex
import rego4k.evaluator.rules.indexes.conditions.IndexRef
import rego4k.evaluator.tracers.Tracing
import rego4k.values.Str
import rego4k.values.Value
import rego4k.values.index
import java.util.Collections
import java.util.IdentityHashMap

// The rules that OPA's rule index keeps as candidates (see RuleIndex).

/**
 * The rules of [node] that OPA's rule index keeps as candidates in [ctx], for a function call with [args] (null for
 * rules). Each candidate is a rule with its `else` branches that the index keeps. As in OPA, the rules of a node are
 * its functions, its complete rules, or the partial rules of [nodeRules]. The index has no `default` rule.
 */
internal fun Evaluator.candidates(node: RuleNode, args: List<Value>?, ctx: Ctx): List<Candidate> =
    ruleIndex(node).lookup { resolve(it, args, ctx) }

/**
 * Gives the [rego4k.evaluator.tracers.TraceEvent.Index] of the [candidates] of [node] at the data [path] to [tracing]:
 * the locations of the branches that the index keeps, and of the branches that it skips.
 */
internal fun Evaluator.traceIndex(tracing: Tracing, node: RuleNode, path: List<Value>, candidates: List<Candidate>) {
    val kept = Collections.newSetFromMap(IdentityHashMap<Rule.Defined, Boolean>())
    candidates.forEach { kept += it.branches }
    val (evaluated, skipped) = ruleIndex(node).branches.partition { it in kept }
    tracing.index(path, evaluated.map { it.location }, skipped.map { it.location })
}

/** The rule index of [node], built at its first use. See [candidates]. */
private fun Evaluator.ruleIndex(node: RuleNode): RuleIndex = ruleIndexMemo.getOrPut(node) {
    val groups = when {
        node.hasFunctions -> node.rules.filter { it.kind == RuleKind.FUNCTION && !it.isDefault }.map { it.elseChain }
        node.hasCompleteRules -> node.rules.filter { it.kind != RuleKind.FUNCTION && !it.isDefault }.map { it.elseChain }
        else -> nodeRules(node).map { listOf(it.branch) }
    }
    val complete = node.hasFunctions || node.hasCompleteRules
    RuleIndex(groups, { it.root == "data" && isVirtual(it.path) }, mayEarlyExit = complete && earlyExit(groups))
}

/**
 * The value at [ref] in [ctx], for a function call with [args], as OPA's index reads it (`evalResolver.Resolve`). As
 * OPA's index does, it does not evaluate a lazy `with` value (see [indexTerm]).
 */
private fun Evaluator.resolve(ref: IndexRef, args: List<Value>?, ctx: Ctx): Term? =
    if (ctx.lazyOverrides.any { it.root == ref.root && meets(it.path, ref.path) }) {
        indexTerm(ref.root, ref.path, ctx)
    } else {
        when (ref.root) {
            "data" -> baseDoc(ref.path, ctx)
            "input" -> ref.path.fold(ctx.input) { v, key -> v?.index(key) }
            else -> ref.path.drop(1).fold(args?.get(ref.path.first().toString().toInt())) { v, key -> v?.index(key) }
        }?.let(::Scalar)
    }

/** Returns true if the data path [path] has rules, so OPA does not index it (`TreeNode.isVirtual`). */
private fun Evaluator.isVirtual(path: List<Value>): Boolean {
    var node = root
    for (key in path) {
        node = (key as? Str)?.let { node.children[it.value] } ?: return false
        if (node.rules.isNotEmpty()) return true
    }
    return true
}
