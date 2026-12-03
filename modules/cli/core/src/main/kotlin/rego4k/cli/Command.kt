package rego4k.cli

import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flags

/**
 * A command of rego4k's command line. It has the [name], the [flags] and the behaviour of the command of `opa` with the
 * same name: the same output for the same files, and the same exit codes.
 */
interface Command {
    val name: String

    /** The arguments of the command in its usage, for example `<query>` for `eval`. */
    val arguments: String

    val flags: Flags

    /**
     * Runs the command with the arguments and the flags of [line], and gives OPA's exit code. An error of the command
     * line, for example a missing argument, throws a [rego4k.cli.flags.UsageException].
     */
    fun run(line: CommandLine, console: Console): Int
}
