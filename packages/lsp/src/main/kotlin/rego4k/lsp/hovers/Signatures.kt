package rego4k.lsp.hovers

import rego4k.builtins.Builtin

/**
 * The signature of [builtin], with OPA's names of its args and of its result, for example `ys := split(x, delimiter)`.
 * An arg without a name shows its type. A builtin without a name for its result shows only the call.
 */
fun signature(builtin: Builtin): String {
    val type = builtin.type
    val names = type.names
    val args = type.args.indices.map { names.getOrNull(it) ?: type.args[it].toString() }
    val result = names.getOrNull(type.args.size)
    val call = "${builtin.name}(${args.joinToString(", ")})"
    return if (result != null) "$result := $call" else call
}
