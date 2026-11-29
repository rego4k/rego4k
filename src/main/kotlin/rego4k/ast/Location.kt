package rego4k.ast

/**
 * Where a node came from in the source: the file name given to the parser, and the 1-based [row] and [col].
 *
 * Prints as `file:row`, the form OPA uses in error messages, e.g. `policy.rego:12`.
 *
 * ```rego
 * package app                     # line 1 of policy.rego
 *
 * allow if input.admin            # this rule: Location("policy.rego", row = 3, col = 1)
 * ```
 */
data class Location(val file: String, val row: Int, val col: Int) {
    override fun toString() = "$file:$row"
}
