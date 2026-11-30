package rego4k.values

data object Null : Value() {
    override val sortOrder = 0
    override val typeName = "null"
    override fun toString() = "null"
}
