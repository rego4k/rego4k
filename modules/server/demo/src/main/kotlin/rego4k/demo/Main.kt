package rego4k.demo

import org.http4k.server.SunHttp
import org.http4k.server.asServer
import java.io.File

/**
 * Starts the [Demo] on the port in the first argument (default 8181) and prints its URL. Start it in the directory of
 * the module, because it reads its bundles from there. `./gradlew :server-demo:run` and `just demo` do this.
 *
 * The system property `rego4k.lsp.script` is the path of the start script of the language server. `:server-demo:run`
 * sets it. Without it, the page `/lsp` tells how to get the path.
 */
fun main(args: Array<String>) {
    val port = args.firstOrNull()?.toInt() ?: 8181
    Demo(System.getProperty("rego4k.lsp.script")?.let(::File)).asServer(SunHttp(port)).start()
    println("rego4k demo: http://localhost:$port")
}
