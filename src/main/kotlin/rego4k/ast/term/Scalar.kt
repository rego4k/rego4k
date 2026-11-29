package rego4k.ast.term

import rego4k.Value

/**
 * A literal: `null`, a boolean, a number or a string.
 *
 * ```rego
 * null            # Scalar(Null)
 * true            # Scalar(Bool.TRUE)
 * 3.14            # Scalar(Num(3.14))
 * "alice"         # Scalar(Str("alice"))
 * `raw\string`     # Scalar(Str("raw\string")): a raw string; the backslash is kept as written
 * ```
 * Also used for the string keys of refs: `input.user` has path `[Scalar(Str("user"))]`.
 */
data class Scalar(val value: Value) : Term
