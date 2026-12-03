package rego4k.capabilities

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicContainer.dynamicContainer
import org.junit.jupiter.api.DynamicTest.dynamicTest
import rego4k.opa.OpaException

/**
 * What a call of a capability gives: a [Result], or the [Errors] of an [OpaException]. Two outcomes are equal if
 * the engines agree.
 */
sealed interface Outcome {
    data class Result(val value: Any?) : Outcome

    /** The errors of Rego, each as `file:row: code: message` (see `RegoException.position`). */
    data class Errors(val errors: List<String>) : Outcome {
        constructor(vararg errors: String) : this(errors.toList())
    }

    companion object {
        /** The outcome of [call]. */
        fun of(call: () -> Any?): Outcome = try {
            Result(call())
        } catch (e: OpaException) {
            Errors(e.errors.map { "${it.location?.position}: ${it.code}: ${it.message}" })
        }
    }
}

/**
 * A fact about OPA 1.23.0: the [expected] outcome of [call] on an engine with the capability [C]. The command line of
 * OPA is the reference, so each case holds for `Opa.cli()`. [differences] names each engine that gives another outcome,
 * with the reason. The test of such an engine checks that the outcome is still different, so that a fix shows.
 */
class Case<C>(val name: String, val expected: Outcome, val differences: Map<String, String> = emptyMap(), val call: (C) -> Any?)

/** An engine with the capability [C], with its [name] in the tests. The engine starts at its first use. */
class Engine<out C>(val name: String, start: () -> C) {
    val capability: C by lazy(start)
}

/** A container of tests for each of the [engines], with a test for each of the [cases]. */
fun <C> contract(engines: List<Engine<C>>, cases: List<Case<C>>): List<DynamicContainer> = engines.map { engine ->
    dynamicContainer(engine.name, cases.map { case ->
        dynamicTest(case.name) {
            val actual = Outcome.of { case.call(engine.capability) }
            val reason = case.differences[engine.name]
            if (reason == null) assertEquals(case.expected, actual)
            else assertNotEquals(case.expected, actual, "a known difference is gone: $reason")
        }
    })
}
