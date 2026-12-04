package rego4k.evaluator.documents

import rego4k.ast.terms.*
import rego4k.ast.traversals.compareTerms
import rego4k.values.*
import rego4k.evaluator.Evaluation
import rego4k.evaluator.ValueContinuation
import rego4k.evaluator.analysis.constantValue
import rego4k.evaluator.evalTerm
import rego4k.evaluator.analysis.knownValue
import rego4k.evaluator.unifyValue
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.contexts.LazyOverride
import rego4k.errors.RegoException
import rego4k.optins.Rego4kVolatile

// The lazy `with` values of `input` and `data`: OPA evaluates a part of a value only when a ref reads it.

/**
 * Evaluates a ref whose head is [root] (`input` or `data`) along [path], in [ctx], which has lazy `with` values of
 * [root] (see [LazyOverride]). A key of the path is not known before the read if it is a pattern or needs an evaluation.
 * - If the known keys reach the target of a lazy value, the read walks the term of the value (see [walkLazy]).
 * - If the read [meets] the targets of lazy values above them, the read evaluates these values (see [readAbove]).
 * - If not, the read does not see the lazy values.
 *
 * ```rego
 * [x | x := input.b with input as {"a": data.nope, "b": 1}]   # [1]: the read does not evaluate data.nope
 * [x | x := input.a with input as data.d]                     # []: the read goes below the ref data.d
 * [x | x := input.a with input as {"a": data.d}]              # [data.d]
 * ```
 */
@Rego4kVolatile suspend fun Evaluation.evalLazyRootRef(root: String, path: List<Term>, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    val keys = path.map { knownValue(it, env) }
    val met = ctx.lazyOverrides.filter { it.root == root && meets(it.path, keys) }
    val reached = met.firstOrNull { reaches(it.path, keys) }
    if (reached != null) return walkLazy(reached, reached.term, path, reached.path.size, ctx, env, k)
    if (met.isNotEmpty()) return readAbove(met, root, path, ctx, env, k)
    return readRootRef(root, path, ctx, env, k)
}

/**
 * Returns true if a read along [keys] meets the target [path] of a lazy value: the read is at the target, above it
 * or below it. A key is null if it is not known before the read. It agrees with each key of the path.
 */
@Rego4kVolatile fun meets(path: List<Value>, keys: List<Value?>) = path.zip(keys).all { (p, key) -> key == null || key == p }

/** Returns true if the known [keys] of a read reach the target [path] of a lazy value: the read is at the target or below it. */
private fun reaches(path: List<Value>, keys: List<Value?>) = keys.size >= path.size && path.indices.all { keys[it] == path[it] }

/**
 * Walks the part [t] of the value of [lazy] along [path] from index [i], and calls [k] with each value at the end of
 * the path. The walk finds a key in the term as OPA does (see [part]):
 * - In a constant part, the walk continues in its value (see [walkPath]).
 * - A pattern takes each key of an object term or a set term, in OPA's order of terms, and each index of an array term.
 * - Below a ref or a comprehension, the read is undefined.
 *
 * At the end of the path, the evaluator evaluates the part (see [lazyValue]).
 */
private suspend fun Evaluation.walkLazy(lazy: LazyOverride, t: Term, path: List<Term>, i: Int, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    val constant = constantValue(t, lazy.env)
    if (constant != null) return walkPath(constant, path, i, ctx, env, k, false)
    if (i == path.size) {
        val value = lazyValue(lazy, t, ctx) ?: return true
        return k(value)
    }
    val p = path[i]
    if (isPattern(p, env)) return walkLazyPattern(lazy, t, path, i, ctx, env, k)
    return evalTerm(p, ctx, env) { key -> part(lazy, t, key)?.let { walkLazy(lazy, it, path, i + 1, ctx, env, k) } ?: true }
}

/**
 * The part of [walkLazy] for the pattern at index [i] of [path]: the walk tries each key of the part [t]. It evaluates
 * a key term that is not a constant. OPA does this when it unifies the pattern with the key term.
 */
private suspend fun Evaluation.walkLazyPattern(lazy: LazyOverride, t: Term, path: List<Term>, i: Int, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    val children = when (t) {
        is ObjectTerm -> t.entries.sortedWith { a, b -> compareTerms(a.first, b.first) }
        is SetTerm -> t.items.sortedWith(::compareTerms).map { it to it }
        is ArrayTerm -> t.items.mapIndexed { j, item -> Scalar(Num(j)) to item }
        else -> return true
    }
    for ((key, child) in children) {
        val keyValue = lazyValue(lazy, key, ctx) ?: continue
        if (!unifyValue(path[i], keyValue, ctx, env) { walkLazy(lazy, child, path, i + 1, ctx, env, k) }) return false
    }
    return true
}

