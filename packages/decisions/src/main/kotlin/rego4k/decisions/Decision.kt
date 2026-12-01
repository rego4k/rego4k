package rego4k.decisions

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.bundles.hashing.BundleHash
import rego4k.bundles.hashing.RevisionHashTreatment
import rego4k.bundles.hashing.hash
import rego4k.decisions.errors.DecisionException
import rego4k.decisions.statements.Statement
import rego4k.encodings.JsonReader
import rego4k.signing.encodings.CanonicalJson
import rego4k.values.*
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * A decision: the [output] of a [query] of a policy for one input, with the facts that a reader needs to reproduce it.
 * - [output]: the output of the query as JSON (see [Query]), or null if it is undefined. A set is a JSON array.
 * - [timestamp]: the timestamp of the query, for example for `time.now_ns`.
 * - [policy]: the hash of the bundle (see `Bundle.hash`), with the revision of its manifest.
 * - [input] and [data]: the SHA-256 of the canonical JSON form of the input and of the data that the query got.
 * - [rego4kVersion]: the version of rego4k that evaluated the query. A fix in rego4k can change an output.
 * - [calledImpureBuiltin]: true if the query called an impure builtin (see `Builtin.Impure`). Then nobody can
 *   reproduce the output from the policy, the input, the data and the timestamp.
 *
 * A signed decision is an in-toto Statement v1 (see [Statement]). Its subject is the input, and its predicate has the
 * type [PREDICATE_TYPE]:
 * ```
 * {"_type": "https://in-toto.io/Statement/v1",
 *  "subject": [{"name": "input", "digest": {"sha256": "5e8f..."}}],
 *  "predicateType": "https://github.com/savagematt/rego4k/decision/v1",
 *  "predicate": {"entrypoint": "authz/allow", "output": true, "timestamp": "2026-12-01T10:00:00Z",
 *                "policy": {"sha256": "9a1c..."}, "data": {"sha256": "44136..."},
 *                "rego4kVersion": "0.1.0", "calledImpureBuiltin": false}}
 * ```
 * A [Query.Text] has the key `query` in place of `entrypoint`. An undefined output has no key `output`.
 */
data class Decision(
    val query: Query,
    val output: Value?,
    val timestamp: Instant,
    val policy: BundleHash,
    val input: Sha256,
    val data: Sha256,
    val rego4kVersion: String,
    val calledImpureBuiltin: Boolean,
) {
    /**
     * Evaluates the query again and compares the output. If the decision cannot be reproduced, this function throws a
     * [DecisionException]. The checks are, in this order:
     * 1. The query did not call an impure builtin.
     * 2. The hash of [bundle] is [policy]. The SHA-256 of [input] and of [data] are [Decision.input] and [Decision.data].
     * 3. [rego] evaluates the query again at [timestamp], with no impure builtin, and gives the same [output].
     *
     * Use a [rego] with the builtins of the engine that made the decision. A different version of rego4k can give a
     * different output, see [rego4kVersion].
     */
    fun reproduce(bundle: Bundle, rego: Rego, input: Value, data: Value) {
        if (calledImpureBuiltin) throw DecisionException("the query called an impure builtin, so its output cannot be reproduced")
        if (bundle.hash(RevisionHashTreatment.INCLUDED) != policy) throw DecisionException("the bundle is not the policy of the decision")
        if (Sha256.of(input) != this.input) throw DecisionException("the input is not the input of the decision")
        if (Sha256.of(data) != this.data) throw DecisionException("the data is not the data of the decision")
        val again = decide(bundle.compile(rego), policy, query, input, data, timestamp)
        if (again.calledImpureBuiltin) throw DecisionException("the query called an impure builtin when it was evaluated again")
        if (again.output != output) throw DecisionException("the output of the query is not the output of the decision")
    }

    internal fun statement(): Statement {
        val predicate = listOfNotNull(
            when (query) {
                is Query.Entrypoint -> "entrypoint" to Str(query.path)
                is Query.Text -> "query" to Str(query.source)
            },
            output?.let { "output" to it },
            "timestamp" to Str(timestamp.toString()),
            "policy" to Obj.of("sha256" to Str(policy.hex)),
            "data" to Obj.of("sha256" to Str(data.hex)),
            "rego4kVersion" to Str(rego4kVersion),
            "calledImpureBuiltin" to Bool(calledImpureBuiltin),
        )
        return Statement(listOf(Statement.Subject(INPUT, input.hex)), PREDICATE_TYPE, Obj.of(*predicate.toTypedArray()))
    }

    companion object {
        /** The type of the predicate of a decision in an in-toto Statement. */
        const val PREDICATE_TYPE = "https://github.com/savagematt/rego4k/decision/v1"

        /** The name of the subject of a decision: the input. */
        private const val INPUT = "input"

        /** Evaluates [query] at [timestamp], and gives the decision. [policy] is the hash of the bundle of [compiled]. */
        internal fun decide(compiled: Rego.Policy, policy: BundleHash, query: Query, input: Value, data: Value, timestamp: Instant): Decision {
            val result = compiled.prepare(query.source).result(input, data, timestamp = timestamp)
            val output = query.output(result.solutions)?.let { JsonReader.parse(CanonicalJson.write(it)) }
            return Decision(query, output, timestamp, policy, Sha256.of(input), Sha256.of(data), REGO4K_VERSION, result.calledImpureBuiltin)
        }

        /** The decision in [statement]. If the statement does not hold a decision, this function throws a [DecisionException]. */
        internal fun of(statement: Statement): Decision {
            if (statement.predicateType != PREDICATE_TYPE) throw DecisionException("the predicate type is not $PREDICATE_TYPE")
            val input = statement.subject.singleOrNull { it.name == INPUT } ?: throw DecisionException("the statement has no subject $INPUT")
            val p = statement.predicate
            val query = (p["entrypoint"] as? Str)?.let { Query.Entrypoint(it.value) }
                ?: (p["query"] as? Str)?.let { Query.Text(it.value) }
                ?: throw DecisionException("the predicate has no string entrypoint or query")
            val timestamp = try {
                Instant.parse(string(p, "timestamp"))
            } catch (e: DateTimeParseException) {
                throw DecisionException("the timestamp of the predicate is not an RFC 3339 timestamp", e)
            }
            val calledImpureBuiltin = p["calledImpureBuiltin"] as? Bool ?: throw DecisionException("the predicate has no boolean calledImpureBuiltin")
            return Decision(
                query, p["output"], timestamp, BundleHash(sha256(p, "policy")), Sha256(input.sha256), Sha256(sha256(p, "data")),
                string(p, "rego4kVersion"), calledImpureBuiltin.value,
            )
        }

        private fun string(predicate: Obj, name: String): String =
            (predicate[name] as? Str)?.value ?: throw DecisionException("the predicate has no string $name")

        private fun sha256(predicate: Obj, name: String): String =
            ((predicate[name] as? Obj)?.get("sha256") as? Str)?.value ?: throw DecisionException("the predicate has no sha256 digest of the $name")
    }
}
