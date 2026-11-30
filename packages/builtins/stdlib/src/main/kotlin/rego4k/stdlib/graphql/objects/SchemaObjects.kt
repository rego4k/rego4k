package rego4k.stdlib.graphql.objects

import rego4k.stdlib.graphql.ast.Definition
import rego4k.stdlib.graphql.ast.DirectiveDefinition
import rego4k.stdlib.graphql.ast.EnumValueDefinition
import rego4k.stdlib.graphql.ast.OperationTypeDefinition
import rego4k.stdlib.graphql.ast.SchemaDefinition
import rego4k.stdlib.graphql.ast.SchemaDocument
import rego4k.values.Bool
import rego4k.values.Str
import rego4k.values.Value

/** The AST object of a schema document. */
internal fun SchemaDocument.toObject(): Value = obj(
    "Schema" to schemaDefinitions(schema), "SchemaExtension" to schemaDefinitions(schemaExtension),
    "Directives" to arr(directives) {
        obj("Description" to Str(it.description), "Name" to Str(it.name), "Arguments" to fieldDefinitions(it.arguments),
            "Locations" to arr(it.locations) { l -> Str(l) }, "IsRepeatable" to Bool(it.isRepeatable))
    },
    "Definitions" to arr(definitions) { definition(it) }, "Extensions" to arr(extensions) { definition(it) },
)

private fun definition(d: Definition): Value = obj(
    "Kind" to Str(d.kind), "Description" to Str(d.description), "Name" to Str(d.name), "Directives" to directives(d.directives),
    "Interfaces" to arr(d.interfaces) { Str(it) }, "Fields" to fieldDefinitions(d.fields), "Types" to arr(d.types) { Str(it) },
    "EnumValues" to arr(d.enumValues) { obj("Description" to Str(it.description), "Name" to Str(it.name), "Directives" to directives(it.directives)) },
    "BuiltIn" to Bool(d.builtIn),
)

private fun schemaDefinitions(x: List<SchemaDefinition>) = arr(x) {
    obj("Description" to Str(it.description), "Directives" to directives(it.directives),
        "OperationTypes" to arr(it.operationTypes) { t -> obj("Operation" to Str(t.operation), "Type" to Str(t.type)) })
}

/** The schema document of an AST object. The nodes have no positions. */
internal fun Value.toSchemaDocument(): SchemaDocument = SchemaDocument(
    toSchemaDefinitions("Schema"), toSchemaDefinitions("SchemaExtension"),
    list("Directives").map {
        DirectiveDefinition(it.str("Description"), it.str("Name"), it.toFieldDefinitions("Arguments"), it.strings("Locations"), it.bool("IsRepeatable"))
    },
    list("Definitions").map { it.toDefinition() }, list("Extensions").map { it.toDefinition() },
)

private fun Value.toDefinition() = Definition(
    str("Kind"), str("Description"), str("Name"), toDirectives("Directives"), strings("Interfaces"), toFieldDefinitions("Fields"),
    strings("Types"), list("EnumValues").map { EnumValueDefinition(it.str("Description"), it.str("Name"), it.toDirectives("Directives")) },
    bool("BuiltIn"),
)

private fun Value.toSchemaDefinitions(k: String) = list(k).map {
    SchemaDefinition(it.str("Description"), it.toDirectives("Directives"), it.list("OperationTypes").map { t -> OperationTypeDefinition(t.str("Operation"), t.str("Type")) })
}
