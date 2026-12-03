package rego4k.testing.commandline

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import kotlin.system.exitProcess

/**
 * Runs the tests of policy files as `opa test` does, with OPA's builtins: `Builtins.stdlib + Builtins.provided +
 * Builtins.impure + Builtins.yaml`. See [TestOptions] for the command line and [TestCommand] for the exit codes.
 */
fun main(args: Array<String>) {
    val options = try {
        TestOptions.parse(args.toList())
    } catch (e: IllegalArgumentException) {
        System.err.println("rego4k-test: ${e.message}\n${TestOptions.USAGE}")
        exitProcess(1)
    }
    val rego = Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml)
    exitProcess(TestCommand(rego).run(options, System.out, System.err))
}
