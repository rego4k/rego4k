package rego4k.types

/**
 * The type of a function: its [args] and its [result]. A builtin declares its type, so that the compiler can examine
 * each call of the builtin. A user function gets its type from its rules.
 *
 * The names of the args and of the result are not part of the type. Two function types are equal if the types of their
 * args and of their results are equal. [compareTypes], [or] and [unifies] also ignore the names, as OPA's type checker
 * does: `Compare` in `v1/types` removes the name of a `NamedType`. Thus a type check does not change when a name changes.
 * A type error and the LSP read the names of the [FunctionArg]s explicitly. The key of a `RegoCache` compares the [signature]s.
 */
class FunctionType(val args: List<FunctionArg>, val result: FunctionArg) : Type {
    override val order get() = 8

    /** The [args] and the [result], with their names. Unlike the type, a signature changes when a name changes. */
    val signature: List<FunctionArg> get() = args + result

    /** The types of the [args]. */
    val argTypes: List<Type?> get() = args.map { it.type }

    override fun equals(other: Any?) = other is FunctionType && argTypes == other.argTypes && result.type == other.result.type

    override fun hashCode() = argTypes.hashCode() * 31 + result.type.hashCode()

    override fun toString() = argTypes.joinToString(", ", "(", ")") { it?.toString() ?: "???" } + " => " + (result.type?.toString() ?: "???")

    /** The union of two function types with the same number of args, or null if the numbers are not the same. The union has no names. */
    fun union(other: FunctionType): FunctionType? =
        if (args.size != other.args.size) null
        else FunctionType(argTypes.zip(other.argTypes) { a, b -> FunctionArg(or(a, b)) }, FunctionArg(or(result.type, other.result.type)))
}
