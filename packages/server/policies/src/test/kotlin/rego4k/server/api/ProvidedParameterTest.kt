package rego4k.server.api

import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.builtins.contexts.ProvidedValues
import rego4k.builtins.contexts.ZoneData
import rego4k.decisions.DecisionVerifier
import rego4k.decisions.Trust
import rego4k.decisions.encodings.ProvidedJson
import rego4k.encodings.JsonReader
import rego4k.server.TestServers
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.values.*

/**
 * With the query parameter `provided=true`, a response of the Data API or the Query API also has the provided values
 * that the query read, in the form of a signed decision. With no parameter, the response is OPA's (see `DataApiOpaTest`).
 */
class ProvidedParameterTest {
    private val server = TestServers.server()

    private fun post(uri: String, body: String) = server(Request(POST, uri).body(body).header("Authorization", "Bearer alice"))

    private fun json(uri: String, body: String = """{"input": {"user": "alice"}}""") = JsonReader.parse(post(uri, body).bodyString())

    @Test
    fun `the Data API gives the provided values that the query read`() {
        val zoneData = ProvidedJson.write(ProvidedValues(zoneData = ZoneData.version))
        for (prefix in listOf("", "/bundles/default")) {
            val epoch = json("$prefix/v1/data/authz/epoch_date?provided=true") as Obj
            assertEquals(zoneData, epoch["provided"])
            assertEquals(JsonReader.parse("""{"result": true, "provided": {}}"""), json("$prefix/v1/data/authz/allow?provided=true"))
            assertEquals(JsonReader.parse("""{"provided": {}}"""), json("$prefix/v1/data/authz/missing?provided=true"))
        }
    }

    @Test
    fun `the Query API gives the time, the zone data, the local zone and the runtime that the query read`() {
        val body = """{"query": "t := time.now_ns(); c := time.clock([t, \"Local\"]); r := opa.runtime()"}"""
        val response = json("/v1/query?provided=true", body) as Obj
        assertEquals(ProvidedJson.write(ProvidedValues(TestServers.timestamp, ZoneData.version, server.rego.localZone, server.rego.runtime)), response["provided"])
        assertEquals(JsonReader.parse("""{"provided": {}}"""), json("/v1/query?provided=true", """{"query": "false"}"""))
    }

    @Test
    fun `the parameter is a boolean as OPA reads one, and each other value gives OPA's response`() {
        for (query in listOf("provided", "provided=true", "provided=TRUE", "provided=false&provided=true")) {
            assertEquals(true, "provided" in (json("/v1/data/authz/allow?$query") as Obj).keys.map { (it as Str).value }, query)
        }
        for (query in listOf("provided=false", "provided=yes", "provided=1", "provided=&provided=")) {
            assertEquals(JsonReader.parse("""{"result": true}"""), json("/v1/data/authz/allow?$query"), query)
        }
    }

    @Test
    fun `the plain API gives the provided values of the signed decision`() {
        val verifier = DecisionVerifier(Trust.Authorities(TestServers.certificate("root.pem"), SignatureAlgorithm.ES256))
        val signed = verifier.verify(post("/v1/signed/data/authz/epoch_date", """{"input": {"user": "alice"}}""").bodyString())
        assertEquals(ProvidedJson.write(signed.provided), (json("/v1/data/authz/epoch_date?provided=true") as Obj)["provided"])
    }
}
