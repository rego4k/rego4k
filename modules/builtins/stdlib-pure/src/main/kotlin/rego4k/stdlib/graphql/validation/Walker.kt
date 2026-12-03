package rego4k.stdlib.graphql.validation

import rego4k.stdlib.graphql.ast.Argument
import rego4k.stdlib.graphql.ast.Definition
import rego4k.stdlib.graphql.ast.Directive
import rego4k.stdlib.graphql.ast.DirectiveLocation
import rego4k.stdlib.graphql.ast.Field
import rego4k.stdlib.graphql.ast.FieldDefinition
import rego4k.stdlib.graphql.ast.FragmentDefinition
import rego4k.stdlib.graphql.ast.FragmentSpread
import rego4k.stdlib.graphql.ast.InlineFragment
import rego4k.stdlib.graphql.ast.OperationDefinition
import rego4k.stdlib.graphql.ast.QueryDocument
import rego4k.stdlib.graphql.ast.Selection
import rego4k.stdlib.graphql.ast.Type
import rego4k.stdlib.graphql.ast.Value
import rego4k.stdlib.graphql.ast.ValueKind
import rego4k.stdlib.graphql.schema.Schema
import rego4k.optins.Rego4kVolatile

/**
 * gqlparser's `core.Walker`. It visits the operations, then the fragment definitions. It sets the definitions of the nodes
 * (for example [Field.definition]) and calls the observers of each node after the observers of its children.
 * In an operation, the walker visits the selections of each fragment at its first spread.
 */
@Rego4kVolatile class Walker(val schema: Schema, val document: QueryDocument, private val events: Events) {
    /** The operation that the walker visits. It is null while the walker visits a fragment definition. */
    var currentOperation: OperationDefinition? = null
        private set

    /** The first fragment definition with each name. */
    private val fragments = document.fragments.reversed().associateBy { it.name }
    private var validatedFragmentSpreads = HashSet<String>()

    fun walk() {
        for (operation in document.operations) {
            validatedFragmentSpreads = HashSet()
            walkOperation(operation)
        }
        for (fragment in document.fragments) {
            validatedFragmentSpreads = HashSet()
            walkFragment(fragment)
        }
    }

    private fun walkOperation(operation: OperationDefinition) {
        currentOperation = operation
        for (varDef in operation.variableDefinitions) {
            varDef.definition = schema.types[varDef.type.name]
            events.variable.forEach { it(this, varDef) }
            varDef.defaultValue?.let {
                it.expectedType = varDef.type
                it.definition = schema.types[varDef.type.name]
            }
        }
        val def = schema.rootType(operation.operation)
        val location = when (operation.operation) {
            "mutation" -> DirectiveLocation.MUTATION
            "subscription" -> DirectiveLocation.SUBSCRIPTION
            else -> DirectiveLocation.QUERY
        }
        for (varDef in operation.variableDefinitions) {
            varDef.defaultValue?.let { walkValue(it) }
            walkDirectives(varDef.directives, DirectiveLocation.VARIABLE_DEFINITION)
        }
        walkDirectives(operation.directives, location)
        walkSelectionSet(def, operation.selectionSet)
        events.operation.forEach { it(this, operation) }
        currentOperation = null
    }

    private fun walkFragment(fragment: FragmentDefinition) {
        val def = schema.types[fragment.typeCondition]
        fragment.definition = def
        walkDirectives(fragment.directives, DirectiveLocation.FRAGMENT_DEFINITION)
        walkSelectionSet(def, fragment.selectionSet)
        events.fragment.forEach { it(this, fragment) }
    }

    private fun walkDirectives(directives: List<Directive>, location: DirectiveLocation) {
        for (dir in directives) {
            val def = schema.directives[dir.name]
            dir.definition = def
            dir.location = location
            for (arg in dir.arguments) walkArgument(def?.arguments?.firstOrNull { it.name == arg.name }, arg)
            events.directive.forEach { it(this, dir) }
        }
        events.directiveList.forEach { it(this, directives) }
    }

    private fun walkValue(value: Value) {
        val operation = currentOperation
        if (value.kind == ValueKind.Variable && operation != null) {
            value.variableDefinition = operation.variableDefinitions.firstOrNull { it.variable == value.raw }
            value.variableDefinition?.used = true
        }
        if (value.kind == ValueKind.ObjectValue) {
            for (child in value.children) {
                value.definition?.field(child.name)?.let { fieldDef ->
                    child.value.expectedType = fieldDef.type
                    child.value.expectedTypeHasDefault = fieldDef.defaultValue != null && fieldDef.defaultValue.kind != ValueKind.NullValue
                    child.value.definition = schema.types[fieldDef.type.name]
                }
                walkValue(child.value)
            }
        }
        if (value.kind == ValueKind.ListValue) {
            for (child in value.children) {
                value.expectedType?.elem?.let { elem ->
                    child.value.expectedType = elem
                    child.value.definition = value.definition
                }
                walkValue(child.value)
            }
        }
        events.value.forEach { it(this, value) }
    }

    private fun walkArgument(argDef: FieldDefinition?, arg: Argument) {
        if (argDef != null) {
            arg.value.expectedType = argDef.type
            arg.value.expectedTypeHasDefault = argDef.defaultValue != null && argDef.defaultValue.kind != ValueKind.NullValue
            arg.value.definition = schema.types[argDef.type.name]
        }
        walkValue(arg.value)
    }

    private fun walkSelectionSet(parentDef: Definition?, selectionSet: List<Selection>) {
        for (selection in selectionSet) walkSelection(parentDef, selection)
    }

    private fun walkSelection(parentDef: Definition?, selection: Selection) {
        when (selection) {
            is Field -> {
                val def = if (selection.name == "__typename") FieldDefinition("", "__typename", emptyList(), null, Type("String", null, false), emptyList())
                else parentDef?.field(selection.name)
                selection.definition = def
                selection.objectDefinition = parentDef
                val nextParentDef = def?.let { schema.types[it.type.name] }
                for (arg in selection.arguments) walkArgument(def?.arguments?.firstOrNull { it.name == arg.name }, arg)
                walkDirectives(selection.directives, DirectiveLocation.FIELD)
                walkSelectionSet(nextParentDef, selection.selectionSet)
                events.field.forEach { it(this, selection) }
            }
            is InlineFragment -> {
                selection.objectDefinition = parentDef
                val nextParentDef = if (selection.typeCondition != "") schema.types[selection.typeCondition] else parentDef
                walkDirectives(selection.directives, DirectiveLocation.INLINE_FRAGMENT)
                walkSelectionSet(nextParentDef, selection.selectionSet)
                events.inlineFragment.forEach { it(this, selection) }
            }
            is FragmentSpread -> {
                val def = fragments[selection.name]
                selection.definition = def
                selection.objectDefinition = parentDef
                val nextParentDef = def?.let { schema.types[it.typeCondition] }
                walkDirectives(selection.directives, DirectiveLocation.FRAGMENT_SPREAD)
                if (def != null && validatedFragmentSpreads.add(def.name)) {
                    walkDirectives(def.directives, DirectiveLocation.FRAGMENT_DEFINITION)
                    walkSelectionSet(nextParentDef, def.selectionSet)
                }
                events.fragmentSpread.forEach { it(this, selection) }
            }
        }
    }
}
