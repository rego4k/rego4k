package rego4k.stdlib.graphql.ast

import rego4k.optins.Rego4kVolatile

/** A query document: the operations and the fragment definitions. */
@Rego4kVolatile class QueryDocument(val operations: List<OperationDefinition>, val fragments: List<FragmentDefinition>)

/** An operation. The [operation] is `query`, `mutation` or `subscription`. An AST object can give an empty [operation]. */
@Rego4kVolatile class OperationDefinition(
    val description: String, val operation: String, val name: String, val variableDefinitions: List<VariableDefinition>,
    val directives: List<Directive>, val selectionSet: List<Selection>, val position: Position? = null,
)

/** The definition of a variable of an operation. The validation walker sets [definition] and [used]. */
@Rego4kVolatile class VariableDefinition(
    val description: String, val variable: String, val type: Type, val defaultValue: Value?, val directives: List<Directive>,
    val position: Position? = null, var used: Boolean = false,
) {
    var definition: Definition? = null
}

/** A fragment definition. The validation walker sets [definition], the type of the type condition. */
@Rego4kVolatile class FragmentDefinition(
    val description: String, val name: String, val variableDefinition: List<VariableDefinition>, val typeCondition: String,
    val directives: List<Directive>, val selectionSet: List<Selection>, val position: Position? = null,
) {
    var definition: Definition? = null
}
