package rego4k.stdlib.graphql.validation.rules.arguments

import rego4k.stdlib.graphql.ast.Argument
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/** Two arguments of a field or of a directive must not have the same name. The rule reports each name one time, at its second argument. */
@Rego4kVolatile val UniqueArgumentNames = Rule("UniqueArgumentNames") { events, report ->
    fun check(args: List<Argument>) {
        val count = HashMap<String, Int>()
        for (arg in args) {
            if (count.merge(arg.name, 1, Int::plus) == 2) report(GraphQLError("There can be only one argument named \"${arg.name}\".", arg.position))
        }
    }
    events.field.add { _, field -> check(field.arguments) }
    events.directive.add { _, directive -> check(directive.arguments) }
}
