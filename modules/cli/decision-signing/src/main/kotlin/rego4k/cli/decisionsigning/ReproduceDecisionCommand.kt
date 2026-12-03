package rego4k.cli.decisionsigning

import rego4k.Rego
import rego4k.cli.Command
import rego4k.cli.Console
import rego4k.cli.decisionsigning.keys.TrustFlags
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flags
import rego4k.encodings.JsonWriter
import rego4k.signing.signer.reproduce
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Query
import java.nio.file.Path
import kotlin.io.path.readText

/**
 * `rego4k reproduce-decision <envelope>`: it verifies the signed decision in the file `<envelope>` with the trust of
 * `--trusted-key` or `--trusted-authority`, and evaluates its query again with the bundle of `-b`, the input of `-i`
 * and the data of the bundle (see `Decision.reproduce`). If the output is the output of the decision, it prints
 * `reproduced: <entrypoint or query> gives <output>`. If not, or if the bundle, the input or the data is not the one of
 * the decision, it prints `error: <reason>` and gives 1.
 */
class ReproduceDecisionCommand(private val rego: Rego) : Command {
    private val trusted = TrustFlags("trusted")

    override val name = "reproduce-decision"
    override val arguments = "<envelope>"
    override val flags = Flags(listOf(BUNDLE, INPUT, OUTPUT) + trusted.flags, emptyList())

    override fun run(line: CommandLine, console: Console): Int = output(line, console) {
        val trust = trusted.required(line)
        val decision = DecisionVerifier(trust).verify(Path.of(argument(line, arguments)).readText())
        val bundle = bundle(line)
        decision.reproduce(bundle, rego, input(line), bundle.data(rego))
        val query = when (val query = decision.query) {
            is Query.Entrypoint -> query.path
            is Query.Text -> query.source
        }
        "reproduced: $query gives ${decision.output?.let { JsonWriter.write(it) } ?: "undefined"}"
    }
}
