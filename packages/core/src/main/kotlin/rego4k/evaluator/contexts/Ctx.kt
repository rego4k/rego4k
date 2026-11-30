package rego4k.evaluator.contexts

import rego4k.compiler.compiled.RuleNode
import rego4k.values.Value
import rego4k.evaluator.documents.DocTree

/**
 * The evaluation context: the documents that a query sees, and the caches of the values that it computed from them.
 * The documents are the input, the base data with the `with` overrides of data, and the functions with their overrides.
 *
 * A `with` changes the documents. Thus the evaluator makes a [child] context for the expression of the `with`.
 * The child has empty caches, because a cached value can depend on the input, the data or a function.
 * The remaining part of the body continues in the original context.
 *
 * ```rego
 * allow if {
 *     is_admin with input.user as "alice"
 *     # The evaluator evaluates `is_admin` in a child context. In the child context, input.user is "alice".
 *     # A value of `is_admin` that the evaluator cached before does not apply here.
 *
 *     input.user == "bob"
 *     # The continuation runs in the original context. Here, input.user is the original value.
 * }
 * ```
 */
internal class Ctx(
    /** The input document, or null if the query has no input. Then `input` is undefined. */
    val input: Value?,
    /**
     * The `with` overrides of data, as (path, value), the oldest first.
     * For `with data.roles.alice as "admin"`, the path is `["roles", "alice"]`.
     */
    val dataOverrides: List<Pair<List<Value>, Value>>,
    /** The `with` overrides of functions and builtins, by function name, for example `count` or `data.example.check`. */
    val functionOverrides: Map<String, FunctionOverride>,
    val query: QueryState,
) {
    /** A context with other documents and empty caches. It has the same [query]. */
    fun child(
        input: Value? = this.input,
        dataOverrides: List<Pair<List<Value>, Value>> = this.dataOverrides,
        functionOverrides: Map<String, FunctionOverride> = this.functionOverrides,
    ) = Ctx(input, dataOverrides, functionOverrides, query)

    /** The values of data documents by path, for example `["example", "allow"]`. See [docValue]. */
    val docValues = Cache<List<Value>, Value>()

    /** The value of the rules of each node. See [ruleValue]. */
    val ruleValues = Cache<RuleNode, DocTree>()

    /** The virtual document of each node. See [virtualDoc]. */
    val virtualDocs = Cache<RuleNode, Value>()

    /** The result of each user function call, by (function path, args). See [callUserFunction]. */
    val functionResults = Cache<Pair<List<String>, List<Value>>, Value>()

    /**
     * The rule nodes that the evaluator computes now. If a rule needs its own value, the node is in this set already.
     * Then the evaluator stops with a recursion error. See [ruleValue].
     */
    val rulesInProgress = HashSet<RuleNode>()
}
