package rego4k.cli.decisionsigning

import rego4k.Rego
import rego4k.cli.Command
import rego4k.cli.Console
import rego4k.cli.decisionsigning.keys.TrustFlags
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flags
import rego4k.cli.flags.UsageException
import rego4k.encodings.JsonWriter
import rego4k.signing.signer.reproduce
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Query
import java.nio.file.Path
import kotlin.io.path.readText

/**
 * `rego4k reproduce-decision <envelope>`: it verifies the signed decision in the file `<envelope>` with the trust of
 * `--trusted-key` or `--trusted-authority`, and evaluates its query again with the bundle of `-b`, the input of `-i`
 * and the data of the bundle (see `Decision.reproduce`). If the decision includes a value, the command uses it, and
 * needs no flag for it: the input for `-i`, and the policy source and the data for `-b`. A decision with all three
 * values needs no `-b` and no `-i`. If the output is the output of the decision, it prints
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
        val included = decision.included
        val needsBundle = included.policySource == null || included.data == null
        if (needsBundle && line.text(BUNDLE.name) == null) {
            throw UsageException("the decision does not include ${if (included.policySource == null) "the policy source" else "the data"}: give the bundle with -b")
        }
        if (included.input == null && line.text(INPUT.name) == null) throw UsageException("the decision does not include the input: give it with -i")
        val bundle = if (line.text(BUNDLE.name) == null) null else bundle(line)
        val input = if (line.text(INPUT.name) == null) null else input(line)
        decision.reproduce(bundle, rego, input, if (included.data == null) bundle?.data(rego) else null)
        val query = when (val query = decision.query) {
            is Query.Entrypoint -> query.path
            is Query.Text -> query.source
        }
        "reproduced: $query gives ${decision.output?.let { JsonWriter.write(it) } ?: "undefined"}"
    }
}
