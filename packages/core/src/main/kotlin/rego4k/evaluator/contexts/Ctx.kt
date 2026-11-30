package rego4k.evaluator.contexts

import rego4k.compiler.compiled.RuleNode
import rego4k.values.Value
import java.util.IdentityHashMap
import rego4k.evaluator.documents.setPath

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
    input: Value?,
    dataOverrides: List<Pair<List<Value>, Value>>,
    /** The `with` overrides of functions and builtins, by function name, for example `count` or `data.example.check`. */
    val functionOverrides: Map<String, FunctionOverride>,
    val query: QueryState,
    lazyOverrides: List<LazyOverride> = emptyList(),
    /** The values of data documents by path, for example `["example", "allow"]`. See [rego4k.evaluator.documents.docValue]. */
    val docValues: Cache<List<Value>, Value> = Cache(),
    /** The value of each evaluation of rules. See [rego4k.evaluator.rules.evalCompleteRules] and [rego4k.evaluator.rules.partialValue]. */
    val ruleValues: Cache<RuleEvaluation, Value> = Cache(),
    /** The virtual document of each node that has no rules. See [rego4k.evaluator.documents.virtualDoc]. */
    val virtualDocs: Cache<RuleNode, Value> = Cache(),
) {
    /** The input document, or null if the query has no input. Then `input` is undefined. */
    var input = input
        private set

    /**
     * The `with` overrides of data, as (path, value), the oldest first.
     * For `with data.roles.alice as "admin"`, the path is `["roles", "alice"]`.
     */
    var dataOverrides = dataOverrides
        private set

    /** The lazy `with` overrides of `input` and `data` that are not in [input] and [dataOverrides] yet, the oldest first. */
    var lazyOverrides = lazyOverrides
        private set

    /** The value of each lazy override that a read evaluated in this context, or null if the value is undefined. */
    val lazyValues = IdentityHashMap<LazyOverride, Value?>()

    /**
     * Puts the value of the lazy override [lazy] into the documents: into [input] or into [dataOverrides].
     * A ref reads the documents only after this. Thus the caches do not hold a value that the override changes.
     */
    fun resolve(lazy: LazyOverride, value: Value) {
        lazyOverrides = lazyOverrides - lazy
        if (lazy.root == "input") input = setPath(input, lazy.path, value) else dataOverrides = dataOverrides + (lazy.path to value)
    }

    /** A context with other documents and empty caches. It has the same [query]. */
    fun child(
        input: Value? = this.input,
        dataOverrides: List<Pair<List<Value>, Value>> = this.dataOverrides,
        functionOverrides: Map<String, FunctionOverride> = this.functionOverrides,
        lazyOverrides: List<LazyOverride> = this.lazyOverrides,
    ) = Ctx(input, dataOverrides, functionOverrides, query, lazyOverrides)

    /**
     * The context of a call of a function mock: no function overrides, but the same documents and the same caches.
     * As in OPA, a mock runs with no mocks, and the values that it computes stay in the caches of the `with`.
     *
     * ```rego
     * g(x) := s + 10
     * s := count([])
     * r := [count([]), s]
     *
     * data.p.r with count as data.p.g
     * # The first count([]) calls g with no mocks. g computes s = 0, and the cache of the `with` keeps it.
     * # Thus the second element of r is 0, and r is [10, 0].
     * ```
     */
    fun withoutFunctionOverrides() = Ctx(input, dataOverrides, emptyMap(), query, lazyOverrides, docValues, ruleValues, virtualDocs)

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
