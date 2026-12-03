package rego4k.examples.signeddecisions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.signing.verifier.Principal
import rego4k.values.Bool

/** The program of the page "Signed decisions" (`site/content/pages/signed-decisions.md`). */
class SignedDecisionsTest {
    @Test
    fun `a decision is signed, verified and reproduced`() {
        val decision = signAndVerify()
        assertEquals(Bool.TRUE, decision.output)
        assertEquals(Principal("https://login.example.com", "billing"), decision.principal)
    }
}
