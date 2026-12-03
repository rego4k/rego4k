package rego4k.compiler.typecheck

import rego4k.ast.terms.*
import rego4k.types.AnyType
import rego4k.types.ArrayType
import rego4k.types.ObjectType
import rego4k.types.SetType
import rego4k.types.Type
import rego4k.types.isNil
import rego4k.types.or
import rego4k.types.unifies
import rego4k.types.values
import rego4k.trampolines.checkpoint
import rego4k.optins.Rego4kVolatile
import rego4k.compiler.typecheck.environments.TypeEnv
import rego4k.compiler.typecheck.environments.constantKey

// The unification of terms with types, as in `check.go` of OPA: `unify1` and `unify2`. `unifies` is in `rego4k.types`.

/**
 * Unifies the term [term] with the type [t] in [env]: a var without a type gets the type [t], and the parts of a composite
 * term unify with the parts of [t]. If [union] is true, a var gets the union of its type and [t].
 */
@Rego4kVolatile suspend fun unify1(env: TypeEnv, term: Term, t: Type?, union: Boolean): Boolean {
    checkpoint()
    return unify1Term(env, term, t, union)
}

private suspend fun unify1Term(env: TypeEnv, term: Term, t: Type?, union: Boolean): Boolean = when (term) {
    is ArrayTerm -> when (t) {
        is ArrayType -> unify1Array(env, term, t, union)
        is AnyType -> unifyAnyComposite(env, term, t) { term.items.forEach { unify1(env, it, Type.ANY, true) } }
        else -> false
    }
    is ObjectTerm -> when (t) {
        is ObjectType -> unify1Object(env, term, t, union)
        is AnyType -> unifyAnyComposite(env, term, t) { term.entries.forEach { (k, v) -> unify1(env, k, Type.ANY, true); unify1(env, v, Type.ANY, true) } }
        else -> false
    }
    is SetTerm -> when (t) {
        is SetType -> values(t).let { of -> term.items.all { unify1(env, it, of, union) } }
        is AnyType -> unifyAnyComposite(env, term, t) { term.items.forEach { unify1(env, it, Type.ANY, true) } }
        else -> false
    }
    is Var -> {
        if (!union) {
            val exist = env.type(term)
            if (exist != null) unifies(exist, t) else { env.putVar(term.name, t); true }
        } else {
            env.putVar(term.name, or(env.type(term), t))
            true
        }
    }
    else -> unifies(env.type(term), t)
}

/** A composite term and a union type: with [Type.ANY], each part of the term gets any type. Else one type of the union must unify. */
private suspend inline fun unifyAnyComposite(env: TypeEnv, term: Term, t: AnyType, anyParts: () -> Unit): Boolean {
    if (t.of.isEmpty()) { anyParts(); return true }
    var result = false
    for (x in t.of) result = unify1(env, term, x, true) || result
    return result
}

private suspend fun unify1Array(env: TypeEnv, v: ArrayTerm, t: ArrayType, union: Boolean): Boolean {
    if (v.items.size != t.static.size && t.dynamic == null) return false
    return v.items.withIndex().all { (i, x) -> unify1(env, x, t.select(i), union) }
}

private suspend fun unify1Object(env: TypeEnv, v: ObjectTerm, t: ObjectType, union: Boolean): Boolean {
    if (v.entries.size != t.static.size && t.dynamic?.second == null) return false
    return v.entries.all { (k, x) ->
        constantKey(k)?.let { key -> t.select(key)?.let { unify1(env, x, it, union) } ?: false }
            ?: run { unify1(env, x, Type.ANY, union); true }
    }
}

/** Unifies the terms [a] and [b], with their types [ta] and [tb]. A side with an unknown type gets the type of the other side. */
@Rego4kVolatile suspend fun unify2(env: TypeEnv, a: Term, ta: Type?, b: Term, tb: Type?): Boolean {
    checkpoint()
    val nilA = isNil(ta)
    val nilB = isNil(tb)
    if (nilA && !nilB) return unify1(env, a, tb, false)
    if (nilB && !nilA) return unify1(env, b, ta, false)
    if (!nilA && !nilB) return unifies(ta, tb)
    when (a) {
        is ArrayTerm -> return unify2Array(env, a, b)
        is ObjectTerm -> return unify2Object(env, a, b)
        is Var -> when (b) {
            is Var -> return unify1(env, a, Type.ANY, false) && unify1(env, b, env.type(a), false)
            is ArrayTerm -> return unify2Array(env, b, a)
            is ObjectTerm -> return unify2Object(env, b, a)
            is Ref -> return unify1(env, a, Type.ANY, false)
            else -> {}
        }
        is Ref -> if (b is Var) return unify1(env, b, Type.ANY, false)
        else -> {}
    }
    // A var without a type and a side with a part of a type: the var gets the known structure.
    if (a is Var && ta == null && tb != null) return unify1(env, a, tb, false)
    if (b is Var && tb == null && ta != null) return unify1(env, b, ta, false)
    return false
}

/**
 * Unifies the parts [x] and [y] of two composite terms, as [unify2] with their types does. If the types of both parts
 * are nil and [x] is an array, [unify2] unifies the items of the arrays, and does not use the types. Then the function
 * does not compute them. Thus the unification of a deep pattern does not compute the types of the levels below each
 * level again.
 */
private suspend fun unify2Parts(env: TypeEnv, x: Term, y: Term): Boolean =
    if (x is ArrayTerm && nilType(env, x) && nilType(env, y)) unify2Array(env, x, y) else unify2(env, x, env.type(x), y, env.type(y))

/**
 * Returns `isNil(env.type(t))`. The type of an array is nil if the type of one of its items is nil. Thus the function
 * stops at the first item whose type is nil, and does not compute the types of the items after it.
 */
private suspend fun nilType(env: TypeEnv, t: Term): Boolean {
    checkpoint()
    return if (t is ArrayTerm) t.items.any { nilType(env, it) } else isNil(env.type(t))
}

private suspend fun unify2Array(env: TypeEnv, a: ArrayTerm, b: Term): Boolean = when (b) {
    is ArrayTerm -> a.items.size == b.items.size && a.items.zip(b.items).all { (x, y) -> unify2Parts(env, x, y) }
    is Var -> unify1(env, a, Type.ANY, false) && unify1(env, b, env.type(a), false)
    else -> false
}

private suspend fun unify2Object(env: TypeEnv, a: ObjectTerm, b: Term): Boolean = when (b) {
    is ObjectTerm -> {
        val bm = b.entries.toMap()
        val common = a.entries.mapNotNull { (k, v) -> bm[k]?.let { v to it } }
        a.entries.size == b.entries.size && b.entries.size == common.size && common.all { (x, y) -> unify2Parts(env, x, y) }
    }
    is Var -> unify1(env, a, Type.ANY, false) && unify1(env, b, env.type(a), false)
    else -> false
}
