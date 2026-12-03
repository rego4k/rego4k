package rego4k.cli.decisionsigning

import rego4k.cli.Command
import rego4k.cli.Console
import rego4k.cli.decisionsigning.keys.SigningKeyFlags
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flags
import rego4k.signing.signer.InputSigner
import rego4k.signing.verifier.Query

/**
 * `rego4k sign-input <entrypoint>`: it signs the input of `-i` for the entrypoint, as an upstream system does, and gives
 * the signed input, a DSSE envelope (see `InputSigner`). A decision server accepts it next to the same input, for a
 * decision at the same entrypoint, for a time after the signature.
 */
class SignInputCommand : Command {
    override val name = "sign-input"
    override val arguments = "<entrypoint>"
    override val flags = Flags(listOf(INPUT, OUTPUT) + SigningKeyFlags.flags, emptyList())

    override fun run(line: CommandLine, console: Console): Int = output(line, console) {
        val entrypoint = Query.Entrypoint(argument(line, arguments))
        InputSigner(SigningKeyFlags.required(line)).sign(entrypoint, input(line))
    }
}
