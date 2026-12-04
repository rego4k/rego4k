package rego4k.demo

import com.sun.net.httpserver.HttpServer
import org.http4k.server.HttpExchangeHandler
import rego4k.demo.bundles.DemoBundles
import rego4k.demo.directories.DemoDirectory
import rego4k.demo.filters.ClientAddress
import rego4k.demo.limits.DemoLimits
import rego4k.demo.directories.DirectoryException
import rego4k.demo.watches.DirectoryWatch
import rego4k.server.signing.inputs.SignedInputs
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import kotlin.system.exitProcess

/**
 * Starts the [Demo] and prints its URL. The arguments are `[<dir>] [--port <port>] [--host <host>]` and the keys of the
 * upstreams (see [Options]). With keys, the signed decisions accept a signed input, and do not require one.
 *
 * Without a directory, the demo shows its built-in bundles from the directory of `rego4k.demo.files.DemoFiles`. By
 * default, that is a path in the directory of the module, where `./gradlew :demo:run` and `just demo` start the demo.
 * With a directory, the pages and the debugger can change its files, and a watch reloads each bundle that another
 * editor changes. If a bundle of the directory cannot be read or compiled, the demo does not start, and it prints the
 * error with the path of the bundle.
 */
fun main(args: Array<String>) {
    val options = try {
        Options.parse(args.toList(), System::getenv)
    } catch (e: IllegalArgumentException) {
        exit(e.message)
    }
    val directory = options.directory?.let { DemoDirectory(it.toAbsolutePath(), writable = true) } ?: DemoBundles.BUILT_IN
    // Heroku sets DYNO. Behind its router, the address of a client is the last address of X-Forwarded-For.
    val clients = if (System.getenv("DYNO") != null) ClientAddress.HEROKU else ClientAddress.SOCKET
    val demo = try {
        Demo(directory, limits = DemoLimits.filter(clients), signedInputs = options.upstreams?.let { SignedInputs(it, required = false) })
    } catch (e: DirectoryException) {
        exit(e.message)
    }
    if (options.directory != null) {
        DirectoryWatch(directory, demo.catalog) { System.err.println(it) }.start(Executors.newSingleThreadScheduledExecutor { Thread(it, "watch").apply { isDaemon = true } })
    }
    // SunHttp of http4k listens on all the addresses, so the demo makes the server of the JDK with the host itself.
    val server = HttpServer.create(InetSocketAddress(options.host, options.port), 1000)
    server.createContext("/", HttpExchangeHandler(demo))
    server.executor = Executors.newVirtualThreadPerTaskExecutor()
    server.start()
    println("rego4k demo: http://${if (options.host == "0.0.0.0") "localhost" else options.host}:${options.port}")
    options.directory?.let { println("The bundles of ${directory.root}. The server listens on ${options.host}, and its pages can change the files.") }
}

private fun exit(message: String?): Nothing {
    System.err.println(message)
    exitProcess(2)
}
