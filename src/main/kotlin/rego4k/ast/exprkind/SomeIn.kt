package rego4k.ast.exprkind

import rego4k.ast.term.*

/**
 * `some ... in`: iterates [collection], binding [value] (and [key], if given) once per member. [value] and
 * [key] may be patterns.
 *
 * ```rego
 * some role in input.roles             # SomeIn(key = null, value = role, collection = input.roles)
 * some i, role in input.roles          # array index and element
 * some k, v in {"a": 1}                # object key and value
 * some [name, age] in people           # a pattern: destructures each member
 * ```
 */
data class SomeIn(val key: Term?, val value: Term, val collection: Term) : ExprKind
