package rego4k.cli

import rego4k.cli.flags.UsageException

/**
 * A command line with the [commands] of the modules in `modules/cli`, for example the commands of `opa` that
 * `rego4k-cli-opa` gives. The first argument names the command. The other arguments are its flags and its arguments.
 *
 * ```
 * val exitCode = Cli(opaCommands(Rego(Builtins.stdlib.pure(Re2Engine) + myBuiltins))).run(listOf("eval", "-d", "policies", "data.authz.allow"), console)
 * ```
 */
class Cli(private val commands: List<Command>) {
    /**
     * Runs the command that the first of the [args] names, with the other [args], and gives its exit code. An error of
     * the command line prints `Error: <message>` and the usage of the command, and gives 1, as `opa` does.
     */
    fun run(args: List<String>, console: Console): Int {
        val name = args.firstOrNull()
        if (name == null || name == "help" || name == "-h" || name == "--help") {
            console.out.println(usage())
            return 0
        }
        val command = commands.find { it.name == name }
        if (command == null) {
            console.err.println("Error: unknown command \"$name\" for \"rego4k\"\nRun 'rego4k --help' for usage.")
            return 1
        }
        return try {
            val line = command.flags.parse(args.drop(1))
            if (line.bool("help")) {
                console.out.println(usage(command))
                0
            } else {
                command.run(line, console)
            }
        } catch (e: UsageException) {
            console.err.println("Error: ${e.message}\n${usage(command)}")
            1
        }
    }

    private fun usage() = "Usage:\n  rego4k [command]\n\nCommands:\n" + commands.joinToString("\n") { "  ${it.name}" } +
        "\n\nUse \"rego4k [command] --help\" for more information about a command."

    private fun usage(command: Command) = "Usage:\n  rego4k ${command.name} ${command.arguments} [flags]\n\nFlags:\n${command.flags.usage()}\n"
}
