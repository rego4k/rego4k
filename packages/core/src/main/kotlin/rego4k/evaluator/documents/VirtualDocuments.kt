package rego4k.evaluator.documents

import rego4k.compiler.compiled.RuleNode
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.evaluator.Evaluator
import rego4k.evaluator.contexts.Ctx

// Virtual documents: the part of the data document that the rules make.

/**
 * A virtual document while the evaluator builds it. It is one of these:
 * - A [Value]: a leaf that a rule makes. Other rules must not write inside it.
 * - A [LinkedHashMap] from keys to trees: the structure of packages, ref heads and partial objects. Two maps merge key by key.
 * - A [LinkedHashSet] of values: the members of a partial set (`contains`). Two sets merge.
 *
 * ```rego
 * package example
 * allow := true                   # "allow" -> the leaf true
 * a.b := 1                        # "a" -> {"b" -> the leaf 1}
 * a[k] := 2 if k := "c"           # "a" -> {"c" -> the leaf 2}: it merges with a.b
 * s contains 1                    # "s" -> the set {1}
 * ```
 */
internal typealias DocTree = Any

/** The virtual document at [node], from the rules only, or null if it is undefined. The value is cached in [ctx]. */
internal fun Evaluator.virtualDoc(prefix: List<Value>, node: RuleNode, ctx: Ctx): Value? =
    ctx.virtualDocs.getOrCompute(node) { virtualTree(prefix, node, ctx)?.let { freeze(it) } }

/**
 * The [DocTree] of [node]: the value of its rules, merged with the trees of its children.
 * A node that has no rules and no children with values is `{}`, if it [appearsInData].
 *
 * ```rego
 * package example
 * a.b := 1
 * a[k] := 2 if some k in input.keys
 *
 * # virtualTree(["example", "a"]) with input.keys = ["c"]:
 * # 1. The rules of node `a` give the tree {"c": 2}.
 * # 2. The child node `b` gives the leaf 1. Merge {"b": 1} into the tree: {"b": 1, "c": 2}.
 * # With input.keys = ["b"], the rules give {"b": 2}. The merge with {"b": 1} is a conflict.
 * ```
 */
internal fun Evaluator.virtualTree(prefix: List<Value>, node: RuleNode, ctx: Ctx): DocTree? {
    var t: DocTree? = if (node.hasValueRules) ruleValue(node, prefix, ctx) else null
    for ((name, child) in node.children) {
        if (!appearsInData(child)) continue
        val ct = virtualTree(prefix + Str(name), child, ctx) ?: continue
        t = mergeTree(t ?: LinkedHashMap<Value, DocTree>(), LinkedHashMap<Value, DocTree>().apply { put(Str(name), ct) })
    }
    if (t == null && !node.hasValueRules && appearsInData(node)) t = LinkedHashMap<Value, DocTree>()
    return t
}

/**
 * Merges two [DocTree]s. Maps merge key by key, and sets merge. Two leaves merge only if they are equal.
 * Any other pair is a conflict, for example a leaf and a map, or two different leaves.
 */
@Suppress("UNCHECKED_CAST") // A DocTree map always has Value keys and DocTree values, and a set always has Value members.
internal fun Evaluator.mergeTree(a: DocTree, b: DocTree): DocTree = when {
    a is LinkedHashMap<*, *> && b is LinkedHashMap<*, *> -> {
        val out = LinkedHashMap(a as Map<Value, DocTree>)
        for ((k, bv) in b as Map<Value, DocTree>) out[k] = out[k]?.let { mergeTree(it, bv) } ?: bv
        out
    }
    a is LinkedHashSet<*> && b is LinkedHashSet<*> -> LinkedHashSet(a as Set<Value>).apply { addAll(b as Set<Value>) }
    a is Value && b is Value && a == b -> a
    else -> throw RegoException.conflict(null, "object keys must be unique")
}

/** Makes a [Value] from a [DocTree]: an [Obj] from a map, and a [SetV] from a set. */
@Suppress("UNCHECKED_CAST") // A DocTree map always has Value keys and DocTree values, and a set always has Value members.
internal fun Evaluator.freeze(x: DocTree): Value = when (x) {
    is Value -> x
    is LinkedHashMap<*, *> -> Obj((x as Map<Value, DocTree>).map { (key, v) -> key to freeze(v) })
    is Set<*> -> SetV(x as Set<Value>)
    else -> error("unexpected $x")
}

/**
 * Returns true if [node] is a part of the data document. A package, a node with value rules, and a parent of
 * such a node are a part of it. A parent of a function is a part of it too, but the function is not.
 *
 * ```rego
 * package example
 * f(x) := x            # data.example.f is undefined
 * g.h(x) := x          # data.example.g is {}: it is the parent of a function
 * ```
 */
internal fun Evaluator.appearsInData(node: RuleNode): Boolean = appearsInDataMemo.getOrPut(node) {
    node.isPackage || node.hasValueRules || node.children.values.any { appearsInData(it) || it.hasFunctions }
}
