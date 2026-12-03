package rego4k.stdlib.graphql.ast

import rego4k.optins.Rego4kVolatile

/** A type reference, for example `[Int!]!`. A list type has an [elem] and an empty [namedType]. */
@Rego4kVolatile class Type(val namedType: String, val elem: Type?, val nonNull: Boolean, val position: Position? = null) {
    /** The name of the innermost named type. A type from an AST object can have no name and no [elem]: then the name is empty. */
    val name: String get() = if (namedType != "") namedType else elem?.name ?: ""

    override fun toString(): String = (if (namedType != "") namedType else "[${elem ?: ""}]") + if (nonNull) "!" else ""

    fun withNonNull(nonNull: Boolean) = Type(namedType, elem, nonNull, position)

    /** gqlparser's `Type.IsCompatible`: a variable of this type can be used where [other] is expected. */
    fun isCompatible(other: Type): Boolean {
        if (namedType != other.namedType) return false
        if (elem != null && (other.elem == null || !elem.isCompatible(other.elem))) return false
        return !other.nonNull || nonNull
    }
}
