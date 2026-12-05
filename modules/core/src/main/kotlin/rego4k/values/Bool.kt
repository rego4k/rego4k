package rego4k.values

/**
 * A Rego boolean. The constructor is private, so that `Bool(value)` gives one of the two shared values, `TRUE` and
 * `FALSE`.
 */
class Bool private constructor(val value: Boolean) : Value() {
    override val sortOrder = 1
    override val typeName = "boolean"
    override fun equals(other: Any?) = other is Bool && other.value == value
    override fun hashCode() = value.hashCode()
    override fun toString() = value.toString()

    companion object {
        @JvmField val TRUE = Bool(true)
        @JvmField val FALSE = Bool(false)
        @JvmStatic @JvmName("of") operator fun invoke(value: Boolean) = if (value) TRUE else FALSE
    }
}
