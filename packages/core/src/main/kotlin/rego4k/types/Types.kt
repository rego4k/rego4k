package rego4k.types

import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.SetV
import rego4k.values.Str
import rego4k.values.Value

// The operations on types, as in `v1/types/types.go` of OPA. A null type is unknown: OPA calls it nil.

/** OPA's order of types: by kind, then by the parts of the types. An unknown type comes first. */
fun compareTypes(a: Type?, b: Type?): Int {
    val c = (a?.order ?: -1).compareTo(b?.order ?: -1)
    if (c != 0 || a == null || b == null) return c
    return when (a) {
        is ArrayType -> {
            b as ArrayType
            when {
                a.dynamic != null && b.dynamic == null -> 1
                a.dynamic == null && b.dynamic != null -> -1
                else -> compareTypes(a.dynamic, b.dynamic).takeIf { it != 0 } ?: compareLists(a.static, b.static)
            }
        }
        is ObjectType -> {
            b as ObjectType
            when {
                a.dynamic != null && b.dynamic == null -> 1
                a.dynamic == null && b.dynamic != null -> -1
                else -> (a.dynamic?.let { (ak, av) -> val (bk, bv) = b.dynamic!!; compareTypes(ak, bk).takeIf { it != 0 } ?: compareTypes(av, bv) } ?: 0)
                    .takeIf { it != 0 }
                    ?: a.static.zip(b.static).firstNotNullOfOrNull { (x, y) ->
                        (x.first.compareTo(y.first).takeIf { it != 0 } ?: compareTypes(x.second, y.second)).takeIf { it != 0 }
                    }
                    ?: a.static.size.compareTo(b.static.size)
            }
        }
        is SetType -> compareTypes(a.of, (b as SetType).of)
        is AnyType -> compareLists(a.of, (b as AnyType).of)
        is FunctionType -> {
            b as FunctionType
            a.args.size.compareTo(b.args.size).takeIf { it != 0 } ?: compareLists(a.args, b.args).takeIf { it != 0 } ?: compareTypes(a.result, b.result)
        }
        else -> 0
    }
}

private fun compareLists(a: List<Type?>, b: List<Type?>): Int =
    a.zip(b).firstNotNullOfOrNull { (x, y) -> compareTypes(x, y).takeIf { it != 0 } } ?: a.size.compareTo(b.size)

/** True if a value of type [b] is a value of type [a]: [a] is a union that has [b], or [a] is the same as [b]. */
fun contains(a: Type?, b: Type?): Boolean = if (a is AnyType) a.contains(b) else compareTypes(a, b) == 0

/** The union of [a] and [b]. If one type has the other, it is the result. A function and a type that is not a function have no union. */
fun or(a: Type?, b: Type?): Type? = when {
    a == null -> b
    b == null -> a
    a is FunctionType && b is FunctionType -> a.union(b)
    a is FunctionType || b is FunctionType -> null
    a is AnyType -> a.merge(b)
    b is AnyType -> b.merge(a)
    compareTypes(a, b) == 0 -> a
    else -> AnyType.of(listOf(a, b))
}

/** The type of the value at [key] in a value of type [t], or null if there is none. */
fun select(t: Type?, key: Value): Type? = when (t) {
    is ArrayType -> (key as? Num)?.toIntOrNull()?.let { t.select(it) }
    is ObjectType -> t.select(key)
    is SetType -> Type.of(key).let { k -> if (compareTypes(t.of, k) == 0) t.of else if ((t.of as? AnyType)?.contains(k) == true) k else null }
    is AnyType -> if (t.of.isEmpty()) t else t.of.fold(null as Type?) { r, x -> or(select(x, key), r) }
    else -> null
}

/** The type of the keys of a value of type [t]: numbers for an array, the keys of an object, the elements of a set. */
fun keys(t: Type?): Type? = when (t) {
    is ArrayType -> ScalarType.NUMBER
    is ObjectType -> or(t.static.fold(null as Type?) { r, (k, _) -> or(r, Type.of(k)) }, t.dynamic?.first)
    is SetType -> t.of
    is AnyType -> if (t.of.isEmpty()) t else t.of.fold(null as Type?) { r, x -> or(keys(x), r) }
    else -> null
}

/** The type of the values of a value of type [t]. */
fun values(t: Type?): Type? = when (t) {
    is ArrayType -> or(t.static.fold(null as Type?) { r, x -> or(r, x) }, t.dynamic)
    is ObjectType -> or(t.static.fold(null as Type?) { r, (_, v) -> or(r, v) }, t.dynamic?.second)
    is SetType -> t.of
    is AnyType -> if (t.of.isEmpty()) t else t.of.fold(null as Type?) { r, x -> or(values(x), r) }
    else -> null
}

/** True if [t] is unknown, or has an unknown part. */
fun isNil(t: Type?): Boolean = when (t) {
    null -> true
    is FunctionType -> t.args.any(::isNil) || isNil(t.result)
    is ArrayType -> t.static.any(::isNil) || (t.dynamic != null && isNil(t.dynamic))
    is ObjectType -> t.static.any { isNil(it.second) } || t.dynamic?.let { (k, v) -> isNil(k) || isNil(v) } == true
    is SetType -> isNil(t.of)
    else -> false
}

internal fun typeOf(v: Value): Type = when (v) {
    is Null -> ScalarType.NULL
    is Bool -> ScalarType.BOOLEAN
    is Num -> ScalarType.NUMBER
    is Str -> ScalarType.STRING
    is Arr -> ArrayType(v.items.map(::typeOf), null)
    is Obj -> ObjectType(v.entries.map { (k, x) -> k to typeOf(x) }, null)
    is SetV -> SetType(v.fold(null as Type?) { r, x -> or(r, typeOf(x)) })
}

/** True if a value can have the type [a] and the type [b] (`unifies` in OPA). An unknown type unifies with nothing. */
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
