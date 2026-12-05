package rego4k.fuzz.rest

import rego4k.bundles.Bundle
import java.io.File
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** The status and the body of a response of either engine. */
class RestResponse(val status: Int, val body: String)

/**
 * One `opa run --server -b default` process for the REST target. It hosts the [bundle] of the target, so the shared API
 * has the same documents in both engines. The bundle owns all the paths, so OPA rejects a write to `/v1/data` or
 * `/v1/policies`, and the state does not change between the requests. Each worker thread has its own process.
 *
 * [send] sends a request with the [method], the [path] (with its query string) and the [body] to the server. If the
 * server does not answer, for example because a request stopped it, it starts a new process and tries one more time.
 * The caller sees the status and the body, or `null` if the server could not answer.
 */
class OpaRest(private val opa: File, private val bundle: Bundle) : AutoCloseable {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    private val directory = File.createTempFile("rest-opa", "").let { it.delete(); it.mkdirs(); it }
    private var port = 0
    private var base = ""
    private var process = start()

    private fun start(): Process {
        File(directory, "default").outputStream().use { bundle.write(it) }
        do port = ServerSocket(0).use { it.localPort } while (!TAKEN.add(port))
        base = "http://127.0.0.1:$port"
        val started = ProcessBuilder("sh", "-c", STOP_WITH_STDIN, opa.absolutePath, "run", "--server", "--addr", "127.0.0.1:$port",
            "--log-level", "error", "--disable-telemetry", "--skip-version-check", "-b", "default")
            .directory(directory).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!healthy()) {
            check(started.isAlive) { "opa exited with code ${started.exitValue()}" }
            check(System.nanoTime() < deadline) { "opa server did not become healthy" }
            Thread.sleep(10)
        }
        return started
    }

    private fun healthy() = try {
        http.send(HttpRequest.newBuilder(URI("$base/health")).GET().build(), HttpResponse.BodyHandlers.discarding()).statusCode() == 200
    } catch (_: java.io.IOException) {
        false
    }

    fun send(method: String, path: String, body: String?): RestResponse? {
        repeat(2) {
            try {
                val request = HttpRequest.newBuilder(URI.create("$base$path")).timeout(Duration.ofSeconds(15))
                    .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody())
                    .header("Content-Type", "application/json").build()
                val response = http.send(request, HttpResponse.BodyHandlers.ofString())
                return RestResponse(response.statusCode(), response.body())
            } catch (_: java.io.IOException) {
                restart()
            } catch (_: InterruptedException) {
                return null
            }
        }
        return null
    }

    private fun restart() {
        stop()
        process = start()
    }

    private fun stop() {
        process.outputStream.close()
        if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly().waitFor()
    }

    override fun close() {
        stop()
        directory.deleteRecursively()
    }

    private companion object {
        /** The script of `sh` that stops the server when this JVM stops (see `OpaServer`). */
        private const val STOP_WITH_STDIN =
            "exec 3<&0; \"\$0\" \"\$@\" <&- & server=\$!; (cat <&3 > /dev/null; kill \$server 2> /dev/null) & wait \$server"

        /** The ports that the servers of this process use or used, so two workers never get the same port. */
        private val TAKEN = ConcurrentHashMap.newKeySet<Int>()
    }
}
