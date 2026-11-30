package rego4k.stdlib.graphql.ast

/** A schema document: the schema definitions, the directive definitions, the type definitions and their extensions. */
internal class SchemaDocument(
    val schema: List<SchemaDefinition>, val schemaExtension: List<SchemaDefinition>, val directives: List<DirectiveDefinition>,
    val definitions: List<Definition>, val extensions: List<Definition>,
)

/** A `schema { ... }` definition or extension. */
internal class SchemaDefinition(val description: String, val directives: List<Directive>, val operationTypes: List<OperationTypeDefinition>)

/** A root operation type of a schema, for example `query: Query`. */
internal class OperationTypeDefinition(val operation: String, val type: String)

/** A directive definition, for example `directive @a(x: Int) on FIELD`. The [locations] are names of [DirectiveLocation]s. */
internal class DirectiveDefinition(
    val description: String, val name: String, val arguments: List<FieldDefinition>, val locations: List<String>, val isRepeatable: Boolean,
)

/**
 * A type definition or a type extension. The [kind] is `SCALAR`, `OBJECT`, `INTERFACE`, `UNION`, `ENUM` or `INPUT_OBJECT`.
 * An object or an interface has [fields] and [interfaces], a union has [types], an enum has [enumValues], and an input object has [fields].
 */
internal class Definition(
    val kind: String, val description: String, val name: String, val directives: List<Directive>, val interfaces: List<String>,
    val fields: List<FieldDefinition>, val types: List<String>, val enumValues: List<EnumValueDefinition>,
    val builtIn: Boolean = false, val position: Position? = null,
) {
    val isLeafType: Boolean get() = kind == "ENUM" || kind == "SCALAR"
    val isAbstractType: Boolean get() = kind == "INTERFACE" || kind == "UNION"
    val isCompositeType: Boolean get() = kind == "OBJECT" || kind == "INTERFACE" || kind == "UNION"
    val isInputType: Boolean get() = kind == "SCALAR" || kind == "ENUM" || kind == "INPUT_OBJECT"

    /** The first field with the [name], as gqlparser's `FieldList.ForName`. */
    fun field(name: String): FieldDefinition? = fields.firstOrNull { it.name == name }
}

/** A field of an object, an interface or an input object, or an argument. Only an input value can have a [defaultValue]. */
internal class FieldDefinition(
    val description: String, val name: String, val arguments: List<FieldDefinition>, val defaultValue: Value?, val type: Type,
    val directives: List<Directive>, val position: Position? = null,
)

/** A value of an enum. */
internal class EnumValueDefinition(val description: String, val name: String, val directives: List<Directive>)
