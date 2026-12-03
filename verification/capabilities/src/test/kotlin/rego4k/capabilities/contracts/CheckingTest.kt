package rego4k.capabilities.contracts

import org.junit.jupiter.api.TestFactory
import rego4k.capabilities.Case
import rego4k.capabilities.Engines
import rego4k.capabilities.Outcome.Result
import rego4k.capabilities.TestBundles.authz
import rego4k.capabilities.TestBundles.bundle
import rego4k.capabilities.TestBundles.unsafe
import rego4k.capabilities.contract
import rego4k.opa.capabilities.Checking

/** The contract of [Checking]: `opa check -b .`. Each error is `file:row: code: message`. */
class CheckingTest {
    private fun errors(checking: Checking, bundle: rego4k.bundles.Bundle) =
        checking.check(bundle).map { "${it.location?.position}: ${it.code}: ${it.message}" }

    private val cases = listOf(
        Case<Checking>("a policy with no errors", Result(emptyList<String>())) { errors(it, authz) },
        Case("an unsafe var", Result(listOf("bad/policy.rego:3: rego_unsafe_var_error: var y is unsafe"))) { errors(it, unsafe) },
        Case("an undefined function stops the compile before the safety check", Result(listOf("a.rego:5: rego_type_error: undefined function nothing"))) {
            errors(it, bundle("a.rego" to "package a\n\nx := y\n\nz := nothing(1)\n"))
        },
        Case("a parse error", Result(listOf("a.rego:4: rego_parse_error: unexpected eof token", "a.rego:4: rego_parse_error: unexpected eof token: expected rule value term (e.g., x := <VALUE> { ... })"))) {
            errors(it, bundle("a.rego" to "package a\n\nx := \n"))
        },
    )

    @TestFactory
    fun `each engine checks as OPA does`() = contract(Engines.checking, cases)
}
