package rego4k.server.contracts

import org.http4k.client.OkHttp
import org.http4k.core.HttpHandler
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import rego4k.bundles.Bundle
import rego4k.server.TestServers
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Path

/**
 * OPA's contract, against `opa run --server` with the bundle of the tests, through an OkHttp client. The bundle is a
 * `.tar.gz` file with the name `default`, so OPA names the bundle `default`, as rego4k names its default bundle. The
 * test needs the opa binary 1.23.0 in `OPA_BIN`. Without it, the test does not run.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OpaContractTest : OpaContract() {
    private var opa: Process? = null
    override lateinit var server: HttpHandler

    @BeforeAll
    fun startOpa(@TempDir dir: Path) {
        val binary = System.getenv("OPA_BIN")
        assumeTrue(binary != null, "OPA_BIN names no opa binary")
        val bundle = dir.resolve("default")
        bundle.toFile().outputStream().use { Bundle.read(TestServers.bundle).write(it) }
        val port = ServerSocket(0).use { it.localPort }
        // OPA names a bundle by the path of its file, so the path is the name: default.
        opa = ProcessBuilder(binary, "run", "--server", "--addr", "127.0.0.1:$port", "-b", "default").directory(dir.toFile())
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        val client = OkHttp()
        server = { request -> client(request.uri(request.uri.scheme("http").authority("127.0.0.1:$port"))) }
        while (runCatching { Socket("127.0.0.1", port).close() }.isFailure) Thread.sleep(50)
    }

    @AfterAll
    fun stopOpa() {
        opa?.destroy()
    }
}
