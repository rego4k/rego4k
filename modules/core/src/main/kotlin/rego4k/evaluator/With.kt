package rego4k.evaluator

import rego4k.ast.*
import rego4k.ast.terms.*
import rego4k.values.*
import rego4k.errors.RegoException
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.contexts.FunctionOverride
import rego4k.evaluator.rules.hasFunctions
import rego4k.evaluator.documents.setPath
import rego4k.evaluator.documents.isLazy
import rego4k.evaluator.documents.meets
import rego4k.evaluator.documents.merge
import rego4k.evaluator.contexts.LazyOverride
import rego4k.parser.body
import rego4k.parser.withs
import rego4k.optins.Rego4kVolatile

// `with` modifiers: for one expression, they replace part of the input, part of the data, or a function.

/**
 * Applies the `with` modifiers [withs], from index [i], to the context [inner]. Then calls [body] in the child context.
 * The evaluator evaluates each `with` value in [outer], the context of the expression. Thus the value does not see
 * the earlier modifiers of the same expression. If a value has more than one solution, [body] runs for each solution.
 * A target in `input` or `data` with a key that is not a string is a conflict ("bad document path"), as in OPA.
 * A value with a ref or a comprehension is lazy: the evaluator evaluates it only when a ref reads the target
 * (see [LazyOverride]). Only a nested body of a query has such values: the compiler moves the others into expressions.
 * As OPA does (`mergeTermWithValues`), a `with` at the target of a lazy value of [inner] or above it replaces the value
 * without its evaluation. A `with` below the target goes into the term of the value (see [merge]).
 *
 * ```rego
 * allow with input.user as "bob" with data.roles.bob as "admin"
 * # 1. Evaluate "bob" in outer. Make a child of inner where input.user is "bob".
 * # 2. Evaluate "admin" in outer. Make a child of that child, with the data override (["roles", "bob"], "admin").
 * # 3. Evaluate `allow` in the last child context.
 *
 * x := count([1, 2]) with count as 7          # x = 7: FunctionOverride.Constant(7)
 * x := count([1, 2]) with count as sum        # x = 3: FunctionOverride.Function("sum")
 * ```
 */
@Rego4kVolatile suspend fun Evaluation.applyWiths(withs: List<With>, i: Int, outer: Ctx, inner: Ctx, env: Env, body: ValueContinuation<Ctx>): Boolean {
    if (i == withs.size) return body(inner)
    val w = withs[i]
    val next = ValueContinuation<Ctx> { c -> applyWiths(withs, i + 1, outer, c, env, body) }
    val function = overriddenFunction(w.target)
    if (function != null) {
        val replacement = functionReference(w.value, env)
        if (replacement != null) {
            return next(inner.child(functionOverrides = inner.functionOverrides + (function to FunctionOverride.Function(replacement))))
        }
        return evalTerm(w.value, outer, env) { v ->
            next(inner.child(functionOverrides = inner.functionOverrides + (function to FunctionOverride.Constant(v))))
        }
    }
    val path = w.target.path.map { (it as Scalar).value }
    if (path.any { it !is Str }) throw RegoException.conflict(null, "bad document path")
    val root = w.target.headVar!!.name
    val lazy = inner.lazyOverrides.filterNot { it.root == root && meets(it.path, path) }
    val above = inner.lazyOverrides.firstOrNull { it.root == root && it.path.size < path.size && meets(it.path, path) }
    if (above != null) {
        if (isLazy(w.value)) return next(inner.child(lazyOverrides = lazy + merge(above, path, w.value)))
        return evalTerm(w.value, outer, env) { v -> next(inner.child(lazyOverrides = lazy + merge(above, path, Scalar(v)))) }
    }
    if (isLazy(w.value)) return next(inner.child(lazyOverrides = lazy + LazyOverride(root, path, w.value, env)))
    return evalTerm(w.value, outer, env) { v ->
        next(
            if (root == "input") inner.child(input = setPath(inner.input, path, v), lazyOverrides = lazy)
            else inner.child(dataOverrides = inner.dataOverrides + (path to v), lazyOverrides = lazy)
        )
    }
}

/**
 * The name of the function that a `with` [target] replaces, or null if the target is a part of `input` or `data`.
 *
 * ```rego
 * with count as 7                          # "count": a builtin
 * with data.example.check as mock_check    # "data.example.check": a user function
 * with data.roles.bob as "admin"           # null: a part of data
 * ```
 */
@Rego4kVolatile fun Evaluation.overriddenFunction(target: Ref): String? {
    val head = (target.head as Var).name
    val path = target.path.map { (it as Scalar).value }
    return when {
        head == "data" && isFunctionPath(path) -> "data." + path.joinToString(".") { (it as Str).value }
        head != "data" && head != "input" -> refToName(target)
        else -> null
    }
}

/** Returns true if the rules at the data [path] are functions, for example `["example", "check"]` for `data.example.check`. */
@Rego4kVolatile fun Evaluation.isFunctionPath(path: List<Value>): Boolean {
    if (path.any { it !is Str }) return false
    val node = root.find(path.map { (it as Str).value }) ?: return false
    return node.hasFunctions
}

/**
 * If the `with` value [t] names a function (a user function or a builtin), returns its name. If not, returns null,
 * and the `with` value is a constant.
 *
 * ```rego
 * with data.example.check as mock_check    # "data.example.mock_check": the compiler resolved `mock_check`
 * with count as sum                        # "sum"
 * with http.send as custom.send            # "custom.send", if the engine has a builtin with this name
 * with count as 7                          # null
 * ```
 */
@Rego4kVolatile fun Evaluation.functionReference(t: Term, env: Env): String? = when {
    t is Ref && t.headVar?.name == "data" && t.path.all { it is Scalar && it.value is Str } &&
        isFunctionPath(t.path.map { (it as Scalar).value }) -> refToName(t)
    t is Var && !env.isBound(t.name) && t.name in builtins -> t.name
    t is Ref && t.headVar != null && !env.isBound(t.headVar!!.name) && t.path.all { it is Scalar && it.value is Str } &&
        refToName(t) in builtins -> refToName(t)
    else -> null
}
