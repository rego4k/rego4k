package rego4k.types

/** `null`, `boolean`, `number` or `string`. */
class ScalarType internal constructor(private val name: String, override val order: Int) : Type {
    override fun toString() = name
    companion object {
        val NULL: Type = ScalarType("null", 0)
        val BOOLEAN: Type = ScalarType("boolean", 1)
        val NUMBER: Type = ScalarType("number", 2)
        val STRING: Type = ScalarType("string", 3)
    }
}