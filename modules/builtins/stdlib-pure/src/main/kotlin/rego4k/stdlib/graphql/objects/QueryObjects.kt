package rego4k.stdlib.graphql.objects

import rego4k.stdlib.graphql.ast.Field
import rego4k.stdlib.graphql.ast.FragmentDefinition
import rego4k.stdlib.graphql.ast.FragmentSpread
import rego4k.stdlib.graphql.ast.InlineFragment
import rego4k.stdlib.graphql.ast.OperationDefinition
import rego4k.stdlib.graphql.ast.QueryDocument
import rego4k.stdlib.graphql.ast.Selection
import rego4k.stdlib.graphql.ast.VariableDefinition
import rego4k.values.Bool
import rego4k.values.Str
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/** The AST object of a query document. */
@Rego4kVolatile fun QueryDocument.toObject(): Value = obj(
    "Operations" to arr(operations) { op ->
        obj("Description" to Str(op.description), "Operation" to Str(op.operation), "Name" to Str(op.name),
            "VariableDefinitions" to variableDefinitions(op.variableDefinitions), "Directives" to directives(op.directives),
            "SelectionSet" to selections(op.selectionSet))
    },
    "Fragments" to arr(fragments) { f ->
        obj("Description" to Str(f.description), "Name" to Str(f.name), "VariableDefinition" to variableDefinitions(f.variableDefinition),
            "TypeCondition" to Str(f.typeCondition), "Directives" to directives(f.directives), "SelectionSet" to selections(f.selectionSet))
    },
)

private fun variableDefinitions(v: List<VariableDefinition>) = arr(v) {
    obj("Description" to Str(it.description), "Variable" to Str(it.variable), "Type" to it.type.toObject(),
        "DefaultValue" to it.defaultValue?.toObject(), "Directives" to directives(it.directives), "Used" to Bool(it.used))
}

private fun selections(selectionSet: List<Selection>): Value? = arr(selectionSet) { x ->
    when (x) {
        is Field -> obj("Alias" to Str(x.alias), "Name" to Str(x.name), "Arguments" to arguments(x.arguments),
            "Directives" to directives(x.directives), "SelectionSet" to selections(x.selectionSet))
        is FragmentSpread -> obj("Name" to Str(x.name), "Directives" to directives(x.directives))
        is InlineFragment -> obj("TypeCondition" to Str(x.typeCondition), "Directives" to directives(x.directives), "SelectionSet" to selections(x.selectionSet))
    }
}

/**
 * The query document of an AST object, as Go's `json.Unmarshal` of gqlparser gives it. As in gqlparser, each selection
 * becomes a field, and the operations and the fragment definitions lose their descriptions. The nodes have no positions.
 */
@Rego4kVolatile fun Value.toQueryDocument(): QueryDocument = QueryDocument(
    list("Operations").map {
        OperationDefinition("", it.str("Operation"), it.str("Name"), it.toVariableDefinitions("VariableDefinitions"),
            it.toDirectives("Directives"), it.toSelections())
    },
    list("Fragments").map {
        FragmentDefinition("", it.str("Name"), it.toVariableDefinitions("VariableDefinition"), it.str("TypeCondition"),
            it.toDirectives("Directives"), it.toSelections())
    },
)

private fun Value.toVariableDefinitions(k: String) = list(k).map {
    VariableDefinition(it.str("Description"), it.str("Variable"), it.get("Type").toType(), it.get("DefaultValue")?.toAstValue(),
        it.toDirectives("Directives"), used = it.bool("Used"))
}

private fun Value.toSelections(): List<Selection> = list("SelectionSet").map {
    Field(it.str("Alias"), it.str("Name"), it.toArguments(), it.toDirectives("Directives"), it.toSelections())
}
