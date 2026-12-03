package rego4k.debugger

import org.http4k.server.SunHttp
import org.http4k.server.asServer
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.debugger.server.Debugger
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml

/**
 * Starts the debugger on the port in the first argument (default 8181), with the builtins of OPA:
 * `Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml`. Start it in the directory of the module,
 * because it reads its files from there. `./gradlew :server-debugger:run` does this.
 *
 * The server keeps no state. One `Rego` with a `RegoCache` compiles the modules of all the requests, so that each step
 * of a replay compiles the same modules only one time. The cache holds a maximum of [CACHED_POLICIES] policies and
 * [CACHE_BYTES] bytes.
 */
fun main(args: Array<String>) {
    val port = args.firstOrNull()?.toInt() ?: 8181
    val rego = Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml, cache = RegoCache(CACHE_BYTES, CACHED_POLICIES))
    Debugger(rego).asServer(SunHttp(port)).start()
    println("rego4k debugger: http://localhost:$port")
}

private const val CACHE_BYTES = 64L * 1024 * 1024
private const val CACHED_POLICIES = 256
