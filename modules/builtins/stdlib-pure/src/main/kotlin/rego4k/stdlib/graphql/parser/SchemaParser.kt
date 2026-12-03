package rego4k.stdlib.graphql.parser

import rego4k.stdlib.graphql.ast.Definition
import rego4k.stdlib.graphql.ast.Directive
import rego4k.stdlib.graphql.ast.DirectiveDefinition
import rego4k.stdlib.graphql.ast.DirectiveLocation
import rego4k.stdlib.graphql.ast.EnumValueDefinition
import rego4k.stdlib.graphql.ast.FieldDefinition
import rego4k.stdlib.graphql.ast.OperationTypeDefinition
import rego4k.stdlib.graphql.ast.Position
import rego4k.stdlib.graphql.ast.SchemaDefinition
import rego4k.stdlib.graphql.ast.SchemaDocument
import rego4k.stdlib.graphql.ast.Source
import rego4k.stdlib.graphql.parser.TokenKind as K
import rego4k.optins.Rego4kVolatile

/** Parses a schema document, as gqlparser's `ParseSchema`. The definitions of a built-in [source] are built-in. */
@Rego4kVolatile fun parseSchema(source: Source): SchemaDocument = Parser(source).schemaDocument(source.builtIn)

private val locations = DirectiveLocation.entries.map { it.name }.toSet()

private fun Parser.schemaDocument(builtIn: Boolean): SchemaDocument {
    val schema = ArrayList<SchemaDefinition>()
    val schemaExtension = ArrayList<SchemaDefinition>()
    val directives = ArrayList<DirectiveDefinition>()
    val directiveExtensions = ArrayList<DirectiveDefinition>()
    val definitions = ArrayList<Definition>()
    val extensions = ArrayList<Definition>()
    while (peek().kind != K.EOF) {
        val descriptionToken = peek()
        val desc = description()
        val t = peek()
        if (t.kind != K.Name) unexpected(t)
        when (t.value) {
            "scalar", "type", "interface", "union", "enum", "input" -> definitions += typeDefinition(desc, false, builtIn)
            "schema" -> schema += schemaDefinition(desc, false)
            "directive" -> directives += directiveDefinition(desc)
            "extend" -> {
                // As in gqlparser, an empty description is permitted.
                if (desc.isNotEmpty()) unexpected(descriptionToken)
                expectKeyword("extend")
                val p = peek()
                when (p.value) {
                    "schema" -> schemaExtension += schemaDefinition("", true)
                    "scalar", "type", "interface", "union", "enum", "input" -> extensions += typeDefinition("", true, builtIn)
                    "directive" -> directiveExtensions += directiveExtension()
                    else -> unexpected(p)
                }
            }
            else -> unexpected(next())
        }
    }
    return SchemaDocument(schema, schemaExtension, directives, directiveExtensions, definitions, extensions)
}

/** A schema definition, or an [extension] of the schema. As in gqlparser, its position is the position of the token after `schema`. */
private fun Parser.schemaDefinition(desc: String, extension: Boolean): SchemaDefinition {
    expectKeyword("schema")
    val position = peek().position
    val directives = directives(true)
    val operationTypes = some(K.BraceL, K.BraceR) { operationTypeDefinition() }
    if (extension && directives.isEmpty() && operationTypes.isEmpty()) unexpected(peek())
    return SchemaDefinition(desc, directives, operationTypes, position)
}

private fun Parser.operationTypeDefinition(): OperationTypeDefinition {
    val position = peek().position
    val operation = operationType()
    expect(K.Colon)
    return OperationTypeDefinition(operation, name(), position)
}

private fun Parser.implementsInterfaces(): List<String> {
    if (peek().value != "implements") return emptyList()
    next()
    skip(K.Amp)
    val out = ArrayList<String>()
    do { out += name() } while (skip(K.Amp))
    return out
}

private fun Parser.fieldsDefinition(): List<FieldDefinition> = some(K.BraceL, K.BraceR) {
    val desc = description()
    val t = peek()
    val name = name()
    val arguments = argumentDefinitions()
    expect(K.Colon)
    val type = typeReference()
    FieldDefinition(desc, name, arguments, null, type, directives(true), t.position)
}

