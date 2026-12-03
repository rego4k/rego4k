package rego4k.stdlib.graphql

import rego4k.builtins.Builtin
import rego4k.builtins.BuiltinException
import rego4k.builtins.str
import rego4k.builtins.typeError
import rego4k.stdlib.graphql.ast.QueryDocument
import rego4k.stdlib.graphql.ast.SchemaDocument
import rego4k.stdlib.graphql.ast.Source
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.errors.GraphQLException
import rego4k.stdlib.graphql.errors.text
import rego4k.stdlib.graphql.objects.toObject
import rego4k.stdlib.graphql.objects.toQueryDocument
import rego4k.stdlib.graphql.objects.toSchemaDocument
import rego4k.stdlib.graphql.parser.parseQuery
import rego4k.stdlib.graphql.parser.parseSchema
import rego4k.stdlib.graphql.schema.Schema
import rego4k.stdlib.graphql.schema.prelude
import rego4k.stdlib.graphql.schema.validation.validateSchemaDocument
import rego4k.stdlib.graphql.validation.rules.defaultRules
import rego4k.stdlib.graphql.validation.validate
import rego4k.types.ArrayType
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/**
 * The `graphql.*` builtins. They follow github.com/vektah/gqlparser/v2, which OPA uses: the parser, the AST objects,
 * the schema and the validation with the default rules.
 */
object GraphQL {
    /**
     * The error of OPA's `formatGqlParserError` for the [text] of a gqlparser error: the text after the first location,
     * without one ".\n" at the end, and the location. A text without a location at its start gets the prefix "GraphQL parse error: ".
     */
    private fun opaError(text: String): BuiltinException {
        val parts = text.split(":", limit = 4)
        val row = parts.getOrNull(1)?.toULongOrNull()
        val col = parts.getOrNull(2)?.toULongOrNull()
        if (parts.size < 4 || row == null || col == null) return BuiltinException("GraphQL parse error: $text")
        return BuiltinException("${parts[3].trimStart(' ').removeSuffix(".\n")} in GraphQL string at location $row:$col")
    }

    /** Runs [f]. A parser error becomes the error of OPA. */
    private inline fun <T> parsing(f: () -> T): T = try { f() } catch (e: GraphQLException) { throw opaError(e.error.toString()) }

    /** OPA gives a GraphQL text of the user to gqlparser as a source without a name. */
    private fun input(text: String) = Source("", text, false)

    /** OPA validates the prelude and the schema document together, as gqlparser's `LoadSchema`. It wraps the error of the schema. */
    @Rego4kVolatile fun loadSchema(doc: SchemaDocument): Schema =
        try { validateSchemaDocument(prelude + doc) } catch (e: GraphQLException) { throw BuiltinException("Error in gqlparser SchemaDocument to Schema conversion: ${e.error}") }

    // As in OPA, the type errors count the operands from 0.
    private fun queryArg(v: Value): QueryDocument = when (v) {
        is Str -> parsing { parseQuery(input(v.value)) }
        is Obj -> parsing { v.toQueryDocument() }
        else -> throw typeError(0, v, "string", "object")
    }

    private fun schemaArg(v: Value): SchemaDocument = when (v) {
        is Str -> parsing { parseSchema(input(v.value)) }
        is Obj -> parsing { v.toSchemaDocument() }
        else -> throw typeError(1, v, "string", "object")
    }

    /** Validates the query. The errors of all the rules become one error of OPA. */
    private fun validated(schema: Schema, query: QueryDocument) {
        val errors: List<GraphQLError> = validate(schema, query, defaultRules)
        if (errors.isNotEmpty()) throw opaError(errors.text())
    }

    /** Tells if [f] completes without an error of GraphQL. */
    private inline fun succeeds(f: () -> Unit): Boolean = try { f(); true } catch (_: BuiltinException) { false }

    private val queryOrSchema = Type.anyOf(ScalarType.STRING, Type.objectOf(Type.ANY, Type.ANY))

    val all = listOf(
        Builtin.Pure("graphql.parse_query", Type.function("query" to ScalarType.STRING, result = "output" to Type.objectOf(Type.ANY, Type.ANY)), description = "Returns an AST object for a GraphQL query.") { args -> parsing { parseQuery(input(args.str(0))).toObject() } },
        Builtin.Pure("graphql.parse_schema", Type.function("schema" to ScalarType.STRING, result = "output" to Type.objectOf(Type.ANY, Type.ANY)), description = "Returns an AST object for a GraphQL schema.") { args -> parsing { parseSchema(input(args.str(0))).toObject() } },
        Builtin.Pure("graphql.schema_is_valid", Type.function("schema" to queryOrSchema, result = "output" to ScalarType.BOOLEAN), description = "Checks that the input is a valid GraphQL schema. The schema can be either a GraphQL string or an AST object from the other GraphQL builtin functions.") { args ->
            Bool(succeeds { loadSchema(schemaArg(args[0])) })
        },
        Builtin.Pure("graphql.is_valid", Type.function("query" to queryOrSchema, "schema" to queryOrSchema, result = "output" to ScalarType.BOOLEAN), description = "Checks that a GraphQL query is valid against a given schema. The query and/or schema can be either GraphQL strings or AST objects from the other GraphQL builtin functions.") { args ->
            Bool(succeeds { val query = queryArg(args[0]); validated(loadSchema(schemaArg(args[1])), query) })
        },
        Builtin.Pure("graphql.parse_and_verify", Type.function("query" to queryOrSchema, "schema" to queryOrSchema, result = "output" to ArrayType(listOf(ScalarType.BOOLEAN, Type.objectOf(Type.ANY, Type.ANY), Type.objectOf(Type.ANY, Type.ANY)), null)), description = "Returns a boolean indicating success or failure alongside the parsed ASTs for a given GraphQL query and schema after validating the query against the schema. The query and/or schema can be either GraphQL strings or AST objects from the other GraphQL builtin functions.") { args ->
            try {
                val query = queryArg(args[0])
                val queryObject = query.toObject()
                val schemaDoc = schemaArg(args[1])
                validated(loadSchema(schemaDoc), query)
                Arr(listOf(Bool.TRUE, queryObject, schemaDoc.toObject()))
            } catch (_: BuiltinException) { Arr(listOf(Bool.FALSE, Obj.EMPTY, Obj.EMPTY)) }
        },
        Builtin.Pure("graphql.parse", Type.function("query" to queryOrSchema, "schema" to queryOrSchema, result = "output" to ArrayType(listOf(Type.objectOf(Type.ANY, Type.ANY), Type.objectOf(Type.ANY, Type.ANY)), null)), description = "Returns AST objects for a given GraphQL query and schema after validating the query against the schema. Returns undefined if errors were encountered during parsing or validation. The query and/or schema can be either GraphQL strings or AST objects from the other GraphQL builtin functions.") { args ->
            val query = queryArg(args[0])
            val schemaDoc = schemaArg(args[1])
            val schema = loadSchema(schemaDoc)
            // OPA makes the AST object before the validation, which changes the nodes.
            val queryObject = query.toObject()
            validated(schema, query)
            Arr(listOf(queryObject, schemaDoc.toObject()))
        },
    )
}
