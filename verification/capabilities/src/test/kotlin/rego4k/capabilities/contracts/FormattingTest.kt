package rego4k.capabilities.contracts

import org.junit.jupiter.api.TestFactory
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.capabilities.Case
import rego4k.capabilities.Engines
import rego4k.capabilities.Outcome.Errors
import rego4k.capabilities.Outcome.Result
import rego4k.capabilities.contract
import rego4k.opa.capabilities.Formatting

/** The contract of [Formatting]: `opa fmt`. OPA writes the errors of `opa fmt` as text, with no column. */
class FormattingTest {
    private val cases = listOf(
        Case<Formatting>("a module", Result("package a\n\nx := 1\n\n# c\ny if x == 1\n")) {
            it.format(RegoFileName("a/f.rego"), RegoFile("package a\nx:=1\n# c\ny if {x==1}\n"))
        },
        Case("a formatted module does not change", Result("package a\n\nx := 1\n")) { it.format(RegoFileName("f.rego"), RegoFile("package a\n\nx := 1\n")) },
        Case("a parse error", Errors("g.rego:3: rego_parse_error: unexpected eof token", "g.rego:3: rego_parse_error: unexpected eof token: expected rule value term (e.g., x := <VALUE> { ... })")) {
            it.format(RegoFileName("g.rego"), RegoFile("package a\nx := \n"))
        },
    )

    @TestFactory
    fun `each engine formats as OPA does`() = contract(Engines.formatting, cases)
}
