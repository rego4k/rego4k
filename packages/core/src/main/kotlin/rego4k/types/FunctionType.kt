package rego4k.types

/**
 * The type of a function: the types of its [args] and of its [result]. A builtin declares its type, so that the compiler
 * can examine each call of the builtin. A user function gets its type from its rules.
 */
data class FunctionType(val args: List<Type?>, val result: Type?) : Type {
    override val order get() = 8

    override fun toString() = args.joinToString(", ", "(", ")") { it?.toString() ?: "???" } + " => " + (result?.toString() ?: "???")

    /** The union of two function types with the same number of args, or null if the numbers are not the same. */
    fun union(other: FunctionType): FunctionType? =
        if (args.size != other.args.size) null else FunctionType(args.zip(other.args) { a, b -> or(a, b) }, or(result, other.result))
}
