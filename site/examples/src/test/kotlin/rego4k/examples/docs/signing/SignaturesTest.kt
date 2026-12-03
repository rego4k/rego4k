package rego4k.examples.docs.signing

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.values.Bool
import rego4k.values.Value
import java.time.Instant
import java.time.InstantSource

/** The programs of the docs page "Signed decisions and inputs" (`site/content/pages/docs/signing.md`). */
class SignaturesTest {
    /** The test certificates are valid from 2026 to 2036. */
    private val clock = InstantSource.fixed(Instant.parse("2026-12-01T10:00:00Z"))
    private val input = Value.of(mapOf("method" to "GET", "user" to mapOf("roles" to listOf("viewer"))))

    @Test
    fun `an auditor verifies and reproduces a signed decision`() {
        val signed = signedDecision(input, clock)
        assertEquals(Bool.TRUE, signed.decision.output)
        val decision = verifiedDecision(signed.envelope, input, clock)
        assertEquals(Bool.TRUE, decision.output)
        assertEquals(Principal("https://login.example.com", "billing"), decision.principal)
        assertEquals(Query.Entrypoint("authz/allow"), decision.query)
    }

    @Test
    fun `the server verifies the input that the upstream signed`() {
        val (body, verified) = signedInput(input, clock)
        assertEquals(input, body["input"])
        assertEquals("billing-2026", verified.signer.keyId)
        assertEquals(Query.Entrypoint("authz/allow"), verified.claim.entrypoint)
    }
}
