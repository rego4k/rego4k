package rego4k.values

import rego4k.evaluator.invoke

class Bool private constructor(val value: Boolean) : Value() {
    override val sortOrder = 1
    override val typeName = "boolean"
    override fun compareSameType(other: Value) = value.compareTo((other as Bool).value)
    override fun equals(other: Any?) = other is Bool && other.value == value
    override fun hashCode() = value.hashCode()
    override fun toString() = value.toString()

    companion object {
        val TRUE = Bool(true)
        val FALSE = Bool(false)
        operator fun invoke(value: Boolean) = if (value) TRUE else FALSE
    }
}
