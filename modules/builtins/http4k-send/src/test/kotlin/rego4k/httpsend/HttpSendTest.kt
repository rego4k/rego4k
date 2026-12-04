package rego4k.httpsend

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.errors.RegoException
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import rego4k.re2.Re2Engine

/** rego4k gives OPA's results for the cases of `http-send.yaml`, with the [testApp] in memory. */
class HttpSendTest {
    @TestFactory
    fun `the cases give OPA's results`() = HttpSendCase.all.map { case ->
        DynamicTest.dynamicTest(case.note) { assertEquals(case.wanted, outcome(case)) }
    }

    private fun outcome(case: HttpSendCase): HttpSendOutcome {
        val policy = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.yaml + Builtins.httpSend(testApp()))
            .compile(case.modules?.let { mapOf(RegoFileName("p.rego") to RegoFile(case.fill(it, HOST, OTHER))) } ?: emptyMap())
        val outcome = try {
            HttpSendOutcome(policy.query(case.fill(case.query, HOST, OTHER), strictBuiltinErrors = true).single().getValue("x"), null)
        } catch (e: RegoException) {
            HttpSendOutcome(null, "${e.code}: ${e.message}")
        }
        return outcome.unfilled(HOST, OTHER)
    }

    private companion object {
        const val HOST = "127.0.0.1:8181"
        const val OTHER = "localhost:8181"
    }
}
