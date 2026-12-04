package rego4k.cli.full

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.cli.Cli
import rego4k.cli.Console
import rego4k.cli.decisionsigning.decisionSigningCommands
import rego4k.cli.opa.opaCommands
import rego4k.cli.server.serverCommands
import rego4k.cli.shaking.shakingCommands
import rego4k.stdlib.stdlib
import kotlin.system.exitProcess
import rego4k.re2.Re2Engine
import rego4k.full.all

/**
 * `rego4k`: the command line with the commands of each module in `modules/cli`, with OPA's builtins
 * (`Builtins.stdlib.all(Re2Engine)`). For example `rego4k eval -d policies data.authz.allow`.
 * The engine has a `RegoCache`, so that the server compiles a bundle that did not change only one time.
 */
fun main(args: Array<String>) {
    val rego = Rego(Builtins.stdlib.all(Re2Engine), cache = RegoCache(maxBytes = CACHE_BYTES))
    val commands = opaCommands(rego) + decisionSigningCommands(rego) + shakingCommands(rego) + serverCommands(rego)
    exitProcess(Console.standard().use { Cli(commands).run(args.toList(), it) })
}

private const val CACHE_BYTES = 64L * 1024 * 1024
