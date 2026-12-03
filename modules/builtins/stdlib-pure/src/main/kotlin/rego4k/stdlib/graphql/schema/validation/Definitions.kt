package rego4k.stdlib.graphql.schema.validation

import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.graphql.ast.Definition
import rego4k.stdlib.graphql.ast.DirectiveLocation
import rego4k.stdlib.graphql.schema.Schema
import rego4k.optins.Rego4kVolatile

private val outputKinds = listOf("SCALAR", "OBJECT", "INTERFACE", "UNION", "ENUM")
private val inputKinds = listOf("SCALAR", "ENUM", "INPUT_OBJECT")

/** gqlparser's `validateTypeDefinitions`: each type definition, in the order of the names. */
@Rego4kVolatile fun validateTypeDefinitions(schema: Schema) {
    for (name in sorted(schema.types.keys)) validateDefinition(schema, schema.types.getValue(name))
}

/** gqlparser's `validateDefinition`. */
private fun validateDefinition(schema: Schema, def: Definition) {
    for (field in def.fields) {
        validateName(field.position, field.name)
        validateTypeRef(schema, field.type)
        validateInputFieldNames(field.defaultValue)
        duplicateArg(field.arguments)?.let { schemaError(it.position, "Argument ${def.name}.${field.name}(${it.name}:) can only be defined once.") }
        validateArgs(schema, field.arguments, null)
        val location = if (def.kind == "INPUT_OBJECT") DirectiveLocation.INPUT_FIELD_DEFINITION else DirectiveLocation.FIELD_DEFINITION
        validateDirectives(schema.directives, field.directives, location.name, null, true)
    }
    for (typ in def.types) {
        val typDef = schema.types[typ] ?: schemaError(def.position, "Undefined type ${GoFmt.goQuote(typ)}.")
        if (typDef.kind != "OBJECT") schemaError(def.position, "${def.kind} type ${GoFmt.goQuote(typ)} must be OBJECT.")
    }
    for ((i, intf) in def.interfaces.withIndex()) {
        if (intf in def.interfaces.subList(0, i)) schemaError(def.position, "Type ${def.name} can only implement $intf once.")
        validateImplements(schema, def, intf)
    }
    when (def.kind) {
        "OBJECT", "INTERFACE" -> {
            if (def.fields.isEmpty()) emptyDefinitionError(def)
            for (field in def.fields) {
                val typ = schema.types[field.type.name] ?: continue
                if (typ.kind !in outputKinds) schemaError(field.position, "${def.kind} ${def.name}: field must be one of ${outputKinds.joinToString(", ")}.")
            }
        }
        "ENUM" -> {
            if (def.enumValues.isEmpty()) emptyDefinitionError(def)
            for (value in def.enumValues) {
                validateName(value.position, value.name)
                if (value.name in setOf("true", "false", "null")) schemaError(value.position, "${def.kind} ${def.name}: non-enum value ${value.name}.")
                validateDirectives(schema.directives, value.directives, DirectiveLocation.ENUM_VALUE.name, null, true)
            }
        }
        "INPUT_OBJECT" -> {
            if (def.fields.isEmpty()) emptyDefinitionError(def)
            for (field in def.fields) {
                val typ = schema.types[field.type.name] ?: continue
                // As in gqlparser, the message has the kind of the type of the field, not the kind of the definition.
                if (typ.kind !in inputKinds) schemaError(field.position, "${typ.kind} ${field.name}: field must be one of ${inputKinds.joinToString(", ")}.")
            }
        }
        "UNION" -> if (def.types.isEmpty()) emptyDefinitionError(def)
    }
    duplicate(def.fields.map { it.name })?.let { j ->
        schemaError(def.fields[j].position, "Field ${def.name}.${def.fields[j].name} can only be defined once.")
    }
    duplicate(def.enumValues.map { it.name })?.let { j ->
        schemaError(def.enumValues[j].position, "Enum value ${def.name}.${def.enumValues[j].name} can only be defined once.")
    }
    // The error has the position of the second member. A definition from an AST object has no positions of its members.
    duplicate(def.types)?.let { j ->
        val position = if (def.typePositions.size == def.types.size) def.typePositions[j] else def.position
        schemaError(position, "Union type ${def.name} can only include type ${def.types[j]} once.")
    }
    if (!def.builtIn) validateName(def.position, def.name)
    // The directives of a type include the directives of its extensions, which are different locations. Thus a directive
    // that is not repeatable can occur more than once.
    validateDirectives(schema.directives, def.directives, def.kind, null, false)
}

/**
 * The index of the second name of the first pair of equal [names], as the loops of gqlparser find it: the first name with a
 * later equal name, and the first such later name.
 */
private fun duplicate(names: List<String>): Int? {
    for (i in names.indices) for (j in i + 1 until names.size) if (names[i] == names[j]) return j
    return null
}

/** gqlparser's `EmptyDefinitionError`: an object, an interface, an input object, an enum or a union has no items. */
private fun emptyDefinitionError(def: Definition): Nothing {
    val what = when (def.kind) {
        "INPUT_OBJECT" -> "input fields"
        "ENUM" -> "unique enum values"
        "UNION" -> "member types"
        else -> "fields"
    }
    schemaError(def.position, "${def.kind} ${def.name}: must define one or more $what.")
}
