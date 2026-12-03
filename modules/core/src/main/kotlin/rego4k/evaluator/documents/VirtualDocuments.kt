package rego4k.evaluator.documents

import rego4k.compiler.compiled.RuleNode
import rego4k.values.*
import rego4k.evaluator.Evaluation
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.rules.completeValue
import rego4k.evaluator.rules.hasCompleteRules
import rego4k.evaluator.rules.hasFunctions
import rego4k.evaluator.rules.hasValueRules
import rego4k.evaluator.rules.partialValue
import rego4k.optins.Rego4kVolatile

// Virtual documents: the part of the data document that the rules make.

/**
 * The virtual document at [node], from the rules only, or null if it is undefined. It is one of these:
 * - If [node] has value rules, the value of the rules (see [completeValue] and [partialValue]).
 * - If not, an object with the virtual document of each child node. A child node that a `with` override replaces is
 *   not in it, because the override gives its value (see [docValue]). The value is cached in [ctx]. As OPA does, the
 *   evaluator looks up the rules of a child node with functions too (see [rulesRead]), but they are not in the value.
 * - A node that is not a part of the data document is undefined (see [appearsInData]).
 *
 * ```rego
 * package example
 * a.b := 1
 * a.c[k] := 2 if some k in input.keys
 *
 * # virtualDoc(["example", "a"]) with input.keys = ["d"]: node a has no rules.
 * # The child node b gives 1, and the child node c gives {"d": 2}. The value is {"b": 1, "c": {"d": 2}}.
 * ```
 */
@Rego4kVolatile suspend fun Evaluation.virtualDoc(prefix: List<Value>, node: RuleNode, ctx: Ctx): Value? = when {
    node.hasCompleteRules -> completeValue(node, prefix, ctx)
    node.hasValueRules -> partialValue(node, prefix, emptyList(), ctx)
    else -> ctx.virtualDocs.getOrCompute(node) {
        // As in OPA, the child nodes in the order of their keys. Thus the errors of their rules come in the order of OPA.
        val children = node.children.keys.map(::Str).sorted().mapNotNull { name ->
            val child = node.children.getValue(name.value)
            val path = prefix + name
            if (child.hasFunctions) rulesRead(child, path, ctx)
            if (!appearsInData(child) || isOverridden(path, ctx)) null else virtualDoc(path, child, ctx)?.let { name to it }
        }
        if (appearsInData(node)) Obj(children) else null
    }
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
@Rego4kVolatile fun Evaluation.appearsInData(node: RuleNode): Boolean = appearsInDataMemo.getOrPut(node) {
    node.isPackage || node.hasValueRules || node.children.values.any { appearsInData(it) || it.hasFunctions }
}
