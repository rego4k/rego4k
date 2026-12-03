package rego4k.stdlib.graphql.schema.validation

import rego4k.stdlib.graphql.ast.DirectiveDefinition
import rego4k.stdlib.graphql.ast.DirectiveLocation
import rego4k.stdlib.graphql.ast.FieldDefinition
import rego4k.stdlib.graphql.ast.Type
import rego4k.stdlib.graphql.ast.Value
import rego4k.stdlib.graphql.ast.ValueKind
import rego4k.stdlib.graphql.schema.Schema
import rego4k.optins.Rego4kVolatile

/** gqlparser's `duplicateArg`: the first argument whose name is the name of an earlier argument. */
@Rego4kVolatile fun duplicateArg(args: List<FieldDefinition>): FieldDefinition? {
    for ((i, arg1) in args.withIndex()) for (arg2 in args.subList(i + 1, args.size)) if (arg1.name == arg2.name) return arg2
    return null
}

/** gqlparser's `validateArgs`: the arguments of a field, or of the [currentDirective]. */
@Rego4kVolatile fun validateArgs(schema: Schema, args: List<FieldDefinition>, currentDirective: DirectiveDefinition?) {
    for (arg in args) {
        validateName(arg.position, arg.name)
        validateTypeRef(schema, arg.type)
        validateInputFieldNames(arg.defaultValue)
        val def = schema.types.getValue(arg.type.name)
        if (!def.isInputType) schemaError(arg.position, "cannot use ${arg.type} as argument ${arg.name} because ${def.kind} is not a valid input type")
        validateDirectives(schema.directives, arg.directives, DirectiveLocation.ARGUMENT_DEFINITION.name, currentDirective, true)
    }
}

/** gqlparser's `validateTypeRef`: the named type of [typ] is defined. */
@Rego4kVolatile fun validateTypeRef(schema: Schema, typ: Type) {
    if (typ.name !in schema.types) schemaError(typ.position, "Undefined type ${typ.name}.")
}

/** gqlparser's `validateInputFieldNames`: an object value in [value] has each field name only once. */
@Rego4kVolatile fun validateInputFieldNames(value: Value?) {
    if (value == null) return
    val seen = HashSet<String>()
    for (child in value.children) {
        if (value.kind == ValueKind.ObjectValue && !seen.add(child.name)) {
            schemaError(child.position, "There can be only one input field named \"${child.name}\".")
        }
        validateInputFieldNames(child.value)
    }
}
