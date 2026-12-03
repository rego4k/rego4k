package rego4k.lsp.hovers

import rego4k.builtins.Builtin

/**
 * The signature of [builtin], with OPA's names of its args and of its result, for example `ys := split(x, delimiter)`.
 * An arg without a name shows its type. A builtin without a name for its result shows only the call.
 */
fun signature(builtin: Builtin): String {
    val type = builtin.type
    val call = "${builtin.name}(${type.args.joinToString(", ") { it.name ?: it.type.toString() }})"
    return if (type.result.name != null) "${type.result.name} := $call" else call
}