/**
 * Reads [path] of [root] above the targets of the lazy values [met], in [ctx]. There, OPA finds a collection that
 * holds the term of a value. If the result of the query holds a ref or a comprehension of the term, OPA cannot write
 * the result as JSON. Its error is `illegal value: data.d` for a ref and `arraycomprehension requires evaluation` for
 * a comprehension. rego4k cannot hold a term in a value. Thus it evaluates each value (see [partValue]), and reads a
 * child of [ctx] whose documents hold these values. OPA does not evaluate a value here, so its evaluation cannot be
 * undefined or have an error. Thus if a value is undefined or has an error, the read does not see that value.
 * For example, a value can use the rule that does the read.
 *
 * ```rego
 * [x | x := input with input.a as data.d]         # rego4k: the value of data.d at "a". OPA: "illegal value: data.d"
 * [x | x := count(input) with input.a as data.d]  # [1], as in OPA
 * r contains 1 if data.d[_]
 * [x | x := r with data.d.a.b as r]               # [[1]], as in OPA: the read of data.d in r does not see r
 * ```
 */
private suspend fun Evaluation.readAbove(met: List<LazyOverride>, root: String, path: List<Term>, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    var input = ctx.input
    var dataOverrides = ctx.dataOverrides
    for (lazy in met) {
        val value = partValue(lazy, lazy.term, ctx) ?: continue
        if (root == "input") input = setPath(input, lazy.path, value) else dataOverrides = dataOverrides + (lazy.path to value)
    }
    return readRootRef(root, path, ctx.child(input = input, dataOverrides = dataOverrides, lazyOverrides = ctx.lazyOverrides - met.toSet()), env, k)
}

/**
 * The value of the part [t] of the value of [lazy], evaluated in [ctx], or null if it is undefined. In a collection,
 * the evaluator evaluates each ref and comprehension, and leaves out an undefined one: an object leaves out its entry,
 * a set its item, and an array its element. OPA keeps them unevaluated there (see [readAbove]). Thus an error of such
 * a part does not occur in OPA, and the part is left out as an undefined part is.
 * A read of a ref or a comprehension in its own evaluation finds no value, also in another context.
 *
 * ```rego
 * [x | x := input with input as [z | z := 1]]               # [[1]]
 * [x | x := input with input as {"a": data.nope, "b": 1}]   # [{"b": 1}]. OPA: "illegal value: data.nope"
 * [x | x := input.a with input.a as input.a]                # []. OPA overflows its stack.
 * ```
 */
private suspend fun Evaluation.lazyValue(lazy: LazyOverride, t: Term, ctx: Ctx): Value? {
    val constant = constantValue(t, lazy.env)
    if (constant != null) return constant
    return when (t) {
        is ArrayTerm -> Arr(t.items.mapNotNull { partValue(lazy, it, ctx) })
        is SetTerm -> SetV(t.items.mapNotNull { partValue(lazy, it, ctx) })
        is ObjectTerm -> Obj(t.entries.sortedWith { a, b -> compareTerms(a.first, b.first) }.mapNotNull { (key, value) ->
            val keyValue = partValue(lazy, key, ctx) ?: return@mapNotNull null
            partValue(lazy, value, ctx)?.let { keyValue to it }
        })
        else -> evaluate(lazy, t, ctx)
    }
}

/** The value of the part [t] of a collection in the value of [lazy], or null if it is undefined or has an error. See [lazyValue]. */
private suspend fun Evaluation.partValue(lazy: LazyOverride, t: Term, ctx: Ctx): Value? =
    try { lazyValue(lazy, t, ctx) } catch (e: RegoException) { null }

/** The first value of the term [t] of [lazy] in [ctx], or null if it has none or if it is in its own evaluation. See [lazyValue]. */
private suspend fun Evaluation.evaluate(lazy: LazyOverride, t: Term, ctx: Ctx): Value? {
    val part = lazy to t
    if (!ctx.query.lazyInProgress.add(part)) return null
    try {
        var value: Value? = null
        evalTerm(t, ctx, lazy.env) { value = it; false }
        return value
    } finally {
        ctx.query.lazyInProgress.remove(part)
    }
}

