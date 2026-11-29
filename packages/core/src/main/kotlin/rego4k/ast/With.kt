package rego4k.ast

import rego4k.ast.term.*

/**
 * A `with` modifier: while its expression is evaluated, [target] (a ref under `input` or `data`, or a function
 * name) is replaced by [value].
 *
 * ```rego
 * allow with input.user as "bob"                  # With(input.user, "bob")
 * allow with data.roles.admin as ["bob"]          # With(data.roles.admin, ArrayTerm(["bob"])): replaces part of data
 * allow with time.now_ns as 1700000000000000000   # With(time.now_ns, 1700000000000000000): a builtin replaced by a value
 * allow with http.send as mock_send               # With(http.send, mock_send): ... or by another function
 * ```
 */
data class With(val target: Ref, val value: Term)
