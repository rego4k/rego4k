package rego4k.cli.opa

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.cli.Cli
import rego4k.cli.Console
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import kotlin.system.exitProcess

/** The commands of `opa` with OPA's builtins, as `rego4k-cli-full` runs them. [ComparisonWithOpaTest] runs it in a new JVM. */
fun main(args: Array<String>) {
    val rego = Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml)
    exitProcess(Console.standard().use { Cli(opaCommands(rego)).run(args.toList(), it) })
}
