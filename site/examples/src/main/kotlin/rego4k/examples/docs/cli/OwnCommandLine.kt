package rego4k.examples.docs.cli

import rego4k.Rego
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.builtins.str
import rego4k.cli.Cli
import rego4k.cli.Console
import rego4k.cli.opa.opaCommands
import rego4k.stdlib.stdlib
import rego4k.values.Str
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import rego4k.re2.Re2Engine

/** The command line of an application: the commands of `opa`, with a builtin of the application. */
fun commandLine(): Cli {
    // example docs-cli-own
    val hello = Builtin.Pure("greetings.hello", 1) { args ->
        Str("hello ${args.str(0)}")
    }
    val cli = Cli(opaCommands(Rego(Builtins.Pure.stdlib(Re2Engine) + hello)))
    // fun main(args: Array<String>) {
    //     exitProcess(cli.run(args.toList(), Console.standard()))
    // }
    // example end
    return cli
}

/** The exit code and the output of the command line [args] of [commandLine]. */
fun run(args: List<String>): Pair<Int, String> {
    val out = ByteArrayOutputStream()
    val console = Console(PrintStream(out, true, Charsets.UTF_8), PrintStream(out, true, Charsets.UTF_8), ByteArrayInputStream(ByteArray(0)))
    return commandLine().run(args, console) to out.toString(Charsets.UTF_8)
}
