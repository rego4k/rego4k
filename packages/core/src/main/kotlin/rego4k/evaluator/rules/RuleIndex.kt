package rego4k.evaluator.rules

import rego4k.ast.Rule
import rego4k.compiler.compiled.CompiledRule
import rego4k.ast.terms.*
import rego4k.ast.traversals.terms
import rego4k.evaluator.Evaluator
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.documents.baseDoc
import rego4k.evaluator.documents.indexTerm
import rego4k.evaluator.documents.meets
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.SetV
import rego4k.values.Str
import rego4k.values.Value
import rego4k.values.index

// The rule index of OPA (`v1/ast/index.go`): it excludes the rules whose conditions on the input, the base data or the
// args of a function cannot hold. OPA does not evaluate these rules, so their errors and conflicts do not occur.

/**
 * Returns true if OPA's rule index keeps [branch] (a rule or an `else` branch) as a candidate, in [ctx], for a
 * function call with [args] (null for a rule). [RefIndices] reads the conditions of the body. For each ref, the
 * value of the ref must satisfy one of its conditions (see [admits]).
 *
 * A rule with a `print` call is always a candidate, because OPA must not lose its output. An excluded rule cannot
 * succeed, so the index changes only which errors occur.
 *
 * The evaluator does not copy the order of the levels of OPA's trie. If a ref has more than one value and one of
 * them is a composite, OPA does not examine the refs of the levels below that ref. The evaluator examines them.
 *
 * ```rego
 * allow if {
 *     1 / 0 == 1
 *     input.role in ["admin", "owner"]
 * }
 * # With input.role = "user", OPA does not evaluate the rule, so the error of 1 / 0 does not occur.
 * ```
 */
internal fun Evaluator.indexKeeps(branch: Rule.Defined, args: List<Value>?, ctx: Ctx): Boolean {
    if (branch.terms().any { it is Call && it.opName == "print" }) return true
    val indices = RefIndices(branch.head.args, ::isVirtual)
    branch.body.forEach(indices::update)
    return indices.entries.groupBy { it.ref }.all { (ref, entries) -> admits(ref, entries, args, ctx) }
}

/**
 * The branches of each of the [rules] that OPA's rule index keeps as candidates (see [indexKeeps]), for a function call
 * with [args] (null for rules). A rule with no candidate branch is not in the list. An excluded branch is not
 * evaluated, and the next `else` branch takes its place, as in OPA (`baseDocEqIndex.gather`).
 */
internal fun Evaluator.candidates(rules: List<CompiledRule>, args: List<Value>?, ctx: Ctx): List<List<Rule.Defined>> =
    rules.map { r -> r.elseChain.filter { indexKeeps(it, args, ctx) } }.filter { it.isNotEmpty() }

/**
 * Returns true if the value at [ref] in [ctx], for a function call with [args], satisfies the [conditions] of a
 * branch: it is defined, and if a condition has a value, it satisfies one such condition. As OPA's index does, it
 * does not evaluate a lazy `with` value (see [indexTerm]).
 */
private fun Evaluator.admits(ref: IndexRef, conditions: List<RefIndex>, args: List<Value>?, ctx: Ctx): Boolean {
    val found = if (ctx.lazyOverrides.any { it.root == ref.root && meets(it.path, ref.path) }) {
        indexTerm(ref.root, ref.path, ctx)
    } else {
        when (ref.root) {
            "data" -> baseDoc(ref.path, ctx)
            "input" -> ref.path.fold(ctx.input) { v, key -> v?.index(key) }
            else -> ref.path.drop(1).fold(args?.get(ref.path.first().toString().toInt())) { v, key -> v?.index(key) }
        }?.let(::Scalar)
    } ?: return false
    val values = conditions.filter { it.value != null }
    return values.isEmpty() || values.any { it.admits(found) }
}

/** Returns true if the value [found] satisfies this condition, which has a value. */
private fun RefIndex.admits(found: Term): Boolean =
    if (member) elements(found).any { scalarOf(it) == scalarOf(value!!) } else matches(found, value!!)

/**
 * Returns true if [found] matches [pattern], as a lookup in OPA's trie does:
 * - A scalar matches an equal scalar.
 * - An array matches an array of the same size. Each scalar item must be equal. Another item matches any item.
 * - An object or a set matches any value.
 */
private fun matches(found: Term, pattern: Term): Boolean {
    val items = items(pattern)
    if (items != null) {
        val foundItems = items(found) ?: return false
        return foundItems.size == items.size && items.indices.all { i -> scalarOf(items[i])?.let { it == scalarOf(foundItems[i]) } ?: true }
    }
    val scalar = scalarOf(pattern) ?: return true
    return scalarOf(found) == scalar
}

/** The items of [t] if it is an array, as terms. */
private fun items(t: Term): List<Term>? = when (t) {
    is ArrayTerm -> t.items
    is Scalar -> (t.value as? Arr)?.items?.map(::Scalar)
    else -> null
}

/** The elements of [t] if it is a collection: the items of an array or a set, or the values of an object. */
private fun elements(t: Term): List<Term> = when (t) {
    is ArrayTerm -> t.items
    is SetTerm -> t.items
    is ObjectTerm -> t.entries.map { it.second }
    is Scalar -> when (val v = t.value) {
        is Arr -> v.items.map(::Scalar)
        is SetV -> v.map(::Scalar)
        is Obj -> v.entries.map { Scalar(it.value) }
        else -> emptyList()
    }
    else -> emptyList()
}

/** The value of [t] if it is a scalar (null, a boolean, a number or a string). */
internal fun scalarOf(t: Term): Value? = (t as? Scalar)?.value?.takeIf { it !is Arr && it !is Obj && it !is SetV }

/** Returns true if the data path [path] has rules, so OPA does not index it (`TreeNode.isVirtual`). */
private fun Evaluator.isVirtual(path: List<Value>): Boolean {
    var node = root
    for (key in path) {
        node = (key as? Str)?.let { node.children[it.value] } ?: return false
        if (node.rules.isNotEmpty()) return true
    }
    return true
}
