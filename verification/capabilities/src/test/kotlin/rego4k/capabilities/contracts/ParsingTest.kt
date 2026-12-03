package rego4k.capabilities.contracts

import org.junit.jupiter.api.TestFactory
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.capabilities.Case
import rego4k.capabilities.Engines
import rego4k.capabilities.Outcome.Errors
import rego4k.capabilities.Outcome.Result
import rego4k.capabilities.contract
import rego4k.encodings.JsonReader
import rego4k.opa.capabilities.Parsing

/** The contract of [Parsing]: `opa parse --format json`. */
class ParsingTest {
    private val ast = """
        {"package": {"path": [{"type": "var", "value": "data"}, {"type": "string", "value": "a"}]},
         "rules": [{"head": {"name": "x", "ref": [{"type": "var", "value": "x"}], "value": {"type": "number", "value": 1}, "assign": true},
                    "body": [{"index": 0, "generated": true, "terms": {"type": "boolean", "value": true}}]}],
         "comments": [{"Text": "IGM=", "Location": {"file": "m.rego", "row": 3, "col": 1}}]}
    """

    private val cases = listOf(
        Case<Parsing>("a module with a comment", Result(JsonReader.parse(ast))) { it.parse(RegoFileName("m.rego"), RegoFile("package a\n\n# c\nx := 1\n")) },
        Case("a parse error", Errors("g.rego:3: rego_parse_error: unexpected eof token", "g.rego:3: rego_parse_error: unexpected eof token: expected rule value term (e.g., x := <VALUE> { ... })")) {
            it.parse(RegoFileName("g.rego"), RegoFile("package a\nx := \n"))
        },
    )

    @TestFactory
    fun `each engine parses as OPA does`() = contract(Engines.parsing, cases)
}
