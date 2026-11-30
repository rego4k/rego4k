package rego4k.compiler.typecheck

import rego4k.ast.terms.*
import rego4k.types.AnyType
import rego4k.types.ArrayType
import rego4k.types.FunctionType
import rego4k.types.ObjectType
import rego4k.types.SetType
import rego4k.types.Type
import rego4k.types.compareTypes
import rego4k.types.isNil
import rego4k.types.or
import rego4k.types.values

// The unification of terms with types, as in `check.go` of OPA: `unify1`, `unify2` and `unifies`.

/** True if a value can have the type [a] and the type [b]. An unknown type unifies with nothing. */
internal fun unifies(a: Type?, b: Type?): Boolean {
    if (a == null || b == null) return false
    if (a is AnyType && unifiesAny(a, b)) return true
    if (b is AnyType && unifiesAny(b, a)) return true
    if (a is AnyType || b is AnyType) return false
    return when (a) {
        is ArrayType -> b is ArrayType && unifiesStatic(a, b) && unifiesStatic(b, a) &&
            (a.dynamic == null || b.dynamic == null || unifies(a.dynamic, b.dynamic))
        is ObjectType -> b is ObjectType && unifiesStatic(a, b) && unifiesStatic(b, a) &&
            (a.dynamic?.second == null || b.dynamic?.second == null || unifies(a.dynamic.second, b.dynamic.second))
        // A set type without an element type is the empty set. It is a member of each set type.
        is SetType -> b is SetType && (a.of == null || b.of == null || unifies(values(a), values(b)))
        is FunctionType -> b is FunctionType && a.args.size == b.args.size && a.args.zip(b.args).all { (x, y) -> unifies(x, y) }
        else -> compareTypes(a, b) == 0
    }
}

private fun unifiesAny(a: AnyType, b: Type): Boolean = b !is FunctionType && (a.of.isEmpty() || a.of.any { unifies(it, b) })

private fun unifiesStatic(a: ArrayType, b: ArrayType) = a.static.indices.all { unifies(a.select(it), b.select(it)) }

private fun unifiesStatic(a: ObjectType, b: ObjectType) = a.static.all { (k, v) ->
    val tb = b.select(k)
    if (tb == null) a.dynamic?.second != null || b.dynamic?.second != null else unifies(v, tb)
}

/**
 * Unifies the term [term] with the type [t] in [env]: a var without a type gets the type [t], and the parts of a composite
 * term unify with the parts of [t]. If [union] is true, a var gets the union of its type and [t].
 */
internal fun unify1(env: TypeEnv, term: Term, t: Type?, union: Boolean): Boolean = when (term) {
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
private fun unifyAnyComposite(env: TypeEnv, term: Term, t: AnyType, anyParts: () -> Unit): Boolean {
    if (t.of.isEmpty()) { anyParts(); return true }
    var result = false
    for (x in t.of) result = unify1(env, term, x, true) || result
    return result
}

private fun unify1Array(env: TypeEnv, v: ArrayTerm, t: ArrayType, union: Boolean): Boolean {
    if (v.items.size != t.static.size && t.dynamic == null) return false
    return v.items.withIndex().all { (i, x) -> unify1(env, x, t.select(i), union) }
}

private fun unify1Object(env: TypeEnv, v: ObjectTerm, t: ObjectType, union: Boolean): Boolean {
    if (v.entries.size != t.static.size && t.dynamic?.second == null) return false
    return v.entries.all { (k, x) ->
        if (k is Scalar) t.select(k.value)?.let { unify1(env, x, it, union) } ?: false
        else { unify1(env, x, Type.ANY, union); true }
    }
}

/** Unifies the terms [a] and [b], with their types [ta] and [tb]. A side with an unknown type gets the type of the other side. */
internal fun unify2(env: TypeEnv, a: Term, ta: Type?, b: Term, tb: Type?): Boolean {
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

private fun unify2Array(env: TypeEnv, a: ArrayTerm, b: Term): Boolean = when (b) {
    is ArrayTerm -> a.items.size == b.items.size && a.items.zip(b.items).all { (x, y) -> unify2(env, x, env.type(x), y, env.type(y)) }
    is Var -> unify1(env, a, Type.ANY, false) && unify1(env, b, env.type(a), false)
    else -> false
}

private fun unify2Object(env: TypeEnv, a: ObjectTerm, b: Term): Boolean = when (b) {
    is ObjectTerm -> {
        val bm = b.entries.toMap()
        val common = a.entries.mapNotNull { (k, v) -> bm[k]?.let { v to it } }
        a.entries.size == b.entries.size && b.entries.size == common.size && common.all { (x, y) -> unify2(env, x, env.type(x), y, env.type(y)) }
    }
    is Var -> unify1(env, a, Type.ANY, false) && unify1(env, b, env.type(a), false)
    else -> false
}
