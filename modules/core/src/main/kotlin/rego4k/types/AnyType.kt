package rego4k.types

import rego4k.optins.Rego4kVolatile

/**
 * The union of the types [of], in the order of types and without duplicates. If [of] is empty, the type is the union of
 * all types ([Type.ANY]). A function is never part of a union.
 */
data class AnyType(val of: List<Type>) : Type {
    override val order get() = 7

    /** True if a value of type [other] is a value of this type. */
    fun contains(other: Type?): Boolean = other !is FunctionType && (of.isEmpty() || of.any { compareTypes(it, other) == 0 })

    /** The union of this type and [other]. */
    fun merge(other: Type): AnyType = when {
        other is AnyType -> if (of.isEmpty() || other.of.isEmpty()) ANY_TYPE else of(of + other.of)
        contains(other) -> this
        else -> of(of + other)
    }

    override fun toString() = if (of.isEmpty()) "any" else of.joinToString(", ", "any<", ">")

    companion object {
        /** The union of [types], sorted and without duplicates. */
        fun of(types: List<Type>): AnyType = AnyType(types.sortedWith(::compareTypes).fold(mutableListOf()) { out, t ->
            if (out.isEmpty() || compareTypes(out.last(), t) != 0) out += t
            out
        })
    }
}

@Rego4kVolatile val ANY_TYPE = AnyType(emptyList())
