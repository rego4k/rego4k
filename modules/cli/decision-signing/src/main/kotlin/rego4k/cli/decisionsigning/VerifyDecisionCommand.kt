package rego4k.cli.decisionsigning

import rego4k.cli.Command
import rego4k.cli.Console
import rego4k.cli.decisionsigning.keys.TrustFlags
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flags
import rego4k.encodings.JsonWriter
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.statements.Statement
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import java.nio.file.Path
import kotlin.io.path.readText

/**
 * `rego4k verify-decision <envelope>`: it verifies the signed decision in the file `<envelope>` with the trust of
 * `--trusted-key` or `--trusted-authority` (see `DecisionVerifier`), and prints the decision and its chain as JSON:
 * ```
 * {"chain": [{"signed": "input", "keyid": "billing", "certificates": [], "timestamp": "...", "entrypoint": "authz/allow", "id": "..."},
 *            {"signed": "decision", "keyid": "decisions", "certificates": ["CN=leaf", "CN=intermediate"], "timestamp": "..."}],
 *  "decision": {"entrypoint": "authz/allow", "output": true, ...}}
 * ```
 * `decision` is the predicate of the statement that the envelope signs. `chain` has the signer of each part, the first
 * part first. With `--upstream-key` or `--upstream-authority`, the command also verifies the signed input of the
 * decision, and the chain starts with its signer. If the decision holds a signed input that the command does not
 * verify, a warning goes to the errors.
 *
 * If the decision is not valid, the command prints `error: <reason>` and gives 1.
 */
class VerifyDecisionCommand : Command {
    private val trusted = TrustFlags("trusted")
    private val upstreams = TrustFlags("upstream")

    override val name = "verify-decision"
    override val arguments = "<envelope>"
    override val flags = Flags(listOf(OUTPUT) + trusted.flags + upstreams.flags, emptyList())

    override fun run(line: CommandLine, console: Console): Int = output(line, console) {
        val trust = trusted.required(line)
        val upstreamTrust = upstreams.trust(line)
        val envelope = Path.of(argument(line, arguments)).readText()
        val decision = DecisionVerifier(trust, upstreamTrust).verify(envelope)
        val parsed = Envelope.parse(envelope)
        val predicate = Statement.of(parsed).predicate
        if (upstreamTrust == null && predicate["signedInput"] != null) {
            console.err.println("warning: the decision holds a signed input. Give --upstream-key or --upstream-authority to verify it")
        }
        val input = decision.signedInput?.let { signed ->
            signer("input", signed.signer, signed.claim.timestamp.toString(), "entrypoint" to Str(signed.claim.entrypoint.path), "id" to Str(signed.claim.id))
        }
        val chain = listOfNotNull(input, signer("decision", trust.signer(parsed, decision.timestamp), decision.timestamp.toString()))
        JsonWriter.pretty(Obj.of("decision" to predicate, "chain" to Arr(chain)), "", "  ")
    }

    /** A part of the chain: what the [signer] [signed], its key ID, the subjects of its certificates, the [timestamp] and the [others]. */
    private fun signer(signed: String, signer: Trust.Signer, timestamp: String, vararg others: Pair<String, Value>): Obj = Obj.of(
        "signed" to Str(signed),
        "keyid" to Str(signer.keyId),
        "certificates" to Arr(signer.certificateChain?.certificates.orEmpty().map { Str(it.subjectX500Principal.name) }),
        "timestamp" to Str(timestamp),
        *others,
    )
}
