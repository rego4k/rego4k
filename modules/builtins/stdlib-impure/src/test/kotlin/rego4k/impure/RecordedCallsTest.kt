package rego4k.impure

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.builtins.calls.CallRecorder
import rego4k.builtins.calls.CallReplay
import rego4k.builtins.calls.HiddenKeys
import rego4k.builtins.calls.RecordedCall
import rego4k.errors.RegoException
import rego4k.impure.tokens.Tokens
import rego4k.re2.Re2Engine
import rego4k.stdlib.http.HttpSendFilter
import rego4k.stdlib.stdlib
import rego4k.values.Value
import java.net.InetSocketAddress

/**
 * A record of the calls of the impure builtins of the standard library holds no secret with the default filters: no
 * private key, no `Authorization` header, no cookie, and no query of a URL. A replay gives the same results.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RecordedCallsTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val body = """{"allowed": true}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.responseHeaders.add("Set-Cookie", "session=cookie-secret")
            exchange.responseHeaders.add("X-Request-Id", "r-1")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }
    private val url = "http://user:password-secret@127.0.0.1:${server.address.port}/check?token=query-secret#fragment"
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Impure.stdlib)

    @AfterAll
    fun stop() = server.stop(0)

    private fun query(rules: String) = rego.compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\n$rules"))).prepare("data.p.r")

    /** The text of the record of [calls], as a signed decision or a log would hold it. */
    private fun text(calls: List<RecordedCall>) = calls.toString()

    private val send = """r := http.send({"method": "GET", "url": "$url", "headers": {"Authorization": "Bearer header-secret", "X-Request-Id": "q-1"}})"""

    @Test
    fun `a record of http send holds no secret by default, and a replay gives the same result`() {
        val recorder = CallRecorder()
        val live = query("$send.body").result(impureCalls = recorder).expressions
        assertEquals(Value.of(mapOf("allowed" to true)), live.single().single())
        assertTrue(recorder.complete)
        val record = text(recorder.calls)
        for (secret in listOf("header-secret", "Authorization", "cookie-secret", "password-secret", "query-secret", "fragment")) {
            assertFalse(record.contains(secret)) { "$secret in $record" }
        }
        assertTrue(record.contains("/check")) { record }
        assertEquals(live, query("$send.body").result(impureCalls = CallReplay(recorder.calls)).expressions)
    }

    @Test
    fun `a policy cannot read a response header that the record does not hold`() {
        val error = assertThrows(RegoException::class.java) { query("$send.headers[\"set-cookie\"]").result(impureCalls = CallRecorder()) }
        assertEquals(HiddenKeys.UNRECORDED, error.code)
    }

    @Test
    fun `a header that the application allows by name is in the record`() {
        val recorder = CallRecorder(mapOf("http.send" to HttpSendFilter(requestHeaders = setOf("x-request-id"), responseHeaders = setOf("X-Request-Id"))))
        val result = query("$send.headers[\"x-request-id\"]").result(impureCalls = recorder).expressions
        assertEquals(Value.of(listOf("r-1")), result.single().single())
        assertTrue(text(recorder.calls).contains("q-1"))
        assertFalse(text(recorder.calls).contains("header-secret"))
        val all = CallRecorder(mapOf("http.send" to HttpSendFilter(dangerouslyRecordAllHeaders = true)))
        query("$send.headers[\"set-cookie\"]").result(impureCalls = all)
        assertTrue(text(all.calls).contains("cookie-secret") && text(all.calls).contains("header-secret"))
    }

    @Test
    fun `no record holds the key of a signed token`() {
        val sign = """r := io.jwt.encode_sign({"typ": "JWT", "alg": "HS256"}, {"sub": "alice"}, {"kty": "oct", "k": "a2V5LXNlY3JldA"})"""
        val recorder = CallRecorder()
        query(sign).result(impureCalls = recorder)
        assertFalse(recorder.complete)
        assertEquals(emptyList<RecordedCall>(), recorder.calls)
        val tokens = CallRecorder(Tokens.dangerouslyRecordSignedTokens)
        query(sign).result(impureCalls = tokens)
        assertTrue(tokens.complete)
        assertFalse(text(tokens.calls).contains("a2V5LXNlY3JldA")) { text(tokens.calls) }
        assertTrue(text(tokens.calls).contains("alice"))
    }

    @Test
    fun `a record of rand and uuid holds neither the key of the call nor its text`() {
        val recorder = CallRecorder()
        val live = query("""r := [rand.intn("text-secret", 10), uuid.rfc4122("key-secret")]""").result(impureCalls = recorder).expressions
        assertFalse(text(recorder.calls).contains("secret")) { text(recorder.calls) }
        assertEquals(live, query("""r := [rand.intn("text-secret", 10), uuid.rfc4122("key-secret")]""").result(impureCalls = CallReplay(recorder.calls)).expressions)
    }

    @Test
    fun `the URL in a record has no user, no query and no fragment`() {
        assertEquals("https://example.com/a/b", HttpSendFilter.withoutSecrets("https://alice:pw@example.com/a/b?x=1#f"))
        assertEquals("https://example.com", HttpSendFilter.withoutSecrets("https://example.com?x=1"))
        assertEquals("no-scheme/a", HttpSendFilter.withoutSecrets("no-scheme/a?x"))
    }
}
