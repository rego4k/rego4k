package rego4k.fuzz.generation.values

import rego4k.types.AnyType
import rego4k.types.ArrayType
import rego4k.types.ObjectType
import rego4k.types.SetType
import rego4k.types.Type
import rego4k.types.keys
import rego4k.types.values

/**
 * True if a term of type [have] can be the value of a term of type [want], both for the type checker of OPA and at
 * evaluation time. A null type is unknown (for example the elements of an empty array), so it fits each type.
 * A term of type [Type.ANY] fits each type too, because the type checker accepts it, for example the result of `object.get`.
 */
fun fits(want: Type?, have: Type?): Boolean = when {
    want == null || have == null -> true
    have is AnyType -> have.of.isEmpty() || have.of.all { fits(want, it) }
    want is AnyType -> want.of.isEmpty() || want.of.any { fits(it, have) }
    want.order != have.order -> false
    want is ArrayType -> fits(values(want), values(have))
    want is SetType -> fits(want.of, (have as SetType).of)
    want is ObjectType -> fits(keys(want), keys(have)) && fits(values(want), values(have))
    else -> true
}
