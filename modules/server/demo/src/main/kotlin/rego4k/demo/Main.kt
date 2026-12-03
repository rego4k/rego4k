package rego4k.demo

import org.http4k.server.SunHttp
import org.http4k.server.asServer

/**
 * Starts the [Demo] on the port in the first argument (default 8181) and prints its URL. Start it in the directory of
 * the module, because it reads its bundles from there. `./gradlew :server-demo:run` and `just demo` do this.
 */
fun main(args: Array<String>) {
    val port = args.firstOrNull()?.toInt() ?: 8181
    Demo().asServer(SunHttp(port)).start()
    println("rego4k demo: http://localhost:$port")
}
