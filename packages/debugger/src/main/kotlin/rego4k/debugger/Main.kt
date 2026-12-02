package rego4k.debugger

import org.http4k.server.SunHttp
import org.http4k.server.asServer
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.debugger.pages.Pages
import rego4k.debugger.server.Debugger
import rego4k.impure.impure
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml

/**
 * Starts the debugger on the port in the first argument (default 8181), with the builtins of OPA:
 * `Builtins.stdlib + Builtins.impure + Builtins.yaml`. Start it in the directory of the module, because it reads its
 * pages from there. `./gradlew :debugger:run` does this.
 */
fun main(args: Array<String>) {
    val port = args.firstOrNull()?.toInt() ?: 8181
    Debugger(Rego(Builtins.stdlib + Builtins.impure + Builtins.yaml), Pages()).asServer(SunHttp(port)).start()
    println("rego4k debugger: http://localhost:$port")
}
