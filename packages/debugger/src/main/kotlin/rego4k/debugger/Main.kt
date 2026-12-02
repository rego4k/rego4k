package rego4k.debugger

import org.http4k.server.SunHttp
import org.http4k.server.asServer
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.debugger.pages.Pages
import rego4k.debugger.server.Debugger
import rego4k.debugger.sessions.Sessions
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import java.time.Duration

/**
 * Starts the debugger on the port in the first argument (default 8181), with the builtins of OPA:
 * `Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml`. Start it in the directory of the module, because it reads its
 * pages from there. `./gradlew :debugger:run` does this.
 *
 * The server holds a maximum of 16 sessions, one for each tab of a browser. It stops a session that had no request for
 * 30 minutes.
 */
fun main(args: Array<String>) {
    val port = args.firstOrNull()?.toInt() ?: 8181
    val sessions = Sessions(limit = SESSIONS, idle = Duration.ofMinutes(IDLE_MINUTES))
    Debugger(Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml), Pages(), sessions).asServer(SunHttp(port)).start()
    println("rego4k debugger: http://localhost:$port")
}

private const val SESSIONS = 16
private const val IDLE_MINUTES = 30L
