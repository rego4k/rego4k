package rego4k.types

/**
 * The type of a function: the types of its [args] and of its [result]. A builtin declares its type, so that the compiler
 * can examine each call of the builtin. A user function gets its type from its rules.
 *
 * [names] are the names of the args and then the name of the result, as a builtin of OPA declares them. A type error
 * shows them, for example `want: (x: string, y: string)`. A user function has no names.
 */
data class FunctionType(val args: List<Type?>, val result: Type?, val names: List<String> = emptyList()) : Type {
    override val order get() = 8

    override fun toString() = args.joinToString(", ", "(", ")") { it?.toString() ?: "???" } + " => " + (result?.toString() ?: "???")

    /** The union of two function types with the same number of args, or null if the numbers are not the same. */
    fun union(other: FunctionType): FunctionType? =
        if (args.size != other.args.size) null else FunctionType(args.zip(other.args) { a, b -> or(a, b) }, or(result, other.result))
}
