package rego4k.types

/**
 * `null`, `boolean`, `number` or `string`. The constructor is private, because the set of scalar types is closed. Each
 * type has a unique [order], and a new scalar type breaks the order of the types.
 */
class ScalarType private constructor(private val name: String, override val order: Int) : Type {
    override fun toString() = name

    companion object {
        @JvmField val NULL: Type = ScalarType("null", 0)
        @JvmField val BOOLEAN: Type = ScalarType("boolean", 1)
        @JvmField val NUMBER: Type = ScalarType("number", 2)
        @JvmField val STRING: Type = ScalarType("string", 3)
    }
}