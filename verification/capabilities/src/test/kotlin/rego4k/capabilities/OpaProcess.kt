package rego4k.capabilities

import org.http4k.client.OkHttp
import org.http4k.core.HttpHandler
import org.http4k.core.Uri
import org.http4k.core.then
import org.http4k.filter.ClientFilters
import java.net.ServerSocket
import java.net.Socket

/** The `opa run --server` process of the tests. */
object OpaProcess {
    /**
     * Starts `opa run --server` with the [binary] on a free port, and gives an OkHttp client with the base URL of the
     * server. The server stops when the JVM stops.
     */
    fun server(binary: String): HttpHandler {
        val port = ServerSocket(0).use { it.localPort }
        val process = ProcessBuilder(binary, "run", "--server", "--addr", "127.0.0.1:$port", "--log-level", "error", "--disable-telemetry")
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        Runtime.getRuntime().addShutdownHook(Thread { process.destroy() })
        while (runCatching { Socket("127.0.0.1", port).close() }.isFailure) {
            check(process.isAlive) { "opa exited with code ${process.exitValue()}" }
            Thread.sleep(20)
        }
        return ClientFilters.SetBaseUriFrom(Uri.of("http://127.0.0.1:$port")).then(OkHttp())
    }
}
