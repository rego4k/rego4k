package rego4k.types

/**
 * The type of an array. The first elements have the [static] types. The elements after them have the [dynamic] type.
 * If [dynamic] is null, the array has exactly the static elements. For example, `[1, "a"]` is `array<number, string>`.
 * A null element type is unknown, as in OPA.
 */
data class ArrayType(val static: List<Type?>, val dynamic: Type?) : Type {
    override val order get() = 4

    /** The type of the element at [pos], or null if the array cannot have that element. */
    fun select(pos: Int): Type? = when {
        pos < 0 -> null
        pos < static.size -> static[pos]
        else -> dynamic
    }

    override fun toString() = "array" + (if (static.isEmpty()) "" else static.joinToString(", ", "<", ">") { it?.toString() ?: "???" }) + (dynamic?.let { "[$it]" } ?: "")
}
