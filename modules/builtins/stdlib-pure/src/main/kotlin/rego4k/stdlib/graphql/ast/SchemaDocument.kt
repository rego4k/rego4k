package rego4k.stdlib.graphql.ast

import rego4k.optins.Rego4kVolatile

/**
 * A schema document: the schema definitions, the directive definitions, the type definitions and their extensions.
 * A directive extension, for example `extend directive @a @b`, adds only directives.
 */
@Rego4kVolatile class SchemaDocument(
    val schema: List<SchemaDefinition>, val schemaExtension: List<SchemaDefinition>, val directives: List<DirectiveDefinition>,
    val directiveExtensions: List<DirectiveDefinition>, val definitions: List<Definition>, val extensions: List<Definition>,
) {
    /** The lists of this document, then the lists of [other], as gqlparser's `SchemaDocument.Merge`. */
    operator fun plus(other: SchemaDocument) = SchemaDocument(
        schema + other.schema, schemaExtension + other.schemaExtension, directives + other.directives,
        directiveExtensions + other.directiveExtensions, definitions + other.definitions, extensions + other.extensions,
    )
}

/** A `schema { ... }` definition or extension. */
@Rego4kVolatile class SchemaDefinition(
    val description: String, val directives: List<Directive>, val operationTypes: List<OperationTypeDefinition>, val position: Position? = null,
)

/** A root operation type of a schema, for example `query: Query`. */
@Rego4kVolatile class OperationTypeDefinition(val operation: String, val type: String, val position: Position? = null)

/**
 * A directive definition, for example `directive @a(x: Int) on FIELD`, or a directive extension.
 * The [locations] are names of [DirectiveLocation]s.
 */
@Rego4kVolatile class DirectiveDefinition(
    val description: String, val name: String, val arguments: List<FieldDefinition>, val directives: List<Directive>,
    val locations: List<String>, val isRepeatable: Boolean, val position: Position? = null,
)

/**
 * A type definition or a type extension. The [kind] is `SCALAR`, `OBJECT`, `INTERFACE`, `UNION`, `ENUM` or `INPUT_OBJECT`.
 * An object or an interface has [fields] and [interfaces], a union has [types], an enum has [enumValues], and an input object has [fields].
 * The parser gives the position of each union member in [typePositions]. An AST object gives no positions.
 */
@Rego4kVolatile class Definition(
    val kind: String, val description: String, val name: String, val directives: List<Directive>, val interfaces: List<String>,
    val fields: List<FieldDefinition>, val types: List<String>, val enumValues: List<EnumValueDefinition>,
    val builtIn: Boolean = false, val position: Position? = null, val typePositions: List<Position> = emptyList(),
) {
    val isLeafType: Boolean get() = kind == "ENUM" || kind == "SCALAR"
    val isAbstractType: Boolean get() = kind == "INTERFACE" || kind == "UNION"
    val isCompositeType: Boolean get() = kind == "OBJECT" || kind == "INTERFACE" || kind == "UNION"
    val isInputType: Boolean get() = kind == "SCALAR" || kind == "ENUM" || kind == "INPUT_OBJECT"

    /** The first field with the [name], as gqlparser's `FieldList.ForName`. */
    fun field(name: String): FieldDefinition? = fields.firstOrNull { it.name == name }
}

/** A field of an object, an interface or an input object, or an argument. Only an input value can have a [defaultValue]. */
@Rego4kVolatile class FieldDefinition(
    val description: String, val name: String, val arguments: List<FieldDefinition>, val defaultValue: Value?, val type: Type,
    val directives: List<Directive>, val position: Position? = null,
)

/** A value of an enum. */
@Rego4kVolatile class EnumValueDefinition(val description: String, val name: String, val directives: List<Directive>, val position: Position? = null)
