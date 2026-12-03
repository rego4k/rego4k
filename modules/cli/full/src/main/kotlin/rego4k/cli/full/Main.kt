package rego4k.cli.full

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.cli.Cli
import rego4k.cli.Console
import rego4k.cli.decisionsigning.decisionSigningCommands
import rego4k.cli.opa.opaCommands
import rego4k.cli.shaking.shakingCommands
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import kotlin.system.exitProcess

/**
 * `rego4k`: the command line with the commands of each module in `modules/cli`, with OPA's builtins
 * (`Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml`). For example `rego4k eval -d policies data.authz.allow`.
 */
fun main(args: Array<String>) {
    val rego = Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml)
    exitProcess(Console.standard().use { Cli(opaCommands(rego) + decisionSigningCommands(rego) + shakingCommands(rego)).run(args.toList(), it) })
}
