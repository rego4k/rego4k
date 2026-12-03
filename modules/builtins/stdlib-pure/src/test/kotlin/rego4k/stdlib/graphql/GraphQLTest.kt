package rego4k.stdlib.graphql

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.builtins.BuiltinException
import rego4k.stdlib.graphql.ast.Source
import rego4k.stdlib.graphql.parser.parseSchema

/** The tests of [GraphQL.loadSchema]. */
class GraphQLTest {
    private fun schemaDocument(text: String) = parseSchema(Source("", text, false))

    @Test
    fun `loadSchema adds the prelude and finds the root types`() {
        val schema = GraphQL.loadSchema(schemaDocument("type Query { a: Int }"))
        assertEquals("Query", schema.query?.name)
        assertEquals(true, "String" in schema.types)
    }

    @Test
    fun `loadSchema gives the error of OPA for a schema that is not valid`() {
        val e = assertThrows<BuiltinException> { GraphQL.loadSchema(schemaDocument("type Query { a: Unknown }")) }
        assertEquals(true, e.message!!.startsWith("Error in gqlparser SchemaDocument to Schema conversion: "))
    }
}
