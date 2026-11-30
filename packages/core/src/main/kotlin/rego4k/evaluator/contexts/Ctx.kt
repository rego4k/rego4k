package rego4k.evaluator.contexts

import rego4k.compiler.compiled.RuleNode
import rego4k.values.Value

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

    /** The value of each evaluation of rules. See [rego4k.evaluator.rules.evalCompleteRules] and [rego4k.evaluator.rules.partialValue]. */
    val ruleValues = Cache<RuleEvaluation, Value>()

    /** The virtual document of each node that has no rules. See [rego4k.evaluator.documents.virtualDoc]. */
    val virtualDocs = Cache<RuleNode, Value>()

    /**
     * The evaluations of rules and functions that the evaluator computes now in this context. If an evaluation needs
     * itself, it is in this set already. Then the evaluator stops with a recursion error (see [rego4k.evaluator.rules.evaluateOnce]).
     * A `with` context has its own set, as OPA has no recursion check at run time: the compiler rejects recursion.
     *
     * ```rego
     * q := input.x
     * p := [q, q with input.x as 2]
     * # The second q is not a recursion: it is a new evaluation of q in a child context.
     * ```
     */
    val inProgress = HashSet<RuleEvaluation>()
}
