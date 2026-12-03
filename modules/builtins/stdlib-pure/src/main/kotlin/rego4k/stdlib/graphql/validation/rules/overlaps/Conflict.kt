package rego4k.stdlib.graphql.validation.rules.overlaps

import rego4k.stdlib.graphql.ast.Position
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.optins.Rego4kVolatile

/**
 * A conflict of two fields with the same [responseName], as gqlparser's `ConflictMessage`. A conflict of the fields
 * themselves has a [message]. A conflict of their subfields has [subConflicts] and no message.
 */
@Rego4kVolatile class Conflict(val responseName: String, private val message: String, private val subConflicts: List<Conflict>, private val position: Position?) {
    private fun reason(): String =
        if (subConflicts.isEmpty()) message
        else subConflicts.joinToString(" and ") { "subfields \"${it.responseName}\" conflict because ${it.reason()}" }

    fun error() = GraphQLError(
        "Fields \"$responseName\" conflict because ${reason()}. Use different aliases on the fields to fetch both if this was intentional.",
        position,
    )
}
