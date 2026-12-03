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
// The type of a term nested 10000 levels deep is nested 10000 levels deep too. Thus each operation that walks the parts
// of a type is a `DeepRecursiveFunction`, so that it does not overflow the stack.

/** OPA's order of types: by kind, then by the parts of the types. An unknown type comes first. */
fun compareTypes(a: Type?, b: Type?): Int = compare(a to b)

/** The function of [compareTypes]. */
private val compare = DeepRecursiveFunction<Pair<Type?, Type?>, Int> { (a, b) ->
    val c = (a?.order ?: -1).compareTo(b?.order ?: -1)
    if (c != 0 || a == null || b == null) return@DeepRecursiveFunction c
    when (a) {
        is ArrayType -> {
            b as ArrayType
            when {
                a.dynamic != null && b.dynamic == null -> 1
                a.dynamic == null && b.dynamic != null -> -1
                else -> callRecursive(a.dynamic to b.dynamic).takeIf { it != 0 } ?: compareLists(a.static, b.static)
            }
        }
        is ObjectType -> {
            b as ObjectType
            when {
                a.dynamic != null && b.dynamic == null -> 1
                a.dynamic == null && b.dynamic != null -> -1
                else -> (a.dynamic?.let { (ak, av) -> val (bk, bv) = b.dynamic!!; callRecursive(ak to bk).takeIf { it != 0 } ?: callRecursive(av to bv) } ?: 0)
                    .takeIf { it != 0 }
                    ?: a.static.zip(b.static).firstNotNullOfOrNull { (x, y) ->
                        (x.first.compareTo(y.first).takeIf { it != 0 } ?: callRecursive(x.second to y.second)).takeIf { it != 0 }
                    }
                    ?: a.static.size.compareTo(b.static.size)
            }
        }
        is SetType -> callRecursive(a.of to (b as SetType).of)
        is AnyType -> compareLists(a.of, (b as AnyType).of)
        is FunctionType -> {
            b as FunctionType
            a.args.size.compareTo(b.args.size).takeIf { it != 0 } ?: compareLists(a.argTypes, b.argTypes).takeIf { it != 0 } ?: callRecursive(a.result.type to b.result.type)
        }
        else -> 0
    }
}

private suspend fun DeepRecursiveScope<Pair<Type?, Type?>, Int>.compareLists(a: List<Type?>, b: List<Type?>): Int =
    a.zip(b).firstNotNullOfOrNull { (x, y) -> callRecursive(x to y).takeIf { it != 0 } } ?: a.size.compareTo(b.size)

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
fun isNil(t: Type?): Boolean = nil(t)

/** The function of [isNil]. */
private val nil = DeepRecursiveFunction<Type?, Boolean> { t ->
    when (t) {
        null -> true
        is FunctionType -> t.argTypes.any { callRecursive(it) } || callRecursive(t.result.type)
        is ArrayType -> t.static.any { callRecursive(it) } || (t.dynamic != null && callRecursive(t.dynamic))
        is ObjectType -> t.static.any { callRecursive(it.second) } || t.dynamic?.let { (k, v) -> callRecursive(k) || callRecursive(v) } == true
        is SetType -> callRecursive(t.of)
        else -> false
    }
}

internal fun typeOf(v: Value): Type = valueType(v)

/** The function of [typeOf]. */
private val valueType = DeepRecursiveFunction<Value, Type> { v ->
    when (v) {
        is Null -> ScalarType.NULL
        is Bool -> ScalarType.BOOLEAN
        is Num -> ScalarType.NUMBER
        is Str -> ScalarType.STRING
        is Arr -> ArrayType(v.items.map { callRecursive(it) }, null)
        is Obj -> ObjectType(v.entries.map { (k, x) -> k to callRecursive(x) }, null)
        is SetV -> SetType(v.fold(null as Type?) { r, x -> or(r, callRecursive(x)) })
    }
}

/** True if a value can have the type [a] and the type [b] (`unifies` in OPA). An unknown type unifies with nothing. */
internal fun unifies(a: Type?, b: Type?): Boolean = unification(a to b)

/** The function of [unifies]. */
private val unification = DeepRecursiveFunction<Pair<Type?, Type?>, Boolean> { (a, b) ->
    if (a == null || b == null) return@DeepRecursiveFunction false
    if (a is AnyType && unifiesAny(a, b)) return@DeepRecursiveFunction true
    if (b is AnyType && unifiesAny(b, a)) return@DeepRecursiveFunction true
    if (a is AnyType || b is AnyType) return@DeepRecursiveFunction false
    when (a) {
        is ArrayType -> b is ArrayType && unifiesStatic(a, b) && unifiesStatic(b, a) &&
            (a.dynamic == null || b.dynamic == null || callRecursive(a.dynamic to b.dynamic))
        is ObjectType -> b is ObjectType && unifiesStatic(a, b) && unifiesStatic(b, a) &&
            (a.dynamic?.second == null || b.dynamic?.second == null || callRecursive(a.dynamic.second to b.dynamic.second))
        // A set type without an element type is the empty set. It is a member of each set type.
        is SetType -> b is SetType && (a.of == null || b.of == null || callRecursive(values(a) to values(b)))
        is FunctionType -> b is FunctionType && a.args.size == b.args.size && a.argTypes.zip(b.argTypes).all { callRecursive(it) }
        else -> compareTypes(a, b) == 0
    }
}

private suspend fun DeepRecursiveScope<Pair<Type?, Type?>, Boolean>.unifiesAny(a: AnyType, b: Type): Boolean =
    b !is FunctionType && (a.of.isEmpty() || a.of.any { callRecursive(it to b) })

private suspend fun DeepRecursiveScope<Pair<Type?, Type?>, Boolean>.unifiesStatic(a: ArrayType, b: ArrayType) =
    a.static.indices.all { callRecursive(a.select(it) to b.select(it)) }

private suspend fun DeepRecursiveScope<Pair<Type?, Type?>, Boolean>.unifiesStatic(a: ObjectType, b: ObjectType) = a.static.all { (k, v) ->
    val tb = b.select(k)
    if (tb == null) a.dynamic?.second != null || b.dynamic?.second != null else callRecursive(v to tb)
}
