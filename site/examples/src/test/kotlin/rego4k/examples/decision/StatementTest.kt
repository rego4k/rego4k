package rego4k.examples.decision

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.encodings.JsonReader
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/** The statement of the page "The format of a signed decision" (`site/content/pages/decision/v3.md`). */
class StatementTest {
    /** The statement that the page shows, without the lines of the example markers. */
    private val page = """
        // example decision-v3-statement
        {
          "_type": "https://in-toto.io/Statement/v1",
          "subject": [{"name": "input", "digest": {"sha256": "5e8f..."}}],
          "predicateType": "https://rego4k.dev/decision/v3",
          "predicate": {
            "entrypoint": "authz/allow",
            "output": true,
            "timestamp": "2026-12-01T10:00:00.123456789Z",
            "provided": {"time": "2026-12-01T10:00:00.123456789Z", "zoneData": "2026e"},
            "input": {"value": {"user": "alice"}},
            "policy": {
              "sha256": "9a1c...",
              "bundle": "billing",
              "source": {
                "sha256": "c3f0...",
                "files": {"authz/policy.rego": "package authz\n\nallow if time.clock([time.now_ns(), \"Europe/London\"])[0] >= 8\n"}
              }
            },
            "data": {"sha256": "4413...", "value": {}},
            "principal": {"issuer": "https://login.example.com", "subject": "billing"},
            "rego4kVersion": "0.1.0-SNAPSHOT",
            "calledImpureBuiltin": false
          }
        }
        // example end
    """.lines().filter { !it.trim().startsWith("//") }.joinToString("\n")

    @Test
    fun `the statement on the page has the fields of a signed decision`() {
        val shown = JsonReader.parse(page) as Obj
        val signed = JsonReader.parse(statement()) as Obj
        assertEquals(fields(shown), fields(signed))
        assertEquals(shown[Str("predicateType")], signed[Str("predicateType")])
        assertEquals((shown[Str("predicate")] as Obj)[Str("output")], (signed[Str("predicate")] as Obj)[Str("output")])
    }

    /** The path of each field of [node], for example `predicate.policy.bundle`. */
    private fun fields(node: Value, path: String = ""): Set<String> = when (node) {
        is Obj -> node.entries.flatMap { (name, value) -> val key = (name as Str).value; setOf("$path$key") + fields(value, "$path$key.") }.toSet()
        is Arr -> node.items.flatMap { fields(it, path) }.toSet()
        else -> emptySet()
    }
}
