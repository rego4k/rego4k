package rego4k.mutation

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.fuzz.fuzz

/**
 * The fuzz gate (`./gradlew fuzzGate`) as a JUnit test, so that PIT can run it against a mutant.
 * The `mutation` plugin gives the paths as system properties. The test takes about 30 s, so PIT runs it last.
 */
class FuzzGateTest {
    @Test
    fun `rego4k has only the known differences from OPA`() {
        fun path(name: String) = System.getProperty("fuzz.$name") ?: error("the system property fuzz.$name is not set")
        assertTrue(fuzz(arrayOf(path("opa"), System.getProperty("opa.tests.dir"), path("out"), "--gate=${path("gate")}", "--workers=2")))
    }
}
