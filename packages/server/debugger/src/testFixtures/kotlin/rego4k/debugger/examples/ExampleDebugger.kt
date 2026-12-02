package rego4k.debugger.examples

import rego4k.debugger.main
import java.awt.Desktop
import java.net.ServerSocket
import java.net.URI

/**
 * Starts the debugger on a free port and opens its page in the default browser. The page shows its example: a policy
 * with the rules `allow` and `deny`, an input and the data. Press Ctrl+Enter to start, then F11 to step into the first
 * expression.
 *
 * Run it from an IDE, or with `./gradlew :server-debugger:runExample`. The working directory must be the directory of the
 * module, because the server reads its files from there. If the machine has no desktop, for example in a container,
 * open the address that this function prints.
 */
fun main() {
    val port = ServerSocket(0).use { it.localPort }
    main(arrayOf(port.toString()))
    val page = URI("http://localhost:$port")
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) Desktop.getDesktop().browse(page)
    else println("No desktop: open $page in a browser")
}
