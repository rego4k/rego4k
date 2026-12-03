package rego4k.signing.verifier

import rego4k.builtins.contexts.ProvidedValues
import rego4k.signing.verifier.bundles.BundleName
import rego4k.signing.verifier.encodings.ProvidedJson
import rego4k.encodings.JsonReader
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.inputs.SignedInput
import rego4k.signing.verifier.statements.Statement
import rego4k.values.*
import java.time.DateTimeException
import java.time.Instant

/**
 * A decision: the [output] of a [query] of a policy for one input, with the facts that a reader needs to reproduce it.
 * - [output]: the output of the query as JSON (see [Query]), or null if it is undefined. A set is a JSON array.
 * - [timestamp]: the time of the query. The verifier checks the certificate chain of the signature at this time.
 * - [provided]: the provided values that the query read (see `Builtin.Provided`), for example the time for
 *   `time.now_ns` and the version of the time zone data for `time.clock([ns, "Europe/Paris"])`.
 * - [policy]: the hash of the bundle (see `Bundle.hash`), with the revision of its manifest.
 * - [bundle]: the name of the bundle in a server that hosts more than one bundle, or null if the signer did not name one.
 * - [input] and [data]: the SHA-256 of the canonical JSON form of the input and of the data that the query got.
 * - [principal]: the security principal of the system that sent the input, or null if the signer did not name one.
 * - [rego4kVersion]: the version of rego4k that evaluated the query. A fix in rego4k can change an output.
 * - [calledImpureBuiltin]: true if the query called an impure builtin (see `Builtin.Impure`). Then nobody can
 *   reproduce the output from the policy, the input, the data and the provided values.
 * - [signedInput]: the input as an upstream system signed it, or null. The signed input is for the same input digest and
 *   the same entrypoint. [of] does not read it: only a [DecisionVerifier] that trusts the upstreams verifies it.
 *
 * A signed decision is an in-toto Statement v1 (see [Statement]). Its subject is the input, and its predicate has the
 * type [PREDICATE_TYPE]:
 * ```
 * {"_type": "https://in-toto.io/Statement/v1",
 *  "subject": [{"name": "input", "digest": {"sha256": "5e8f..."}}],
 *  "predicateType": "https://rego4k.dev/decision/v1",
 *  "predicate": {"entrypoint": "authz/allow", "output": true, "timestamp": "2026-12-01T10:00:00Z",
 *                "provided": {"time": "2026-12-01T10:00:00Z", "zoneData": "2026e"},
 *                "policy": {"sha256": "9a1c...", "bundle": "billing"}, "data": {"sha256": "44136..."},
 *                "principal": {"issuer": "https://login.example.com", "subject": "billing"},
 *                "rego4kVersion": "0.1.0", "calledImpureBuiltin": false,
 *                "signedInput": {"payloadType": "application/vnd.in-toto+json", "payload": "eyJfdHlwZSI6...", "signatures": [...]}}}
 * ```
 * A [Query.Text] has the key `query` in place of `entrypoint`. An undefined output has no key `output`. A decision
 * with no principal has no key `principal`, a decision with no signed input has no key `signedInput`, and a decision
 * with no bundle name has no key `bundle` in `policy`. The object `provided` has a key only for each value that the
 * query read.
 *
 * The predicate type ends with the version of the format. A change that a verifier of the old version cannot read gets
 * a new version. This verifier rejects a statement whose predicate type is not [PREDICATE_TYPE].
 */
