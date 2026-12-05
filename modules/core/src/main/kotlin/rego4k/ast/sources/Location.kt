package rego4k.ast.sources

import rego4k.optins.Rego4kVolatile

/**
 * The position of a node in the source: the file name that the parser got, the 1-based [row] and the 1-based [col].
 * The [text] of a term is its source text. The parser does not copy it: it is a view of the source.
 *
 * Its string form is `file:row`, for example `policy.rego:12`. OPA uses this form in error messages.
 * A query has no file name. Then the string form is the text of the node, for example `x / 0`, as in OPA's errors of an
 * evaluation. A node without text has the form `row:col`. The compiler uses [col] to sort the errors of one row, as OPA does.
 *
 * ```rego
 * package app                     # line 1 of policy.rego
 *
 * allow if input.admin            # this rule: Location("policy.rego", row = 3, col = 1)
 * ```
 */
data class Location @JvmOverloads constructor(val file: String, val row: Int, val col: Int, val text: CharSequence = "") {
    override fun toString() = when {
        file.isNotEmpty() -> "$file:$row"
        text.isNotEmpty() -> text.toString()
        else -> "$row:$col"
    }

    /** The position as OPA's parse and compile errors give it: `file:row`, or `row:col` in a query. */
    val position: String get() = if (file.isEmpty()) "$row:$col" else "$file:$row"
}

/** Compares two locations as OPA's `Location.Compare` does: by file, row and column. A null location comes last. */
@Rego4kVolatile fun compareLocations(a: Location?, b: Location?): Int = when {
    a == null && b == null -> 0
    a == null -> 1
    b == null -> -1
    else -> compareValuesBy(a, b, { it.file }, { it.row }, { it.col })
}
