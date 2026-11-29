package rego4k.value

data object Null : Value() {
    override val sortOrder = 0
    override val typeName = "null"
    override fun compareSameType(other: Value) = 0
    override fun toString() = "null"
}
