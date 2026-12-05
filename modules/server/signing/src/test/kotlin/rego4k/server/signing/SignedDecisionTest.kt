package rego4k.server.signing

import org.http4k.core.Filter
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.UNAUTHORIZED
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.bundles.Bundle
import rego4k.bundles.hashing.RevisionHashTreatment
import rego4k.bundles.hashing.hash
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.errors.DecisionException
import rego4k.builtins.contexts.ProvidedValues
import rego4k.builtins.contexts.ZoneData
import rego4k.encodings.JsonReader
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.values.*

/**
 * The server signs a decision for the principal that the authentication filter gives. A verifier with only the
 * certificate of the root authority verifies it.
 */
class SignedDecisionTest {
    private val server = SigningServers.server()
    private val verifier = DecisionVerifier(Trust.Authorities(SigningServers.certificate("root.pem"), SignatureAlgorithm.ES256))

    private fun signed(user: String?, path: String = "authz/allow", body: String = """{"input": {"user": "alice"}}""") =
        Request(POST, "/v1/signed/data/$path").body(body).let { if (user == null) it else it.header("Authorization", "Bearer $user") }

    @Test
    fun `a signed decision names the principal of the caller, and verifies with the certificate of the root`() {
        val response = server(signed("bob"))
        assertEquals(OK, response.status)
        val decision = verifier.verify(response.bodyString())
        assertEquals(Principal(SigningServers.ISSUER, "bob"), decision.principal)
        assertEquals(Query.Entrypoint("authz/allow"), decision.query)
        assertEquals(Bool.TRUE, decision.output)
        assertEquals(SigningServers.timestamp, decision.timestamp)
        assertEquals(Bundle.read(SigningServers.bundle).hash(RevisionHashTreatment.INCLUDED).hex, decision.policy.hex)
        assertEquals(Sha256.of(Obj.of("user" to Str("alice"))), decision.input)
    }

    @Test
    fun `the filter of the application authenticates the request, and the server needs a principal`() {
        assertEquals(UNAUTHORIZED, server(signed(null)).status)
        val noPrincipal = SigningServers.server(authentication = Filter { next -> next })(signed("bob"))
        assertEquals(INTERNAL_SERVER_ERROR, noPrincipal.status)
        assertEquals(
            JsonReader.parse("""{"code": "internal_error", "message": "the authentication filter gave the request no principal"}"""),
            JsonReader.parse(noPrincipal.bodyString()),
        )
    }

    @Test
    fun `a changed principal fails the verification`() {
        val envelope = Envelope.parse(server(signed("bob")).bodyString())
        val changed = String(envelope.payload).replace("\"subject\":\"bob\"", "\"subject\":\"alice\"")
        assertEquals(true, changed != String(envelope.payload))
        val e = assertThrows<DecisionException> { verifier.verify(Envelope(envelope.payloadType, changed.toByteArray(), envelope.signatures).json()) }
        assertEquals("no signature of the envelope verifies: the signature does not verify with the key of the certificate CN=leaf", e.message)
    }

    @Test
    fun `a decision does not verify with an other authority, or with a leaf that expired before the decision`() {
        val other = DecisionVerifier(Trust.Authorities(SigningServers.certificate("other-root.pem"), SignatureAlgorithm.ES256))
        assertThrows<DecisionException> { other.verify(server(signed("bob")).bodyString()) }
        val expired = SigningServers.server(signingKey = SigningServers.signingKey("expired-leaf"))(signed("bob"))
        assertEquals(OK, expired.status)
        val e = assertThrows<DecisionException> { verifier.verify(expired.bodyString()) }
        assertEquals(true, e.message.contains("CN=expired-leaf does not lead to a trusted authority at 2026-12-01T10:00:00Z"), e.message)
    }

    @Test
    fun `the server does not sign an impure decision unless it is configured to`() {
        val refused = server(signed("bob", "authz/loopback"))
        assertEquals(INTERNAL_SERVER_ERROR, refused.status)
        assertEquals(
            "the query called an impure builtin, and a pure signer signs its decision only with a complete record of the calls",
            ((JsonReader.parse(refused.bodyString()) as Obj)["message"] as Str).value,
        )
        val impure = SigningServers.server(dangerouslySignImpureDecisions = true)(signed("bob", "authz/loopback"))
        assertEquals(true, verifier.verify(impure.bodyString()).calledImpureBuiltin)
    }

    @Test
    fun `the server signs a decision that read provided values, and records them`() {
        val decision = verifier.verify(server(signed("bob", "authz/epoch_date")).bodyString())
        assertEquals(false, decision.calledImpureBuiltin)
        assertEquals(ProvidedValues(zoneData = ZoneData.version), decision.provided)
    }

    @Test
    fun `a signed decision needs an input`() {
        val response = server(signed("bob", body = "{}"))
        assertEquals(BAD_REQUEST, response.status)
        assertEquals(
            JsonReader.parse("""{"code": "invalid_parameter", "message": "the request has no input, and a signed decision needs one"}"""),
            JsonReader.parse(response.bodyString()),
        )
    }
}