data class Decision(
    val query: Query,
    val output: Value?,
    val timestamp: Instant,
    val provided: ProvidedValues,
    val policy: Sha256,
    val bundle: BundleName?,
    val input: Sha256,
    val data: Sha256,
    val principal: Principal?,
    val rego4kVersion: String,
    val calledImpureBuiltin: Boolean,
    val signedInput: SignedInput? = null,
) {
    /** The in-toto Statement of the decision. A signer signs it. */
    fun statement(): Statement {
        val predicate = listOfNotNull(
            when (query) {
                is Query.Entrypoint -> "entrypoint" to Str(query.path)
                is Query.Text -> "query" to Str(query.source)
            },
            output?.let { "output" to it },
            "timestamp" to Str(timestamp.toString()),
            "provided" to ProvidedJson.write(provided),
            "policy" to Obj.of("sha256" to Str(policy.hex), *listOfNotNull(bundle?.let { "bundle" to Str(it.value) }).toTypedArray()),
            "data" to Obj.of("sha256" to Str(data.hex)),
            principal?.let { "principal" to Obj.of("issuer" to Str(it.issuer), "subject" to Str(it.subject)) },
            "rego4kVersion" to Str(rego4kVersion),
            "calledImpureBuiltin" to Bool(calledImpureBuiltin),
            signedInput?.let { SIGNED_INPUT to JsonReader.parse(it.envelope) },
        )
        return Statement(listOf(Statement.Subject(INPUT, input.hex)), PREDICATE_TYPE, Obj.of(*predicate.toTypedArray()))
    }

    companion object {
        /** The type of the predicate of a decision in an in-toto Statement. */
        const val PREDICATE_TYPE = "https://rego4k.dev/decision/v1"

        /** The name of the subject of a decision: the input. */
        private const val INPUT = "input"

        /** The key of the predicate that holds the DSSE envelope of the signed input. */
        internal const val SIGNED_INPUT = "signedInput"

        /** The decision in [statement]. If the statement does not hold a decision, this function throws a [DecisionException]. */
        fun of(statement: Statement): Decision {
            if (statement.predicateType != PREDICATE_TYPE) throw DecisionException("the predicate type is not $PREDICATE_TYPE")
            val input = statement.subject.singleOrNull { it.name == INPUT } ?: throw DecisionException("the statement has no subject $INPUT")
            val p = statement.predicate
            val query = (p["entrypoint"] as? Str)?.let { Query.Entrypoint(it.value) }
                ?: (p["query"] as? Str)?.let { Query.Text(it.value) }
                ?: throw DecisionException("the predicate has no string entrypoint or query")
            val timestamp = timestamp(string(p, "timestamp"))
            val calledImpureBuiltin = p["calledImpureBuiltin"] as? Bool ?: throw DecisionException("the predicate has no boolean calledImpureBuiltin")
            return Decision(
                query, p["output"], timestamp, provided(p), Sha256(sha256(p, "policy")), bundle(p), Sha256(input.sha256), Sha256(sha256(p, "data")), principal(p),
                string(p, "rego4kVersion"), calledImpureBuiltin.value,
            )
        }

        private fun timestamp(text: String): Instant = try {
            Instant.parse(text)
        } catch (e: DateTimeException) {
            throw DecisionException("the timestamp of the predicate is not an RFC 3339 timestamp", e)
        }

        private fun provided(predicate: Obj): ProvidedValues =
            ProvidedJson.read(predicate["provided"] as? Obj ?: throw DecisionException("the predicate has no object provided"))

        private fun bundle(predicate: Obj): BundleName? {
            val name = (predicate["policy"] as? Obj)?.get("bundle") ?: return null
            return try {
                BundleName((name as? Str)?.value ?: throw DecisionException("the bundle of the policy of the predicate is not a string"))
            } catch (e: IllegalArgumentException) {
                throw DecisionException("the bundle of the policy of the predicate is not a bundle name", e)
            }
        }

        private fun principal(predicate: Obj): Principal? {
            val principal = predicate["principal"] ?: return null
            val issuer = ((principal as? Obj)?.get("issuer") as? Str)?.value
            val subject = ((principal as? Obj)?.get("subject") as? Str)?.value
            if (issuer == null || subject == null) throw DecisionException("the principal of the predicate has no string issuer and subject")
            return Principal(issuer, subject)
        }

        private fun string(predicate: Obj, name: String): String =
            (predicate[name] as? Str)?.value ?: throw DecisionException("the predicate has no string $name")

        private fun sha256(predicate: Obj, name: String): String =
            ((predicate[name] as? Obj)?.get("sha256") as? Str)?.value ?: throw DecisionException("the predicate has no sha256 digest of the $name")
    }
}
