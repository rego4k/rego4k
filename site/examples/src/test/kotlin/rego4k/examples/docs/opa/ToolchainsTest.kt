package rego4k.examples.docs.opa

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.values.Value

/** The program of the docs page "OPA and rego4k" (`site/content/pages/docs/opa.md`). */
class ToolchainsTest {
    @Test
    fun `the embedded toolchain evaluates the entrypoint of the bundle`() {
        assertTrue(allowedByPolicies(Value.of(mapOf("user" to mapOf("roles" to listOf("admin"))))))
        assertFalse(allowedByPolicies(Value.of(mapOf("method" to "DELETE", "user" to mapOf("roles" to listOf("viewer"))))))
    }
}