/**
 * The term that OPA's rule index finds at [keys] of [root] (`input` or `data`) in [ctx], where a lazy value of
 * [root] [meets] the read, or null if the read is undefined. The index does not evaluate the lazy value:
 * - It finds a ref or a comprehension of the value as a term, which is defined, but equal to no constant.
 * - It finds a constant part of the value as a [Scalar] with its value.
 * - Above the target, it finds objects that hold the value.
 *
 * ```rego
 * r := 1 if input.x == 1
 * [y | y := r with input.x as data.d.a]                # []: the index finds the ref data.d.a, which is not equal to 1
 * [y | y := r with input as {"x": 1, "y": data.nope}]  # [1]: the index finds the constant 1
 * ```
 */
@Rego4kVolatile fun indexTerm(root: String, keys: List<Value>, ctx: Ctx): Term? {
    val lazy = ctx.lazyOverrides.first { it.root == root && meets(it.path, keys) }
    if (keys.size < lazy.path.size) return makeTree(lazy.path.subList(keys.size, lazy.path.size), lazy.term)
    var t = lazy.term
    for (key in keys.subList(lazy.path.size, keys.size)) t = part(lazy, t, key) ?: return null
    return constantValue(t, lazy.env)?.let(::Scalar) ?: t
}

/**
 * The part at [key] of the part [t] of the value of [lazy], as OPA finds it in the term (`Find`), or null if there is
 * none. In an object, a key term must be equal to [key]: a key term with a ref is equal to no key. A constant gives
 * the part of its value. A ref or a comprehension has no parts.
 */
private fun part(lazy: LazyOverride, t: Term, key: Value): Term? {
    constantValue(t, lazy.env)?.let { return it.index(key)?.let(::Scalar) }
    return when (t) {
        is ObjectTerm -> t.entries.firstOrNull { (k, _) -> constantValue(k, lazy.env) == key }?.second
        is ArrayTerm -> (key as? Num)?.toIntOrNull()?.let { t.items.getOrNull(it) }
        is SetTerm -> t.items.firstOrNull { constantValue(it, lazy.env) == key }
        else -> null
    }
}

/**
 * The lazy value [lazy] with the term [value] at [path], below its target, as OPA puts a newer `with` into the term of
 * an older one (`mergeTermWithValues`). [value] has the vars of [LazyOverride.env]: a lazy value occurs only in a query,
 * and all the bodies of a query have one [Env].
 *
 * ```rego
 * input.a with input as {"a": data.d.a} with input.b as 1   # the term is {"a": data.d.a, "b": 1}
 * input.a with input as {"a": data.d} with input.a.c as 1   # the term is {"a": {"c": 1}}: a ref is not an object
 * ```
 */
@Rego4kVolatile fun merge(lazy: LazyOverride, path: List<Value>, value: Term) =
    LazyOverride(lazy.root, lazy.path, insert(lazy.term, path.subList(lazy.path.size, path.size), value, lazy.env), lazy.env)

/**
 * The term [t] with [value] at [keys]. The function goes into each object along the keys. A constant object is an
 * object too. In place of a part that is not an object, it puts [value] in new objects (see [makeTree]).
 */
private fun insert(t: Term, keys: List<Value>, value: Term, env: Env): Term {
    val obj = t as? ObjectTerm ?: (constantValue(t, env) as? Obj)?.let { o -> ObjectTerm(o.entries.map { (k, v) -> Scalar(k) to Scalar(v) }) }
        ?: return makeTree(keys, value)
    val key = keys.first()
    val old = obj.entries.firstOrNull { (k, _) -> constantValue(k, env) == key }
    val new = if (keys.size == 1) value else old?.let { insert(it.second, keys.drop(1), value, env) } ?: makeTree(keys.drop(1), value)
    return ObjectTerm(obj.entries.filter { it !== old } + (Scalar(key) to new))
}

/** The term [t] in objects along [keys], as OPA makes the parts of a document above the target of a `with` (`makeTree`). */
private fun makeTree(keys: List<Value>, t: Term): Term = keys.foldRight(t) { key, child -> ObjectTerm(listOf(Scalar(key) to child)) }

/** Returns true if the `with` value [t] has a ref or a comprehension. Then it is lazy: see [LazyOverride]. */
@Rego4kVolatile fun isLazy(t: Term): Boolean = when (t) {
    is Ref, is ArrayCompr, is SetCompr, is ObjectCompr -> true
    is ArrayTerm -> t.items.any(::isLazy)
    is SetTerm -> t.items.any(::isLazy)
    is ObjectTerm -> t.entries.any { (k, v) -> isLazy(k) || isLazy(v) }
    else -> false
}
