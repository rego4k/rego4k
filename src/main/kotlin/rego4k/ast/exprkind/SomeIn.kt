package rego4k.ast.exprkind

import rego4k.ast.term.*

/**
 * `some ... in`: iterates [collection], binding [value] (and [key], if given) once per member. [value] and
 * [key] may be patterns.
 *
 * ```rego
 * some role in input.roles             # SomeIn(key = null, value = role, collection = input.roles)
 * some i, role in input.roles          # SomeIn(key = i, value = role, collection = input.roles): index and element
 * some k, v in {"a": 1}                # SomeIn(key = k, value = v, collection = ObjectTerm([("a", 1)])): key and value
 * some [name, age] in people           # SomeIn(key = null, value = ArrayTerm([name, age]), collection = people): a pattern
 * ```
 */
data class SomeIn(val key: Term?, val value: Term, val collection: Term) : ExprKind
