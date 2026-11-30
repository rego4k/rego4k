package rego4k.stdlib.graphql.parser

import rego4k.stdlib.graphql.ast.Definition
import rego4k.stdlib.graphql.ast.Directive
import rego4k.stdlib.graphql.ast.DirectiveDefinition
import rego4k.stdlib.graphql.ast.DirectiveLocation
import rego4k.stdlib.graphql.ast.EnumValueDefinition
import rego4k.stdlib.graphql.ast.FieldDefinition
import rego4k.stdlib.graphql.ast.OperationTypeDefinition
import rego4k.stdlib.graphql.ast.SchemaDefinition
import rego4k.stdlib.graphql.ast.SchemaDocument
import rego4k.stdlib.graphql.parser.TokenKind as K

/** Parses a schema document, as gqlparser's `ParseSchema`. */
internal fun parseSchema(text: String): SchemaDocument = Parser(text).schemaDocument()

private val locations = DirectiveLocation.entries.map { it.name }.toSet()

private fun Parser.schemaDocument(): SchemaDocument {
    val schema = ArrayList<SchemaDefinition>()
    val schemaExtension = ArrayList<SchemaDefinition>()
    val directives = ArrayList<DirectiveDefinition>()
    val definitions = ArrayList<Definition>()
    val extensions = ArrayList<Definition>()
    while (peek().kind != K.EOF) {
        val descriptionToken = peek()
        val desc = description()
        val t = peek()
        if (t.kind != K.Name) unexpected(t)
        when (t.value) {
            "scalar", "type", "interface", "union", "enum", "input" -> definitions += typeDefinition(desc, false)
            "schema" -> schema += schemaDefinition(desc)
            "directive" -> directives += directiveDefinition(desc)
            "extend" -> {
                if (desc.isNotEmpty() || descriptionToken.kind == K.Str || descriptionToken.kind == K.Block) unexpected(descriptionToken)
                expectKeyword("extend")
                val p = peek()
                when (p.value) {
                    "schema" -> schemaExtension += schemaExtension()
                    "scalar", "type", "interface", "union", "enum", "input" -> extensions += typeDefinition("", true)
                    else -> unexpected(p)
                }
            }
            else -> unexpected(next())
        }
    }
    return SchemaDocument(schema, schemaExtension, directives, definitions, extensions)
}

private fun Parser.schemaDefinition(desc: String): SchemaDefinition {
    expectKeyword("schema")
    val directives = directives(true)
    return SchemaDefinition(desc, directives, some(K.BraceL, K.BraceR) { operationTypeDefinition() })
}

private fun Parser.operationTypeDefinition(): OperationTypeDefinition {
    val operation = operationType()
    expect(K.Colon)
    return OperationTypeDefinition(operation, name())
}

private fun Parser.schemaExtension(): SchemaDefinition {
    expectKeyword("schema")
    val directives = directives(true)
    val operationTypes = some(K.BraceL, K.BraceR) { operationTypeDefinition() }
    if (directives.isEmpty() && operationTypes.isEmpty()) unexpected(peek())
    return SchemaDefinition("", directives, operationTypes)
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

private fun Parser.typeDefinition(desc: String, extension: Boolean): Definition {
    val keyword = next()
    val nameToken = peek()
    val name = name()
    fun definition(
        kind: String, directives: List<Directive> = emptyList(), interfaces: List<String> = emptyList(),
        fields: List<FieldDefinition> = emptyList(), types: List<String> = emptyList(), enumValues: List<EnumValueDefinition> = emptyList(),
    ) = Definition(kind, desc, name, directives, interfaces, fields, types, enumValues, false, nameToken.position)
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
            if (skip(K.Equals)) { skip(K.Pipe); do { types += name() } while (skip(K.Pipe)) }
            if (extension && d.isEmpty() && types.isEmpty()) unexpected(peek())
            definition("UNION", d, types = types)
        }
        "enum" -> {
            val d = directives(true)
            val values = some(K.BraceL, K.BraceR) { val ds = description(); val vn = name(); EnumValueDefinition(ds, vn, directives(true)) }
            if (extension && d.isEmpty() && values.isEmpty()) unexpected(peek())
            definition("ENUM", d, enumValues = values)
        }
        "input" -> {
            val d = directives(true)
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
    val name = name()
    val arguments = argumentDefinitions()
    val repeatable = if (peek().value == "repeatable") { next(); true } else false
    expectKeyword("on")
    skip(K.Pipe)
    val out = ArrayList<String>()
    do {
        val t = expect(K.Name)
        if (t.value !in locations) unexpected(t)
        out += t.value
    } while (skip(K.Pipe))
    return DirectiveDefinition(desc, name, arguments, out, repeatable)
}
