package rego4k.stdlib.graphql.schema.validation

import rego4k.stdlib.graphql.ast.Position
import rego4k.stdlib.graphql.ast.Source
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.errors.GraphQLException
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/** The location of gqlparser's `ErrorPosf` for a node without a position. A node of an AST object has no position. */
private val noPosition = Position(-1, -1, Source("", "", false))

/** Throws the error of gqlparser's `ErrorPosf`. The schema validation stops at the first error. */
@Rego4kVolatile fun schemaError(position: Position?, message: String): Nothing =
    throw GraphQLException(GraphQLError(message, position ?: noPosition))

/** gqlparser's `validateName`: a name must not begin with "__". */
@Rego4kVolatile fun validateName(position: Position?, name: String) {
    if (name.startsWith("__")) schemaError(position, "Name \"$name\" must not begin with \"__\", which is reserved by GraphQL introspection.")
}

/** The [names] in the order of Go's `sort.Strings`: the order of their UTF-8 bytes. */
@Rego4kVolatile fun sorted(names: Collection<String>): List<String> = names.sortedWith(compareBy { Str(it) })
