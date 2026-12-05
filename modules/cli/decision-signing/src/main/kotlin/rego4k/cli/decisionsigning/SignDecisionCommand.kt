package rego4k.cli.decisionsigning

import rego4k.Rego
import rego4k.cli.Command
import rego4k.cli.Console
import rego4k.cli.decisionsigning.keys.SigningKeyFlags
import rego4k.cli.decisionsigning.keys.TrustFlags
import rego4k.cli.decisionsigning.inclusions.InclusionFlags
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flag
import rego4k.cli.flags.FlagType
import rego4k.cli.flags.Flags
import rego4k.cli.flags.UsageException
import rego4k.signing.signer.Signing
import rego4k.signing.signer.SigningSettings
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.inputs.SignedInput
import java.nio.file.Path
import kotlin.io.path.readText

/**
 * `rego4k sign-decision <entrypoint>`: it evaluates the entrypoint of the bundle of `-b` with the input of `-i`, and
 * gives the signed decision, a DSSE envelope (see `DecisionSigner`). `--query` gives a Rego query in place of the
 * entrypoint. The data is the data of the bundle. The decision names no principal.
 *
 * `--signed-input-file` gives the signed input of an upstream for the same input and entrypoint. The command verifies it
 * with the upstream trust (`--upstream-key` or `--upstream-authority`), and the decision holds it.
 *
 * `--include <items>` includes the values of the items, a list of `input`, `data` and `policy` with commas, next to
 * their SHA-256. The data needs `--dangerously-allow-data-in-attestations`, and the policy source needs
 * `--dangerously-allow-policy-in-attestations` (see [InclusionFlags]). Each reader of the decision sees these values.
 *
 * The command does not sign a decision whose query called an impure builtin, because nobody could reproduce it.
 */
class SignDecisionCommand(private val rego: Rego) : Command {
    private val upstreams = TrustFlags("upstream")

    override val name = "sign-decision"
    override val arguments = "<entrypoint>"
    override val flags = Flags(
        listOf(BUNDLE, INPUT, OUTPUT, Flag("query", null, FlagType.Text), Flag("signed-input-file", null, FlagType.Text), Flag(INCLUDE, null, FlagType.Text)) +
            InclusionFlags.flags + SigningKeyFlags.flags + upstreams.flags,
        emptyList(),
    )

    override fun run(line: CommandLine, console: Console): Int = output(line, console) {
        val query = line.text("query")?.let { text ->
            if (line.arguments.isNotEmpty()) throw UsageException("--query cannot occur with an entrypoint")
            Query.Text(text)
        } ?: Query.Entrypoint(argument(line, arguments))
        val signingKey = SigningKeyFlags.required(line)
        val signedInputFile = line.text("signed-input-file")
        val trust = upstreams.trust(line)
        val signedInput = when {
            signedInputFile == null -> if (trust == null) null else throw UsageException("--upstream-key and --upstream-authority need --signed-input-file")
            trust == null -> throw UsageException("--signed-input-file needs --upstream-key or --upstream-authority")
            else -> SignedInput.verify(Path.of(signedInputFile).readText(), trust)
        }
        val include = InclusionFlags.items(line, INCLUDE)
        val bundle = bundle(line)
        Signing(rego, signingKey, SigningSettings(pure = true, recordCalls = line.bool(InclusionFlags.CALLS.name))).decision(bundle).sign(query, input(line), bundle.data(rego), null, signedInput, include).envelope
    }

    private companion object {
        /** `--include`: the items whose values the decision includes. */
        const val INCLUDE = "include"
    }
}
