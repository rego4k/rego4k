package rego4k.stdlib.graphql.validation.rules.fields

import rego4k.stdlib.graphql.ast.Definition
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.schema.Schema
import rego4k.stdlib.graphql.validation.Rule
import rego4k.stdlib.graphql.validation.quotedOrList
import rego4k.stdlib.graphql.validation.suggestionList
import rego4k.optins.Rego4kVolatile

/**
 * A field must exist on its type. The message suggests inline fragments on the types that have the field,
 * or else the fields with a similar name.
 */
@Rego4kVolatile val FieldsOnCorrectType = Rule("FieldsOnCorrectType") { events, report ->
    events.field.add { walker, field ->
        val parent = field.objectDefinition
        if (parent == null || field.definition != null) return@add
        val typeNames = suggestedTypeNames(walker.schema, parent, field.name)
        val fieldNames = if (parent.kind == "OBJECT" || parent.kind == "INTERFACE") suggestionList(field.name, parent.fields.map { it.name }) else emptyList()
        val suggestion = when {
            typeNames.isNotEmpty() -> " Did you mean to use an inline fragment on ${quotedOrList(typeNames)}?"
            fieldNames.isNotEmpty() -> " Did you mean ${quotedOrList(fieldNames)}?"
            else -> ""
        }
        report(GraphQLError("Cannot query field \"${field.name}\" on type \"${parent.name}\".$suggestion", field.position))
    }
}

/**
 * The possible types of an abstract [parent] that have the field, and the interfaces of these types that have the field.
 * The types that more of these types implement come first. Types with the same count are in the order of their names.
 */
private fun suggestedTypeNames(schema: Schema, parent: Definition, name: String): List<String> {
    if (!parent.isAbstractType) return emptyList()
    val objectTypes = ArrayList<String>()
    val interfaceTypes = ArrayList<String>()
    val interfaceUsageCount = HashMap<String, Int>()
    for (possibleType in schema.possibleTypes(parent.name)) {
        if (possibleType.field(name) == null) continue
        objectTypes += possibleType.name
        for (possibleInterface in possibleType.interfaces) {
            if (schema.types[possibleInterface]?.field(name) == null) continue
            if (possibleInterface !in interfaceUsageCount) interfaceTypes += possibleInterface
            interfaceUsageCount.merge(possibleInterface, 1, Int::plus)
        }
    }
    return (interfaceTypes + objectTypes).sortedWith(compareByDescending<String> { interfaceUsageCount[it] ?: 0 }.thenBy { it })
}
