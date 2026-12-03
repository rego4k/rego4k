package rego4k.stdlib.graphql.parser

import rego4k.stdlib.graphql.ast.Field
import rego4k.stdlib.graphql.ast.FragmentDefinition
import rego4k.stdlib.graphql.ast.FragmentSpread
import rego4k.stdlib.graphql.ast.InlineFragment
import rego4k.stdlib.graphql.ast.OperationDefinition
import rego4k.stdlib.graphql.ast.QueryDocument
import rego4k.stdlib.graphql.ast.Selection
import rego4k.stdlib.graphql.ast.Source
import rego4k.stdlib.graphql.ast.VariableDefinition
import rego4k.stdlib.graphql.parser.TokenKind as K
import rego4k.optins.Rego4kVolatile

/** Parses a query document, as gqlparser's `ParseQuery`. */
@Rego4kVolatile fun parseQuery(source: Source): QueryDocument = Parser(source).queryDocument()

private fun Parser.queryDocument(): QueryDocument {
    val operations = ArrayList<OperationDefinition>()
    val fragments = ArrayList<FragmentDefinition>()
    while (peek().kind != K.EOF) {
        val t = peek()
        val desc = description()
        val t2 = peek()
        when {
            t2.kind == K.BraceL -> operations += OperationDefinition(desc, "query", "", emptyList(), emptyList(), requiredSelectionSet(), t2.position)
            t2.kind == K.Name -> when (t2.value) {
                "query", "mutation", "subscription" -> operations += operation(desc)
                "fragment" -> fragments += fragmentDefinition(desc)
                else -> unexpected(t2)
            }
            else -> unexpected(if (desc.isNotEmpty()) t else t2)
        }
    }
    return QueryDocument(operations, fragments)
}

private fun Parser.operation(desc: String): OperationDefinition {
    val t = peek()
    val type = operationType()
    val name = if (peek().kind == K.Name) next().value else ""
    val variables = variableDefinitions()
    val directives = directives(false)
    return OperationDefinition(desc, type, name, variables, directives, requiredSelectionSet(), t.position)
}

private fun Parser.variableDefinitions(): List<VariableDefinition> = some(K.ParenL, K.ParenR) {
    val desc = description()
    val t = expect(K.Dollar)
    val variable = name()
    expect(K.Colon)
    val type = typeReference()
    val default = if (skip(K.Equals)) valueLiteral(true) else null
    VariableDefinition(desc, variable, type, default, directives(true), t.position)
}

private fun Parser.requiredSelectionSet(): List<Selection> {
    if (peek().kind != K.BraceL) error(peek(), "Expected ${K.BraceL}, found ${peek().kind}")
    return selectionSet()
}

private fun Parser.selectionSet(): List<Selection> = some(K.BraceL, K.BraceR) { if (peek().kind == K.Spread) fragment() else field() }

private fun Parser.field(): Field {
    val t = peek()
    val alias = name()
    val name = if (skip(K.Colon)) name() else alias
    val arguments = arguments(false)
    val directives = directives(false)
    val selectionSet = if (peek().kind == K.BraceL) selectionSet() else emptyList()
    return Field(alias, name, arguments, directives, selectionSet, t.position)
}

private fun Parser.fragment(): Selection {
    expect(K.Spread)
    val t = peek()
    if (t.kind == K.Name && t.value != "on") return FragmentSpread(fragmentName(), directives(false), t.position)
    var typeCondition = ""
    if (t.value == "on") { next(); typeCondition = name() }
    val directives = directives(false)
    return InlineFragment(typeCondition, directives, requiredSelectionSet(), t.position)
}

private fun Parser.fragmentDefinition(desc: String): FragmentDefinition {
    val t = expectKeyword("fragment")
    val name = fragmentName()
    val variables = variableDefinitions()
    expectKeyword("on")
    val typeCondition = name()
    val directives = directives(false)
    return FragmentDefinition(desc, name, variables, typeCondition, directives, requiredSelectionSet(), t.position)
}

private fun Parser.fragmentName(): String {
    if (peek().value == "on") unexpected(next())
    return name()
}
