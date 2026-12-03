package rego4k.demo

import org.http4k.server.SunHttp
import org.http4k.server.asServer

/**
 * Starts the [Demo] and prints its URL. The port is the first argument. If there is no argument, the port is the
 * environment variable `PORT`, which Heroku sets. The default port is 8181.
 *
 * The demo reads its bundles, its key and its styles from the directory of `rego4k.demo.files.DemoFiles`. By default,
 * that is a path in the directory of the module, where `./gradlew :server-demo:run` and `just demo` start the demo.
 */
fun main(args: Array<String>) {
    val port = (args.firstOrNull() ?: System.getenv("PORT"))?.toInt() ?: 8181
    Demo().asServer(SunHttp(port)).start()
    println("rego4k demo: http://localhost:$port")
}
