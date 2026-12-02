package rego4k.lsp

import org.eclipse.lsp4j.launch.LSPLauncher
import rego4k.builtins.Builtins
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import kotlin.system.exitProcess

/**
 * Starts the language server on the standard input and output. The server has OPA's builtins, with the `yaml.*` builtins,
 * so that it can read the `# METADATA` blocks. The process stops when the client sends `exit` or closes the input.
 */
fun main() {
    val server = RegoLanguageServer(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml, onExit = { exitProcess(0) })
    val launcher = LSPLauncher.createServerLauncher(server, System.`in`, System.out)
    server.connect(launcher.remoteProxy)
    launcher.startListening().get()
}
