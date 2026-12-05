package rego4k.httpsend

import org.http4k.core.Method.GET
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.routing.bind
import org.http4k.routing.routes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.builtins.calls.CallRecorder
import rego4k.builtins.calls.CallReplay
import rego4k.builtins.calls.HiddenKeys
import rego4k.errors.RegoException
import rego4k.re2.Re2Engine
import rego4k.stdlib.stdlib
import rego4k.values.Value

/** The `http.send` of http4k has the same record as the `http.send` of `java.net.http`: no secret with the default filter. */
class HttpSendRecordTest {
    private val app = routes(
        "/check" bind GET to { request ->
            Response(OK).header("Content-Type", "application/json").header("Set-Cookie", "session=cookie-secret")
                .body("""{"allowed": ${request.header("Authorization") == "Bearer header-secret"}}""")
        },
    )
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.httpSend(app))
    private val send = """http.send({"method": "GET", "url": "http://user:password-secret@example.com/check?token=query-secret", "headers": {"Authorization": "Bearer header-secret"}})"""

    private fun query(rules: String) = rego.compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\n$rules"))).prepare("data.p.r")

    @Test
    fun `a record holds no secret, and a replay gives the same result`() {
        val recorder = CallRecorder()
        val live = query("r := $send.body").result(impureCalls = recorder).expressions
        assertEquals(Value.of(mapOf("allowed" to true)), live.single().single())
        for (secret in listOf("header-secret", "Authorization", "cookie-secret", "password-secret", "query-secret")) {
            assertFalse(recorder.calls.toString().contains(secret)) { "$secret in ${recorder.calls}" }
        }
        assertEquals(live, query("r := $send.body").result(impureCalls = CallReplay(recorder.calls)).expressions)
    }

    @Test
    fun `a policy cannot read a response header that the record does not hold`() {
        val error = assertThrows(RegoException::class.java) { query("r := $send.headers[\"set-cookie\"]").result(impureCalls = CallRecorder()) }
        assertEquals(HiddenKeys.UNRECORDED, error.code)
    }
}
