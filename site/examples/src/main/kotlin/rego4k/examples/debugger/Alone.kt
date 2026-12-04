package rego4k.examples.debugger

import org.http4k.server.Http4kServer
import org.http4k.server.SunHttp
import org.http4k.server.asServer
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.debugger.server.Debugger
import rego4k.provided.stdlib
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

/** Starts the debugger alone on [port]. A user pastes or uploads the policies and the input in the browser. */
fun startDebugger(port: Int): Http4kServer {
    // example debugger-alone
    val rego = Rego(
        Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib,
        cache = RegoCache(maxBytes = 64L * 1024 * 1024, maxEntries = 256),
    )
    val server = Debugger(rego).asServer(SunHttp(port)).start()
    // example end
    return server
}
