package rego4k.ast.sources

/**
 * A comment of the source text: the [location] of its `#`, and its [text] after the `#`.
 * As in OPA, the text does not include the carriage returns at its end.
 *
 * ```rego
 * package app # a comment
 * ```
 * The comment of this line is `Comment(Location("policy.rego", row = 1, col = 13), " a comment")`.
 */
data class Comment(val location: Location, val text: String)
