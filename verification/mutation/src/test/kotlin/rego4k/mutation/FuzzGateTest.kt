package rego4k.mutation

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import rego4k.fuzz.Fuzzer
import rego4k.fuzz.Tools
import rego4k.fuzz.rounds.Gate
import rego4k.fuzz.targets
import rego4k.fuzz.targets.Target
import java.io.File

/**
 * The fuzz gate (`./gradlew fuzzGate`) as a JUnit test for each target, so that PIT can run it against a mutant. PIT runs only
 * the targets that cover the mutant, the fastest first. The `mutation` plugin gives the paths as system properties. The
 * property `fuzz.targets` can select some targets.
 */
class FuzzGateTest {
    @ParameterizedTest
    @MethodSource("targets")
    fun `a target has only the known differences`(target: String) {
        assertTrue(Fuzzer(TARGETS.filter { it.name == target }, workers = 2).gate(Gate(File(path("gate"))), update = false, complete = false))
    }

    companion object {
        private fun path(name: String) = System.getProperty("fuzz.$name") ?: error("the system property fuzz.$name is not set")

        private val TARGETS: List<Target<*>> by lazy {
            val selected = System.getProperty("fuzz.targets")?.let(::Regex)
            targets(Tools(File(path("opa")), File(System.getProperty("opa.tests.dir")), slow = false)).filter { it.gateCount > 0 && selected?.containsMatchIn(it.name) ?: true }
        }

        @JvmStatic
        fun targets(): List<String> = TARGETS.map { it.name }
    }
}
