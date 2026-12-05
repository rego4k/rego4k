package rego4k.types

/**
 * An arg or the result of a function: its [type], and its [name] if the builtin declares one, as a builtin of OPA does.
 * A type error shows the name before the type, for example `want: (x: string, y: string)`. The args of a user function
 * have no names. A null [type] is unknown.
 */
data class FunctionArg @JvmOverloads constructor(val type: Type?, val name: String? = null)
