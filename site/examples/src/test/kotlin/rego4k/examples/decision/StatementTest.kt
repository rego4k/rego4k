package rego4k.examples.decision

import com.fasterxml.jackson.databind.JsonNode
import org.http4k.format.Jackson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** The statement of the page "The format of a signed decision" (`site/content/pages/decision/v1.md`). */
class StatementTest {
    /** The statement that the page shows, without the lines of the example markers. */
    private val page = """
        // example decision-v1-statement
        {
          "_type": "https://in-toto.io/Statement/v1",
          "subject": [{"name": "input", "digest": {"sha256": "5e8f..."}}],
          "predicateType": "https://rego4k.dev/decision/v1",
          "predicate": {
            "entrypoint": "authz/allow",
            "output": true,
            "timestamp": "2026-12-01T10:00:00.123456789Z",
            "provided": {"time": "2026-12-01T10:00:00.123456789Z", "zoneData": "2026e"},
            "policy": {"sha256": "9a1c...", "bundle": "billing"},
            "data": {"sha256": "4413..."},
            "principal": {"issuer": "https://login.example.com", "subject": "billing"},
            "rego4kVersion": "0.1.0-SNAPSHOT",
            "calledImpureBuiltin": false
          }
        }
        // example end
    """.lines().filter { !it.trim().startsWith("//") }.joinToString("\n")

    @Test
    fun `the statement on the page has the fields of a signed decision`() {
        val shown = Jackson.parse(page)
        val signed = Jackson.parse(statement())
        assertEquals(fields(shown), fields(signed))
        assertEquals(shown["predicateType"], signed["predicateType"])
        assertEquals(shown["predicate"]["output"], signed["predicate"]["output"])
    }

    /** The path of each field of [node], for example `predicate.policy.bundle`. */
    private fun fields(node: JsonNode, path: String = ""): Set<String> = when {
        node.isObject -> node.properties().flatMap { (name, value) -> setOf("$path$name") + fields(value, "$path$name.") }.toSet()
        node.isArray -> node.flatMap { fields(it, path) }.toSet()
        else -> emptySet()
    }
}
