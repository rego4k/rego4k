package rego4k.server.signing

import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.OK
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.bundles.Bundle
import rego4k.encodings.JsonReader
import rego4k.server.bundles.HostedBundles
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.signer.policies.policySource
import rego4k.signing.signer.reproduce
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.inclusions.Inclusion
import rego4k.values.*

/**
 * The server includes the values that its [Inclusions] allow, and a request selects them with the query parameter
 * `include`. A request for a value that the server does not allow gets 400.
 */
class IncludedValuesTest {
    private val verifier = DecisionVerifier(Trust.Authorities(SigningServers.certificate("root.pem"), SignatureAlgorithm.ES256))
    private val bundles = SigningServers.bundles()

    private fun server(inclusions: Inclusions) = SigningServers.server(bundles, inclusions = inclusions)

    private fun signed(query: String = "") =
        Request(POST, "/v1/signed/data/authz/allow$query").body("""{"input": {"user": "alice"}}""").header("Authorization", "Bearer bob")

    private fun message(body: String) = ((JsonReader.parse(body) as Obj)["message"] as Str).value

    @Test
    fun `by default the server includes no values, and refuses a request for one`() {
        val server = SigningServers.server(bundles)
        assertEquals(emptySet<Inclusion>(), verifier.verify(server(signed()).bodyString()).included.items)
        assertEquals(emptySet<Inclusion>(), verifier.verify(server(signed("?include=")).bodyString()).included.items)
        val refused = server(signed("?include=input"))
        assertEquals(BAD_REQUEST, refused.status)
        assertEquals(
            JsonReader.parse("""{"code": "invalid_parameter", "message": "include: the server does not include input in a signed decision. It includes no values"}"""),
            JsonReader.parse(refused.bodyString()),
        )
    }

    @Test
    fun `a request selects the values within what the server allows, and gets the default values with no parameter`() {
        val server = server(Inclusions(allowInputInAttestations = true, dangerouslyAllowPolicyInAttestations = true, default = setOf(Inclusion.INPUT)))
        assertEquals(setOf(Inclusion.INPUT), verifier.verify(server(signed()).bodyString()).included.items)
        assertEquals(setOf(Inclusion.INPUT, Inclusion.POLICY), verifier.verify(server(signed("?include=input,policy")).bodyString()).included.items)
        assertEquals(setOf(Inclusion.POLICY), verifier.verify(server(signed("?include=policy")).bodyString()).included.items)
        assertEquals(emptySet<Inclusion>(), verifier.verify(server(signed("?include=")).bodyString()).included.items)
        val decision = verifier.verify(server(signed("?include=input,policy")).bodyString())
        assertEquals(Obj.of("user" to Str("alice")), decision.included.input)
        assertEquals(Bundle.read(SigningServers.bundle).policySource(), decision.included.policySource)
        val data = server(signed("?include=input,data"))
        assertEquals(BAD_REQUEST, data.status)
        assertEquals("include: the server does not include data in a signed decision. It allows only input and policy", message(data.bodyString()))
        val unknown = server(signed("?include=input,secrets"))
        assertEquals(BAD_REQUEST, unknown.status)
        assertEquals("include: 'secrets' is not an item of a decision. The items are input, data, policy, calls", message(unknown.bodyString()))
    }

    @Test
    fun `the data is included only with dangerouslyAllowDataInAttestations, and then a decision reproduces itself`() {
        val server = server(Inclusions(allowInputInAttestations = true, dangerouslyAllowPolicyInAttestations = true, dangerouslyAllowDataInAttestations = true))
        val response = server(signed("?include=input,data,policy"))
        assertEquals(OK, response.status)
        val decision = verifier.verify(response.bodyString())
        assertEquals(bundles.policy(HostedBundles.DEFAULT)!!.data, decision.included.data)
        decision.reproduce(null, bundles.rego, null, null)
    }

    @Test
    fun `a default value that the server does not allow is an error of the configuration`() {
        val e = assertThrows<IllegalArgumentException> { Inclusions(allowInputInAttestations = true, default = setOf(Inclusion.INPUT, Inclusion.DATA)) }
        assertEquals(
            "the server does not allow data, so a decision cannot include it by default. " +
                "The options are allowInputInAttestations, dangerouslyAllowPolicyInAttestations, dangerouslyAllowDataInAttestations and dangerouslyAllowCallsInAttestations",
            e.message,
        )
    }
}
