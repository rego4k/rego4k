package rego4k.signing.verifier.statements

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.signing.verifier.errors.DecisionException
import rego4k.encodings.JsonWriter
import rego4k.values.*

class StatementTest {
    @Test
    fun `a statement keeps its fields in JSON`() {
        val statement = Statement(listOf(Statement.Subject("input", "ab12")), "https://example.com/p", Obj.of("a" to Num(1)))
        val json = JsonWriter.write(statement.toValue()).toString()
        assertEquals(
            """{"_type":"https://in-toto.io/Statement/v1","predicate":{"a":1},"predicateType":"https://example.com/p","subject":[{"digest":{"sha256":"ab12"},"name":"input"}]}""",
            json,
        )
        val parsed = Statement.parse(json)
        assertEquals(listOf("input" to "ab12"), parsed.subject.map { it.name to it.sha256 })
        assertEquals("https://example.com/p", parsed.predicateType)
        assertEquals(Obj.of("a" to Num(1)), parsed.predicate)
    }

    @Test
    fun `a text that is not an in-toto Statement of version 1 or 0_1 is an error`() {
        val type = """"_type": "https://in-toto.io/Statement/v1""""
        val cases = mapOf(
            "[]" to "the statement is not a JSON object",
            """{"_type": "https://in-toto.io/Statement/v0.2"}""" to "the statement is not an in-toto Statement v1 or v0.1",
            """{$type}""" to "the statement has no array subject",
            """{$type, "subject": [{"digest": {}}]}""" to "a subject of the statement has no string name",
            """{$type, "subject": [{"name": "input", "digest": {"sha512": "ab"}}]}""" to "the subject input has no sha256 digest",
            """{$type, "subject": [], "predicate": {}}""" to "the statement has no string predicateType",
            """{$type, "subject": [], "predicateType": "p"}""" to "the statement has no object predicate",
        )
        for ((text, message) in cases) assertEquals(message, assertThrows<DecisionException> { Statement.parse(text) }.message, text)
    }
}
