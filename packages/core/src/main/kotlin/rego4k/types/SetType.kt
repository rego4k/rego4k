package rego4k.types

/** The type of a set with elements of type [of]. If [of] is null, the set is empty: `set()` has this type. */
data class SetType(val of: Type?) : Type {
    override val order get() = 6

    override fun toString() = "set[${of?.toString() ?: "???"}]"
}
