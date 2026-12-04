package rego4k.examples.divergences

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.examples.divergences.Fragments.policy
import rego4k.values.Bool

/** The fragments of the faults of OPA that rego4k copies. Each test checks the result that the page states. */
class CopiedFaultsTest {
    @Test
    fun `not and with have no effect on a call of rego metadata`() {
        val module = """
            package p

            r if {
                # example divergences-metadata-not-with
                # true, although rego.metadata.rule() always has a value
                not rego.metadata.rule()
                # the with has no effect
                rego.metadata.rule() with rego.metadata.chain as 1
                # example end
            }
        """.trimIndent()
        assertEquals(Bool.TRUE, policy(module).eval("data.p.r"))
    }

    @Test
    fun `a rule with no metadata block has the empty object`() {
        val module = """
            package p

            no_block if {
                # example divergences-metadata-empty
                rego.metadata.rule() == {}
                # example end
            }
        """.trimIndent()
        assertEquals(Bool.TRUE, policy(module).eval("data.p.no_block"))
    }
}
