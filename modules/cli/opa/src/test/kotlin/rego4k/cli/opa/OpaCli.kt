package rego4k.cli.opa

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.cli.Cli
import rego4k.cli.Console
import rego4k.stdlib.stdlib
import kotlin.system.exitProcess
import rego4k.re2.Re2Engine
import rego4k.full.all

/** The commands of `opa` with OPA's builtins, as `rego4k-cli-full` runs them. [ComparisonWithOpaTest] runs it in a new JVM. */
fun main(args: Array<String>) {
    val rego = Rego(Builtins.stdlib.all(Re2Engine))
    exitProcess(Console.standard().use { Cli(opaCommands(rego)).run(args.toList(), it) })
}
