package rego4k.signing.verifier.inputs

import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.statements.Statement
import rego4k.values.*
import java.time.DateTimeException
import java.time.Instant

/**
 * What an upstream system says when it signs an input: the [input] is for the decision at [entrypoint], at the time
 * [timestamp]. The [id] is a value that the upstream chose for this input only, for example a random UUID.
 * - [input]: the SHA-256 of the canonical JSON form of the input (see [Sha256.of]). The input itself is not in the claim.
 * - [entrypoint]: the path of the decision, as in a signed decision, for example `authz/allow`.
 * - [timestamp] and [id]: a server accepts a signed input only near its time, and only one time. Thus nobody can send
 *   an old signed input again, or send it again for a different decision.
 *
 * A signed input is an in-toto Statement (see [Statement]). Its subject is the input, and its predicate has the type
 * [PREDICATE_TYPE]:
 * ```
 * {"_type": "https://in-toto.io/Statement/v1",
 *  "subject": [{"name": "input", "digest": {"sha256": "5e8f..."}}],
 *  "predicateType": "https://rego4k.dev/input/v1",
 *  "predicate": {"entrypoint": "authz/allow", "timestamp": "2026-12-01T10:00:00Z", "id": "0f6c9d4e-..."}}
 * ```
 * The statement has exactly one subject. A reader ignores the name of the subject, because `cosign attest-blob` gives
 * it the name of the file of the input.
 */
data class InputClaim(val input: Sha256, val entrypoint: Query.Entrypoint, val timestamp: Instant, val id: String) {
    /** The in-toto Statement of the claim. An upstream signs it. */
    fun statement(): Statement = Statement(
        listOf(Statement.Subject(INPUT, input.hex)),
        PREDICATE_TYPE,
        Obj.of("entrypoint" to Str(entrypoint.path), "timestamp" to Str(timestamp.toString()), "id" to Str(id)),
    )

    companion object {
        /** The type of the predicate of a signed input in an in-toto Statement. */
        const val PREDICATE_TYPE = "https://rego4k.dev/input/v1"

        /** The name of the subject that a signer of rego4k writes. */
        private const val INPUT = "input"

        /** The claim in [statement]. If the statement does not hold a claim about an input, this function throws a [DecisionException]. */
        fun of(statement: Statement): InputClaim {
            if (statement.predicateType != PREDICATE_TYPE) throw DecisionException("the predicate type is not $PREDICATE_TYPE")
            val input = statement.subject.singleOrNull() ?: throw DecisionException("the statement of a signed input does not have exactly one subject")
            val p = statement.predicate
            fun string(name: String): String = (p[name] as? Str)?.value ?: throw DecisionException("the predicate of the signed input has no string $name")
            val timestamp = try {
                Instant.parse(string("timestamp"))
            } catch (e: DateTimeException) {
                throw DecisionException("the timestamp of the signed input is not an RFC 3339 timestamp", e)
            }
            val id = string("id")
            if (id.isEmpty()) throw DecisionException("the id of the signed input is empty")
            return InputClaim(Sha256(input.sha256), Query.Entrypoint(string("entrypoint")), timestamp, id)
        }
    }
}
