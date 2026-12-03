package rego4k.stdlib.graphql.schema.validation

import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.graphql.ast.Definition
import rego4k.stdlib.graphql.ast.Type
import rego4k.stdlib.graphql.schema.Schema
import rego4k.optins.Rego4kVolatile

/**
 * gqlparser's `validateImplements`: [def] implements the interface [intfName], with the rules of
 * https://spec.graphql.org/October2021/#sec-Objects. Most errors have the position of [def].
 */
@Rego4kVolatile fun validateImplements(schema: Schema, def: Definition, intfName: String) {
    val intf = schema.types[intfName] ?: schemaError(def.position, "Undefined type ${GoFmt.goQuote(intfName)}.")
    if (intf.kind != "INTERFACE") schemaError(def.position, "${GoFmt.goQuote(intfName)} is a non interface type ${intf.kind}.")
    // The check of the ancestors does not find this: def is in its own list of interfaces.
    if (intf.name == def.name) {
        schemaError(def.position, "Type ${def.name} cannot implement itself because it would create a circular reference.")
    }
    val implement = "For ${def.name} to implement ${intf.name}"
    for (requiredField in intf.fields) {
        val foundField = def.field(requiredField.name) ?: schemaError(def.position, "$implement it must have a field called ${requiredField.name}.")
        if (!isCovariant(schema, requiredField.type, foundField.type)) {
            schemaError(foundField.position, "$implement the field ${requiredField.name} must have type ${requiredField.type}.")
        }
        val sameArguments = "$implement the field ${requiredField.name} must have the same arguments but"
        for (requiredArg in requiredField.arguments) {
            val foundArg = foundField.arguments.firstOrNull { it.name == requiredArg.name }
                ?: schemaError(foundField.position, "$sameArguments it is missing ${requiredArg.name}.")
            if (!requiredArg.type.isCompatible(foundArg.type)) schemaError(foundArg.position, "$sameArguments ${requiredArg.name} has the wrong type.")
        }
        for (foundArg in foundField.arguments) {
            if (requiredField.arguments.any { it.name == foundArg.name } || !foundArg.type.nonNull || foundArg.defaultValue != null) continue
            schemaError(foundArg.position,
                "$implement any additional arguments on ${foundField.name} must be optional or have a default value but ${foundArg.name} is required.")
        }
    }
    validateTypeImplementsAncestors(def, intf)
}

/** gqlparser's `validateTypeImplementsAncestors`: [def] also implements each interface that [intf] implements. */
private fun validateTypeImplementsAncestors(def: Definition, intf: Definition) {
    for (transitive in intf.interfaces) {
        if (transitive in def.interfaces) continue
        if (transitive == def.name) {
            schemaError(def.position, "Type ${def.name} cannot implement ${intf.name} because it would create a circular reference.")
        }
        schemaError(def.position, "Type ${def.name} must implement $transitive because it is implemented by ${intf.name}.")
    }
}

/**
 * gqlparser's `isCovariant`: a field of the [actual] type can implement a field of the [required] type.
 * A named type can be a possible type of the required type, for example an object of a union.
 */
private fun isCovariant(schema: Schema, required: Type, actual: Type): Boolean {
    if (required.nonNull && !actual.nonNull) return false
    if (required.namedType != "") {
        return required.namedType == actual.namedType || schema.possibleTypes(required.namedType).any { it.name == actual.namedType }
    }
    // A type of an AST object can have no name and no element type. gqlparser panics for it.
    val requiredElem = required.elem ?: return false
    val actualElem = actual.elem ?: return false
    return isCovariant(schema, requiredElem, actualElem)
}
