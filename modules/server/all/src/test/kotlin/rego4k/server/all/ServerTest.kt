package rego4k.server.all

import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.signing.verifier.bundles.BundleName
import rego4k.server.bundles.HostedBundles
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import java.io.File
import java.nio.file.Path

/** The default server runs all the modules, and its command line turns a module off. */
class ServerTest {
    private val bundle = "../policies/src/test/kotlin/rego4k/server/bundle"
    private val certificates = "../../signing/verifier/src/test/kotlin/rego4k/signing/verifier/certificates"
    private val signing = listOf("--key=$certificates/leaf.key", "--chain=$certificates/leaf.pem", "--algorithm=ES256")
    private val bundles = HostedBundles(Rego(Builtins.stdlib + Builtins.provided + Builtins.impure), { Bundle.read(Path.of(bundle)) })

    private fun statuses(vararg args: String): List<Int> {
        val server = server(Options.parse(args.toList()), bundles)
        return listOf(
            server(Request(POST, "/v1/data/authz/allow").body("""{"input": {"user": "alice"}}""")),
            server(Request(POST, "/v1/signed/data/authz/allow").body("""{"input": {"user": "alice"}}""")),
            server(Request(GET, "/debugger/")),
            server(Request(GET, "/openapi")),
            server(Request(GET, "/shaking/?entrypoint=authz/allow")),
            server(Request(GET, "/v1/shaking?entrypoint=authz/allow")),
        ).map { it.status.code }
    }

    @Test
    fun `the server runs all the modules, unless an option turns a module off`() {
        assertEquals(listOf(OK, OK, OK, OK, OK, OK).map { it.code }, statuses(*signing.toTypedArray(), bundle, "8181"))
        assertEquals(listOf(OK, NOT_FOUND, OK, OK, OK, OK).map { it.code }, statuses("--without=signing", bundle, "8181"))
        assertEquals(listOf(NOT_FOUND, OK, NOT_FOUND, OK, OK, OK).map { it.code }, statuses("--without=policies", "--without=debugger", *signing.toTypedArray(), bundle, "8181"))
        assertEquals(listOf(OK, OK, OK, NOT_FOUND, OK, OK).map { it.code }, statuses("--without=docs", *signing.toTypedArray(), bundle, "8181"))
        assertEquals(listOf(OK, OK, OK, OK, NOT_FOUND, NOT_FOUND).map { it.code }, statuses("--without=shaking", *signing.toTypedArray(), bundle, "8181"))
    }

    @Test
    fun `the command line has the bundles, the port and the files of the signing key`() {
        val options = Options.parse(signing + listOf(bundle, "8181", "billing=/srv/billing.tar.gz"))
        assertEquals(File(bundle), options.bundle)
        assertEquals(8181, options.port)
        assertEquals(mapOf(BundleName("billing") to File("/srv/billing.tar.gz")), options.bundles)
        assertEquals("ES256", options.signing?.algorithm)
    }

    @Test
    fun `a command line that is not valid gives an error`() {
        for (args in listOf(
            listOf(bundle, "8181"),
            listOf("--without=signing", bundle),
            listOf("--without=logs", bundle, "8181"),
            listOf("--key=k", "--without=signing", bundle, "8181"),
            listOf("--without", bundle, "8181"),
            listOf("--port=1", "--without=signing", bundle, "8181"),
            listOf("--without=signing", bundle, "8181", "billing"),
        )) {
            assertThrows<IllegalArgumentException>(args.toString()) { Options.parse(args) }
        }
    }
}
