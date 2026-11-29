package rego4k.ast

/**
 * The position of a node in the source. It holds the file name that the parser got, and the 1-based [row] and [col].
 *
 * Its string form is `file:row`, for example `policy.rego:12`. OPA uses this form in error messages.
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
