package rego4k.stdlib.graphql.validation.rules.values

import rego4k.stdlib.graphql.ast.ValueKind
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/** Two fields of an object value must not have the same name. */
@Rego4kVolatile val UniqueInputFieldNames = Rule("UniqueInputFieldNames") { events, report ->
    events.value.add { _, value ->
        if (value.kind != ValueKind.ObjectValue) return@add
        val seen = HashSet<String>()
        for (field in value.children) {
            if (!seen.add(field.name)) report(GraphQLError("There can be only one input field named \"${field.name}\".", field.position))
        }
    }
}
