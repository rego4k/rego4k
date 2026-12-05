package rego4k.ast.terms

import rego4k.ast.sources.Location

import rego4k.values.Value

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
 * Refs also use a Scalar for each string key. For example, `input.user` has the path `[Scalar(Str("user"))]`.
 */
data class Scalar @JvmOverloads constructor(val value: Value, override val location: Location? = null) : Term {
    override fun equals(other: Any?) = other is Scalar && other.value == value
    override fun hashCode() = value.hashCode()
}
