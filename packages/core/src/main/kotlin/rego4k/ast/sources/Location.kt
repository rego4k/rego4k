package rego4k.ast.sources

/**
 * The position of a node in the source: the file name that the parser got, the 1-based [row] and the 1-based [col].
 *
 * Its string form is `file:row`, for example `policy.rego:12`. OPA uses this form in error messages.
 * The compiler uses [col] to sort the errors of one row, as OPA does.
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
