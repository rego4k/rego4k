package rego4k.stdlib.graphql.validation

import rego4k.stdlib.graphql.ast.Directive
import rego4k.stdlib.graphql.ast.Field
import rego4k.stdlib.graphql.ast.FragmentDefinition
import rego4k.stdlib.graphql.ast.FragmentSpread
import rego4k.stdlib.graphql.ast.InlineFragment
import rego4k.stdlib.graphql.ast.OperationDefinition
import rego4k.stdlib.graphql.ast.Value
import rego4k.stdlib.graphql.ast.VariableDefinition
import rego4k.optins.Rego4kVolatile

/** An observer of a kind of node. */
@Rego4kVolatile typealias Observer<T> = (Walker, T) -> Unit

/**
 * The observers of the nodes, as gqlparser's `core.Events`. A rule adds its observers. The [Walker] calls the observers
 * of a node in the order in which the rules added them.
 */
@Rego4kVolatile class Events {
    val operation = ArrayList<Observer<OperationDefinition>>()
    val field = ArrayList<Observer<Field>>()
    val fragment = ArrayList<Observer<FragmentDefinition>>()
    val inlineFragment = ArrayList<Observer<InlineFragment>>()
    val fragmentSpread = ArrayList<Observer<FragmentSpread>>()
    val directive = ArrayList<Observer<Directive>>()
    val directiveList = ArrayList<Observer<List<Directive>>>()
    val value = ArrayList<Observer<Value>>()
    val variable = ArrayList<Observer<VariableDefinition>>()
}
