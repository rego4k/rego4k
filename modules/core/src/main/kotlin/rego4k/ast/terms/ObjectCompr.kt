package rego4k.ast.terms

import rego4k.ast.sources.Location
import rego4k.ast.traversals.equalNodes
import java.util.Objects

import rego4k.ast.*
import rego4k.parser.body

/**
 * An object comprehension. It makes a [key]-[value] entry for each solution of [body].
 * If two solutions give different values to the same key, the result is a conflict error.
 *
 * ```rego
 * {u.name: u.age | some u in input.users}
 * # ObjectCompr(key = u.name, value = u.age, body = [SomeIn(value = u, collection = input.users)])   name -> age
 *
 * {k: count(v) | some k, v in groups}
 * # ObjectCompr(key = k, value = count(v), body = [SomeIn(key = k, value = v, collection = groups)])
 * ```
 */
data class ObjectCompr @JvmOverloads constructor(val key: Term, val value: Term, val body: Body, override val location: Location? = null) : Term {
    private val hash = Objects.hash(key, value, body) // The parts computed their hashes when they were made, so this needs no recursion.

    override fun equals(other: Any?) = other is ObjectCompr && equalNodes(this, other)
    override fun hashCode() = hash
}
