package rego4k.cli.server

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.cli.Cli
import rego4k.cli.Console
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import rego4k.re2.Re2Engine

/**
 * `rego4k run --server` with the [args], on a free port of `localhost`, in a thread of the test. [close] interrupts the
 * thread, which stops the server.
 */
class RunningServer(vararg args: String) : AutoCloseable {
    val port = ServerSocket(0).use { it.localPort }
    private val errors = ByteArrayOutputStream()
    private val thread = Thread {
        val console = Console(PrintStream(ByteArrayOutputStream(), true), PrintStream(errors, true, Charsets.UTF_8), ByteArrayInputStream(ByteArray(0)))
        CLI.run(listOf("run", "--server", "--addr", "localhost:$port") + args, console)
    }.also { it.start() }

    init {
        val deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos()
        while (!ready()) {
            check(thread.isAlive) { "the server stopped: $errors" }
            check(System.nanoTime() < deadline) { "the server did not start: $errors" }
            Thread.sleep(20)
        }
    }

    private fun ready(): Boolean = try {
        get("/health").statusCode() == 200
    } catch (_: java.io.IOException) {
        false
    }

    fun get(path: String): HttpResponse<String> = send(HttpRequest.newBuilder(uri(path)).GET())

    fun post(path: String, body: String): HttpResponse<String> = send(HttpRequest.newBuilder(uri(path)).POST(HttpRequest.BodyPublishers.ofString(body)))

    /** The errors that the command printed. */
    fun errors(): String = errors.toString(Charsets.UTF_8)

    private fun uri(path: String) = URI.create("http://localhost:$port$path")

    private fun send(request: HttpRequest.Builder): HttpResponse<String> = CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString())

    override fun close() {
        thread.interrupt()
        thread.join()
    }

    companion object {
        /** The command line with OPA's builtins and a cache, as `rego4k-cli-full` has them. */
        val CLI = Cli(serverCommands(Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided + Builtins.stdlib.impure, cache = RegoCache(maxBytes = 16L * 1024 * 1024))))

        private val CLIENT: HttpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()
    }
}