private fun Parser.inputValueDefinition(): FieldDefinition {
    val desc = description()
    val t = peek()
    val name = name()
    expect(K.Colon)
    val type = typeReference()
    val default = if (skip(K.Equals)) valueLiteral(true) else null
    return FieldDefinition(desc, name, emptyList(), default, type, directives(true), t.position)
}

private fun Parser.argumentDefinitions(): List<FieldDefinition> = some(K.ParenL, K.ParenR) { inputValueDefinition() }

private fun Parser.typeDefinition(desc: String, extension: Boolean, builtIn: Boolean): Definition {
    val keyword = next()
    val nameToken = peek()
    val name = name()
    fun definition(
        kind: String, directives: List<Directive> = emptyList(), interfaces: List<String> = emptyList(),
        fields: List<FieldDefinition> = emptyList(), types: List<String> = emptyList(), enumValues: List<EnumValueDefinition> = emptyList(),
        typePositions: List<Position> = emptyList(),
    ) = Definition(kind, desc, name, directives, interfaces, fields, types, enumValues, builtIn, nameToken.position, typePositions)
    return when (keyword.value) {
        "scalar" -> { val d = directives(true); if (extension && d.isEmpty()) unexpected(peek()); definition("SCALAR", d) }
        "type", "interface" -> {
            val interfaces = implementsInterfaces()
            val d = directives(true)
            val fields = fieldsDefinition()
            if (extension && interfaces.isEmpty() && d.isEmpty() && fields.isEmpty()) unexpected(peek())
            definition(if (keyword.value == "type") "OBJECT" else "INTERFACE", d, interfaces, fields)
        }
        "union" -> {
            val d = directives(true)
            val types = ArrayList<String>()
            val positions = ArrayList<Position>()
            if (skip(K.Equals)) { skip(K.Pipe); do { positions += peek().position; types += name() } while (skip(K.Pipe)) }
            if (extension && d.isEmpty() && types.isEmpty()) unexpected(peek())
            definition("UNION", d, types = types, typePositions = positions)
        }
        "enum" -> {
            val d = directives(true)
            val values = some(K.BraceL, K.BraceR) {
                val ds = description()
                val t = peek()
                EnumValueDefinition(ds, name(), directives(true), t.position)
            }
            if (extension && d.isEmpty() && values.isEmpty()) unexpected(peek())
            definition("ENUM", d, enumValues = values)
        }
        "input" -> {
            // As in gqlparser, the directives of an input extension can have variables.
            val d = directives(!extension)
            val fields = some(K.BraceL, K.BraceR) { inputValueDefinition() }
            if (extension && d.isEmpty() && fields.isEmpty()) unexpected(peek())
            definition("INPUT_OBJECT", d, fields = fields)
        }
        else -> unexpected(keyword)
    }
}

private fun Parser.directiveDefinition(desc: String): DirectiveDefinition {
    expectKeyword("directive")
    expect(K.At)
    val position = peek().position
    val name = name()
    val arguments = argumentDefinitions()
    val directives = directives(true)
    val repeatable = if (peek().kind == K.Name && peek().value == "repeatable") { next(); true } else false
    expectKeyword("on")
    skip(K.Pipe)
    val out = ArrayList<String>()
    do {
        val t = expect(K.Name)
        if (t.value !in locations) unexpected(t)
        out += t.value
    } while (skip(K.Pipe))
    return DirectiveDefinition(desc, name, arguments, directives, out, repeatable, position)
}

/** A directive extension, for example `extend directive @a @b`. It must add a directive. */
private fun Parser.directiveExtension(): DirectiveDefinition {
    expectKeyword("directive")
    expect(K.At)
    val position = peek().position
    val name = name()
    val directives = directives(true)
    if (directives.isEmpty()) unexpected(peek())
    return DirectiveDefinition("", name, emptyList(), directives, emptyList(), false, position)
}
