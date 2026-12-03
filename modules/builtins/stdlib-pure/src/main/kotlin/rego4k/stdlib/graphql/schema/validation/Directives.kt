package rego4k.stdlib.graphql.schema.validation

import rego4k.stdlib.graphql.ast.Directive
import rego4k.stdlib.graphql.ast.DirectiveDefinition
import rego4k.stdlib.graphql.ast.DirectiveLocation
import rego4k.stdlib.graphql.ast.ValueKind
import rego4k.stdlib.graphql.schema.Schema
import rego4k.optins.Rego4kVolatile

/** gqlparser's `validateDirectiveDefinitions`: each directive definition, in the order of the names. */
@Rego4kVolatile fun validateDirectiveDefinitions(schema: Schema) {
    for (name in sorted(schema.directives.keys)) validateDirective(schema, schema.directives.getValue(name))
}

private fun validateDirective(schema: Schema, def: DirectiveDefinition) {
    validateName(def.position, def.name)
    duplicateArg(def.arguments)?.let { schemaError(it.position, "Argument @${def.name}(${it.name}:) can only be defined once.") }
    // The directives of a definition include the directives of its extensions. As in graphql-js, a directive that is not
    // repeatable can occur only once in all of them.
    validateDirectives(schema.directives, def.directives, DirectiveLocation.DIRECTIVE_DEFINITION.name, def, true)
    validateArgs(schema, def.arguments, def)
}

/**
 * gqlparser's `validateDirectives`: the [dirs] at a [location] are defined, permitted at the location, and have correct arguments.
 * The [currentDirective] is the directive definition that holds the [dirs], if any. If [singleLocation] is true, the [dirs]
 * come from one place in the text, so a directive that is not repeatable can occur only once.
 */
@Rego4kVolatile fun validateDirectives(
    directives: Map<String, DirectiveDefinition>, dirs: List<Directive>, location: String, currentDirective: DirectiveDefinition?,
    singleLocation: Boolean,
) {
    val seen = HashSet<String>()
    for (dir in dirs) {
        validateName(dir.position, dir.name)
        if (currentDirective != null && dir.name == currentDirective.name) {
            schemaError(dir.position, "Directive ${currentDirective.name} cannot refer to itself.")
        }
        val dirDefinition = directives[dir.name] ?: schemaError(dir.position, "Undefined directive ${dir.name}.")
        if (singleLocation && !seen.add(dir.name) && !dirDefinition.isRepeatable) {
            schemaError(dir.position, "The directive ${dir.name} can only be used once at this location.")
        }
        if (location !in dirDefinition.locations) schemaError(dir.position, "Directive ${dir.name} is not applicable on $location.")
        for ((i, arg) in dir.arguments.withIndex()) {
            if (dirDefinition.arguments.none { it.name == arg.name }) schemaError(arg.position, "Undefined argument ${arg.name} for directive ${dir.name}.")
            if (dir.arguments.subList(0, i).any { it.name == arg.name }) schemaError(arg.position, "There can be only one argument named ${arg.name}.")
        }
        for (schemaArg in dirDefinition.arguments) {
            if (!schemaArg.type.nonNull || schemaArg.defaultValue != null) continue
            val arg = dir.arguments.firstOrNull { it.name == schemaArg.name }
            if (arg == null || arg.value.kind == ValueKind.NullValue) {
                schemaError(dir.position, "Argument ${schemaArg.name} for directive ${dir.name} cannot be null.")
            }
        }
        // As in gqlparser, the errors of the set of arguments come first.
        for (arg in dir.arguments) validateInputFieldNames(arg.value)
    }
}
