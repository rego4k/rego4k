package rego4k.stdlib.graphql.schema

import rego4k.stdlib.graphql.ast.Definition
import rego4k.stdlib.graphql.ast.DirectiveDefinition
import rego4k.optins.Rego4kVolatile

/**
 * A schema that `validateSchemaDocument` made from a schema document, as gqlparser's `ast.Schema`.
 * The [types] keep the order of their definitions: the prelude first. The [query] type has the introspection fields.
 */
@Rego4kVolatile class Schema(
    val types: Map<String, Definition>, val directives: Map<String, DirectiveDefinition>,
    val query: Definition?, val mutation: Definition?, val subscription: Definition?,
) {
    /**
     * The possible types of each type name, as gqlparser's `PossibleTypes`: the members of a union, the objects, interfaces and
     * input objects that implement an interface, and an object or an input object itself. The order is the order of the definitions.
     * An interface that is not defined also has possible types.
     */
    private val possibleTypes: Map<String, List<Definition>> = LinkedHashMap<String, MutableList<Definition>>().apply {
        fun add(name: String, def: Definition?) { if (def != null) getOrPut(name) { ArrayList() } += def }
        for (def in types.values) when (def.kind) {
            "UNION" -> for (t in def.types) add(def.name, types[t])
            "INPUT_OBJECT", "OBJECT" -> { for (i in def.interfaces) add(i, def); add(def.name, def) }
            "INTERFACE" -> for (i in def.interfaces) add(i, def)
        }
    }

    fun possibleTypes(name: String): List<Definition> = possibleTypes[name] ?: emptyList()

    /** The root type of an [operation]. An empty operation is a query. */
    fun rootType(operation: String): Definition? = when (operation) {
        "mutation" -> mutation
        "subscription" -> subscription
        else -> query
    }
}
