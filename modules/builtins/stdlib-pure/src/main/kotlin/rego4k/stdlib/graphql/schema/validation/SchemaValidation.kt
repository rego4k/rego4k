package rego4k.stdlib.graphql.schema.validation

import rego4k.stdlib.graphql.ast.Definition
import rego4k.stdlib.graphql.ast.DirectiveDefinition
import rego4k.stdlib.graphql.ast.DirectiveLocation
import rego4k.stdlib.graphql.ast.Position
import rego4k.stdlib.graphql.ast.SchemaDocument
import rego4k.stdlib.graphql.errors.GraphQLException
import rego4k.stdlib.graphql.schema.Schema
import rego4k.stdlib.graphql.schema.preludeDirectiveNames
import rego4k.stdlib.graphql.schema.queryIntrospectionFields
import rego4k.optins.Rego4kVolatile

/**
 * Makes a [Schema] from a schema document, as gqlparser's `ValidateSchemaDocument`. OPA gives it the prelude and the schema
 * document of the user together. It throws a [GraphQLException] at the first error.
 */
@Rego4kVolatile fun validateSchemaDocument(sd: SchemaDocument): Schema {
    val types = LinkedHashMap<String, Definition>()
    for (def in sd.definitions) {
        if (def.name in types) schemaError(def.position, "Cannot redeclare type ${def.name}.")
        types[def.name] = def
    }
    for (ext in sd.extensions) {
        // An extension of a type that is not defined makes a type without a description.
        val def = types[ext.name] ?: Definition(ext.kind, "", ext.name, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), false, ext.position)
        if (def.kind != ext.kind) schemaError(ext.position, "Cannot extend type ${ext.name} because the base type is a ${def.kind}, not ${ext.kind}.")
        types[ext.name] = Definition(def.kind, def.description, def.name, def.directives + ext.directives, def.interfaces + ext.interfaces,
            def.fields + ext.fields, def.types + ext.types, def.enumValues + ext.enumValues, def.builtIn, def.position,
            def.typePositions + ext.typePositions)
    }

    val directives = LinkedHashMap<String, DirectiveDefinition>()
    for (dir in sd.directives) {
        // A schema can declare a directive of the prelude again. The last declaration wins.
        if (dir.name in directives && dir.name !in preludeDirectiveNames) schemaError(dir.position, "Cannot redeclare directive ${dir.name}.")
        directives[dir.name] = dir
    }
    for (ext in sd.directiveExtensions) {
        val def = directives[ext.name] ?: schemaError(ext.position, "Cannot extend directive @${ext.name} because it is not defined.")
        directives[ext.name] = DirectiveDefinition(def.description, def.name, def.arguments, def.directives + ext.directives,
            def.locations, def.isRepeatable, def.position)
    }

    if (sd.schema.size > 1) schemaError(sd.schema[1].position, "Cannot have multiple schema entry points, consider schema extensions instead.")
    // Each root operation type can occur once in the schema definition and its extensions. Its position is the position of its errors.
    val rootPositions = HashMap<String, Position?>()
    val roots = HashMap<String, Definition>()
    for (schemaDefinition in sd.schema + sd.schemaExtension) {
        for (entrypoint in schemaDefinition.operationTypes) {
            if (entrypoint.operation in rootPositions) schemaError(entrypoint.position, "There can be only one ${entrypoint.operation} type in schema.")
            rootPositions[entrypoint.operation] = entrypoint.position
            roots[entrypoint.operation] = types[entrypoint.type]
                ?: schemaError(entrypoint.position, "Schema root ${entrypoint.operation} refers to a type ${entrypoint.type} that does not exist.")
        }
        validateDirectives(directives, schemaDefinition.directives, DirectiveLocation.SCHEMA.name, null, true)
    }
    // Without a schema definition, the types Query, Mutation and Subscription are the root types that the extensions do not give.
    fun root(operation: String, typeName: String) = roots[operation] ?: if (sd.schema.isEmpty()) types[typeName] else null
    val schema = Schema(types, directives, root("query", "Query"), root("mutation", "Mutation"), root("subscription", "Subscription"))

    validateTypeDefinitions(schema)
    validateInputObjectCircularRefs(schema)
    validateDirectiveDefinitions(schema)
    validateRootOperationTypes(schema, rootPositions)
    return withIntrospectionFields(schema)
}

/**
 * gqlparser's `validateRootOperationTypes`: each root operation type is an object. The error has the position of the root
 * operation type in the schema definition, or the position of the type if the type is a root by its name. The messages are of graphql-js.
 */
private fun validateRootOperationTypes(schema: Schema, rootPositions: Map<String, Position?>) {
    val roots = listOf(
        Triple("query", schema.query, "Query root type must be Object type, it cannot be"),
        Triple("mutation", schema.mutation, "Mutation root type must be Object type if provided, it cannot be"),
        Triple("subscription", schema.subscription, "Subscription root type must be Object type if provided, it cannot be"),
    )
    for ((operation, def, message) in roots) {
        if (def == null || def.kind == "OBJECT") continue
        schemaError(if (operation in rootPositions) rootPositions[operation] else def.position, "$message ${def.name}.")
    }
}

/** The [schema] with the introspection fields in its query type. A root type that is the query type also gets them, as in gqlparser. */
private fun withIntrospectionFields(schema: Schema): Schema {
    val query = schema.query ?: return schema
    val withFields = Definition(query.kind, query.description, query.name, query.directives, query.interfaces,
        query.fields + queryIntrospectionFields, query.types, query.enumValues, query.builtIn, query.position, query.typePositions)
    fun replaced(def: Definition) = if (def === query) withFields else def
    return Schema(schema.types.mapValues { replaced(it.value) }, schema.directives, withFields,
        schema.mutation?.let(::replaced), schema.subscription?.let(::replaced))
}
