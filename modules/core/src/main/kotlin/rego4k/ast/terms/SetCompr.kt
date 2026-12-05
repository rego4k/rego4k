package rego4k.ast.terms

import rego4k.ast.sources.Location
import rego4k.ast.traversals.equalNodes
import java.util.Objects

import rego4k.ast.*
import rego4k.parser.body

/**
 * A set comprehension. It collects [head] for each solution of [body], without duplicates.
 *
 * ```rego
 * {r | some u in input.users; some r in u.roles}
 * # SetCompr(head = r, body = [SomeIn(value = u, collection = input.users), SomeIn(value = r, collection = u.roles)])
 * # every role anyone has
 * ```
 */
data class SetCompr @JvmOverloads constructor(val head: Term, val body: Body, override val location: Location? = null) : Term {
    private val hash = Objects.hash(head, body) // The parts computed their hashes when they were made, so this needs no recursion.

    override fun equals(other: Any?) = other is SetCompr && equalNodes(this, other)
    override fun hashCode() = hash
}
