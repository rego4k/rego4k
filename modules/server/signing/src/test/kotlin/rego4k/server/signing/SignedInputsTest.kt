package rego4k.server.signing

import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.OK
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.server.signing.inputs.SignedInputs
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.signer.InputSigner
import rego4k.signing.signer.SigningKey
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.Trust
import rego4k.values.*
import java.time.Duration
import java.time.InstantSource

/**
 * An upstream signs the input of a request. The server verifies the signed input, and the signed decision holds it.
 * Then a verifier that trusts the server and the upstream checks the whole chain.
 */
class SignedInputsTest {
    private val alice = Obj.of("user" to Str("alice"))
    private val upstream = InputSigner(SigningServers.upstreamKey, InstantSource.fixed(SigningServers.timestamp))
    private val server = SigningServers.server(signedInputs = SignedInputs(SigningServers.upstreams))
    private val verifier = DecisionVerifier(Trust.Authorities(SigningServers.certificate("root.pem"), SignatureAlgorithm.ES256), SigningServers.upstreams)

    /** A request for the signed decision at [path], with [input] and the [signedInput], from the user `bob`. */
    private fun request(signedInput: String?, input: Value = alice, path: String = "authz/allow"): Request {
        val body = Obj.of("input" to input, *listOfNotNull(signedInput?.let { "signedInput" to JsonReader.parse(it) }).toTypedArray())
        return Request(POST, "/v1/signed/data/$path").header("Authorization", "Bearer bob").body(JsonWriter.write(body).toString())
    }

    private fun signed(input: Value = alice, path: String = "authz/allow") = upstream.sign(Query.Entrypoint(path), input)

    /** Checks that [response] is a refusal with the status 400 and the [message]. */
    private fun assertRefused(message: String, response: Response) {
        assertEquals(BAD_REQUEST, response.status, response.bodyString())
        assertEquals(JsonReader.parse("""{"code": "invalid_parameter", "message": ${JsonWriter.write(Str(message))}}"""), JsonReader.parse(response.bodyString()))
    }

    @Test
    fun `the decision holds the signed input, and a verifier checks the whole chain`() {
        val response = server(request(signed()))
        assertEquals(OK, response.status, response.bodyString())
        val decision = verifier.verify(response.bodyString())
        assertEquals(Bool.TRUE, decision.output)
        assertEquals(Principal(SigningServers.ISSUER, "bob"), decision.principal)
        val input = decision.signedInput!!
        assertEquals("billing", input.signer.keyId)
        assertEquals(Sha256.of(alice), input.claim.input)
        assertEquals(SigningServers.timestamp, input.claim.timestamp)
    }

    @Test
    fun `a server that requires a signed input refuses a request with none`() {
        assertRefused("the signed input is not valid: the request has no signedInput, and the server requires one", server(request(null)))
    }

    @Test
    fun `a signed input that comes again is a replay`() {
        val envelope = signed()
        assertEquals(OK, server(request(envelope)).status)
        val id = verifier.verify(server(request(signed())).bodyString()).signedInput!!.claim.id
        assertEquals(36, id.length, id)
        val replay = server(request(envelope))
        assertEquals(BAD_REQUEST, replay.status)
        val message = ((JsonReader.parse(replay.bodyString()) as Obj)["message"] as Str).value
        assertEquals(true, message.startsWith("the signed input is not valid: the server accepted a signed input with the id "), message)
    }

    @Test
    fun `a signed input for an other input or an other path is refused`() {
        val bob = Obj.of("user" to Str("bob"))
        assertRefused(
            "the signed input is not valid: the SHA-256 of the input is ${Sha256.of(bob)}, but the signed input is for the input ${Sha256.of(alice)}",
            server(request(signed(), input = bob)),
        )
        assertRefused(
            "the signed input is not valid: the signed input is for the entrypoint 'authz/allow', not for the entrypoint 'authz/epoch_date'",
            server(request(signed(), path = "authz/epoch_date")),
        )
    }

    @Test
    fun `a signed input with a wrong key, or a tampered signed input, is refused`() {
        val other = InputSigner(SigningKey("billing", Key(SigningServers.certificate("leaf.key"), SignatureAlgorithm.ES256), null), InstantSource.fixed(SigningServers.timestamp))
        assertRefused(
            "the signed input is not valid: no signature of the envelope verifies: the signature does not verify with the key billing",
            server(request(other.sign(Query.Entrypoint("authz/allow"), alice))),
        )
        val unknown = InputSigner(SigningKey("payroll", SigningServers.upstreamKey.key, null), InstantSource.fixed(SigningServers.timestamp))
        assertRefused(
            "the signed input is not valid: no signature of the envelope verifies: the verifier has no key with the key ID payroll",
            server(request(unknown.sign(Query.Entrypoint("authz/allow"), alice))),
        )
        val envelope = JsonReader.parse(signed()) as Obj
        val tampered = envelope.with(Str("payload"), Str(java.util.Base64.getEncoder().encodeToString("{}".toByteArray())))
        assertRefused(
            "the signed input is not valid: the statement is not an in-toto Statement v1 or v0.1",
            server(request(JsonWriter.write(tampered).toString())),
        )
        assertRefused("the signed input is not valid: the envelope is not a JSON object", server(request("[]")))
    }

    @Test
    fun `a signed input outside the window of time is refused`() {
        val early = InputSigner(SigningServers.upstreamKey, InstantSource.fixed(SigningServers.timestamp - Duration.ofMinutes(6)))
        assertRefused(
            "the signed input is not valid: it expired: the upstream signed it at 2026-12-01T09:54:00Z, and the server accepts it until 2026-12-01T09:59:00Z",
            server(request(early.sign(Query.Entrypoint("authz/allow"), alice))),
        )
        val late = InputSigner(SigningServers.upstreamKey, InstantSource.fixed(SigningServers.timestamp + Duration.ofMinutes(6)))
        assertRefused(
            "the signed input is not valid: the upstream signed it at 2026-12-01T10:06:00Z, after the time of the server, 2026-12-01T10:00:00Z",
            server(request(late.sign(Query.Entrypoint("authz/allow"), alice))),
        )
        val near = InputSigner(SigningServers.upstreamKey, InstantSource.fixed(SigningServers.timestamp - Duration.ofMinutes(4)))
        assertEquals(OK, server(request(near.sign(Query.Entrypoint("authz/allow"), alice))).status)
    }

    @Test
    fun `a server with an optional signed input signs a request with none, and a server with no upstreams ignores it`() {
        val optional = SigningServers.server(signedInputs = SignedInputs(SigningServers.upstreams, required = false))
        assertNull(verifier.verify(optional(request(null)).bodyString()).signedInput)
        assertEquals("billing", verifier.verify(optional(request(signed())).bodyString()).signedInput?.signer?.keyId)
        val ignoring = SigningServers.server()
        assertNull(verifier.verify(ignoring(request("[]")).bodyString()).signedInput)
    }
}
