package rego4k.cli.opa.check

import rego4k.Rego
import rego4k.cli.Command
import rego4k.cli.Console
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flag
import rego4k.cli.flags.FlagType
import rego4k.cli.flags.Flags
import rego4k.cli.flags.UsageException
import rego4k.cli.opa.outputs.OutputError
import rego4k.cli.opa.sources.LoadException
import rego4k.cli.opa.sources.PolicySources
import rego4k.opa.capabilities.Checking

/**
 * `opa check <path>...`: it loads the policy files of the paths, or the bundles with `-b`, and compiles them with
 * [checking]. If they have no errors, it prints nothing, and the exit code is 0. Else it prints the errors to the error
 * stream, as text or as JSON (`--format json`), and the exit code is 1.
 */
class CheckCommand(private val rego: Rego, private val checking: Checking) : Command {
    override val name = "check"
    override val arguments = "<path> [path [...]]"
    override val flags = Flags(
        listOf(Flag("bundle", 'b', FlagType.Bool), Flag("format", 'f', FlagType.Choice(listOf("pretty", "json")))),
        Flags.unsupported("--capabilities", "--compatible", "--ignore", "-m, --max-errors", "-s, --schema", "-S, --strict", "--v0-compatible", "--v0-v1"),
    )

    override fun run(line: CommandLine, console: Console): Int {
        if (line.arguments.isEmpty()) throw UsageException("specify at least one file")
        val sources = if (line.bool("bundle")) PolicySources(emptyList(), line.arguments) else PolicySources(line.arguments, emptyList())
        val (errors, text) = try {
            val errors = OutputError.of(checking.check(sources.load(rego)))
            if (errors.isEmpty()) return 0
            errors to OutputError.text(errors)
        } catch (e: LoadException) {
            e.errors to e.text
        }
        console.err.print(if (line.text("format") == "json") OutputError.json(errors).indented() else "$text\n")
        return 1
    }
}
