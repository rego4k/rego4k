package rego4k.signing.verifier

import rego4k.builtins.contexts.ProvidedValues
import rego4k.signing.verifier.bundles.BundleName
import rego4k.signing.verifier.encodings.ProvidedJson
import rego4k.encodings.JsonReader
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.inclusions.CallsJson
import rego4k.signing.verifier.inclusions.IncludedValues
import rego4k.signing.verifier.inclusions.PolicySource
import rego4k.signing.verifier.inputs.SignedInput
import rego4k.signing.verifier.reads.SignedRead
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
 * - [policy]: the hash of the bundle (see `Bundle.hash`), with the revision of its manifest. It covers all the files
 *   of the bundle, also the data files.
 * - [bundle]: the name of the bundle in a server that hosts more than one bundle, or null if the signer did not name one.
 * - [policySource]: the SHA-256 of the source of the policy, the `.rego` files and the `.manifest` (see [PolicySource]).
 * - [input] and [data]: the SHA-256 of the canonical JSON form of the input and of the data that the query got. With a
 *   lazy input, [input] is the digest of the [reads] (see [SignedRead.digest]).
 * - [principal]: the security principal of the system that sent the input, or null if the signer did not name one.
 * - [rego4kVersion]: the version of rego4k that evaluated the query. A fix in rego4k can change an output.
 * - [calledImpureBuiltin]: true if the query called an impure builtin (see `Builtin.Impure`). Then a reader can
 *   reproduce the output only if the decision includes the record of the calls (`IncludedValues.calls`).
 * - [reads]: the parts of a lazy input that the query read, or null for a plain input (see `Prepared.recorded`).
 * - [signedInput]: the input as an upstream system signed it, or null. The signed input is for the same input digest and
 *   the same entrypoint. [of] does not read it: only a [DecisionVerifier] that trusts the upstreams verifies it.
 * - [included]: the values of the input, the data and the policy source that the decision includes next to their
 *   SHA-256. By default, a decision includes no values.
 *
 * A signed decision is an in-toto Statement v1 (see [Statement]). Its subject is the input, and its predicate has the
 * type [PREDICATE_TYPE]:
 * ```
 * {"_type": "https://in-toto.io/Statement/v1",
 *  "subject": [{"name": "input", "digest": {"sha256": "5e8f..."}}],
 *  "predicateType": "https://rego4k.dev/decision/v3",
 *  "predicate": {"entrypoint": "authz/allow", "output": true, "timestamp": "2026-12-01T10:00:00Z",
 *                "provided": {"time": "2026-12-01T10:00:00Z", "zoneData": "2026e"},
 *                "input": {"value": {"user": "alice"}},
 *                "policy": {"sha256": "9a1c...", "bundle": "billing",
 *                           "source": {"sha256": "c3f0...", "files": {".manifest": "{...}", "authz/policy.rego": "package authz..."}}},
 *                "data": {"sha256": "44136...", "value": {"admins": ["alice"]}},
 *                "principal": {"issuer": "https://login.example.com", "subject": "billing"},
 *                "rego4kVersion": "0.1.0", "calledImpureBuiltin": false,
 *                "signedInput": {"payloadType": "application/vnd.in-toto+json", "payload": "eyJfdHlwZSI6...", "signatures": [...]}}}
 * ```
 * A [Query.Text] has the key `query` in place of `entrypoint`. An undefined output has no key `output`. A decision
 * with no principal has no key `principal`, a decision with no signed input has no key `signedInput`, and a decision
 * with no bundle name has no key `bundle` in `policy`. The object `provided` has a key only for each value that the
 * query read. A decision that does not include the input has no key `input`, a decision that does not include the
 * data has no key `value` in `data`, and a decision that does not include the policy source has no key `files` in
 * `source`.
 *
 * The predicate type ends with the version of the format. A change that a verifier of the old version cannot read gets
 * a new version. This verifier rejects a statement whose predicate type is not [PREDICATE_TYPE].
 */
data class Decision @JvmOverloads constructor(
    val query: Query,
    val output: Value?,
    val timestamp: Instant,
    val provided: ProvidedValues,
    val policy: Sha256,
    val bundle: BundleName?,
    val policySource: Sha256,
    val input: Sha256,
    val data: Sha256,
    val principal: Principal?,
    val rego4kVersion: String,
    val calledImpureBuiltin: Boolean,
    val signedInput: SignedInput? = null,
    val included: IncludedValues = IncludedValues(),
    val reads: List<SignedRead>? = null,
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
            included.input?.let { INPUT to Obj.of(VALUE to it) },
            "policy" to Obj.of(
                *listOfNotNull(
                    SHA256 to Str(policy.hex),
                    bundle?.let { "bundle" to Str(it.value) },
                    SOURCE to Obj.of(*listOfNotNull(SHA256 to Str(policySource.hex), included.policySource?.let { FILES to it.json() }).toTypedArray()),
                ).toTypedArray(),
            ),
            "data" to Obj.of(*listOfNotNull(SHA256 to Str(data.hex), included.data?.let { VALUE to it }).toTypedArray()),
            principal?.let { "principal" to Obj.of("issuer" to Str(it.issuer), "subject" to Str(it.subject)) },
            "rego4kVersion" to Str(rego4kVersion),
            "calledImpureBuiltin" to Bool(calledImpureBuiltin),
            signedInput?.let { SIGNED_INPUT to JsonReader.parse(it.envelope) },
            reads?.let { READS to Arr(it.map { read -> read.json(withValue = true) }) },
            included.calls?.let { CALLS to CallsJson.write(it) },
        )
        return Statement(listOf(Statement.Subject(if (reads == null) INPUT else READS, input.hex)), PREDICATE_TYPE, Obj.of(*predicate.toTypedArray()))
    }

    companion object {
        /** The type of the predicate of a decision in an in-toto Statement. */
        const val PREDICATE_TYPE = "https://rego4k.dev/decision/v3"

        /** The name of the subject of a decision, and the key of the predicate that holds the included input. */
        private const val INPUT = "input"

        private const val SHA256 = "sha256"
        private const val VALUE = "value"
        private const val SOURCE = "source"
        private const val FILES = "files"

        /** The name of the subject of a decision with a lazy input, and the key of the predicate that holds the reads. */
        private const val READS = "reads"

        /** The key of the predicate that holds the record of the calls of impure builtins. */
        private const val CALLS = "calls"

        /** The key of the predicate that holds the DSSE envelope of the signed input. */
        internal const val SIGNED_INPUT = "signedInput"

        /**
         * The decision in [statement]. If the statement does not hold a decision, or if the SHA-256 of an included value
         * is not the SHA-256 of its item in the decision, this function throws a [DecisionException].
         */
        fun of(statement: Statement): Decision {
            if (statement.predicateType != PREDICATE_TYPE) throw DecisionException("the predicate type is not $PREDICATE_TYPE")
            val p = statement.predicate
            val reads = p[READS]?.let { (it as? Arr)?.items?.map(SignedRead::of) ?: throw DecisionException("the reads of the predicate are not an array") }
            val subject = if (reads == null) INPUT else READS
            val input = statement.subject.singleOrNull { it.name == subject } ?: throw DecisionException("the statement has no subject $subject")
            if (reads != null && SignedRead.digest(reads).hex != input.sha256) throw DecisionException("the digest of the reads is not the digest of the subject $READS")
            val query = (p["entrypoint"] as? Str)?.let { Query.Entrypoint(it.value) }
                ?: (p["query"] as? Str)?.let { Query.Text(it.value) }
                ?: throw DecisionException("the predicate has no string entrypoint or query")
            val timestamp = timestamp(string(p, "timestamp"))
            val calledImpureBuiltin = p["calledImpureBuiltin"] as? Bool ?: throw DecisionException("the predicate has no boolean calledImpureBuiltin")
            val source = (p["policy"] as? Obj)?.get(SOURCE) as? Obj ?: throw DecisionException("the policy of the predicate has no object source")
            val decision = Decision(
                query, p["output"], timestamp, provided(p), Sha256(sha256(p, "policy")), bundle(p), Sha256(digest(source, "policy source")),
                Sha256(input.sha256), Sha256(sha256(p, "data")), principal(p), string(p, "rego4kVersion"), calledImpureBuiltin.value,
                included = included(p, source), reads = reads,
            )
            decision.checkIncluded()
            return decision
        }

        /** The values that the [predicate] includes. The [source] is the object `source` of its policy. */
        private fun included(predicate: Obj, source: Obj): IncludedValues {
            val input = predicate[INPUT]?.let { (it as? Obj)?.get(VALUE) ?: throw DecisionException("the input of the predicate has no value") }
            val files = source[FILES]?.let { PolicySource.of(it) ?: throw DecisionException("the files of the policy source of the predicate are not an object of strings") }
            return IncludedValues(input, (predicate["data"] as? Obj)?.get(VALUE), files, predicate[CALLS]?.let(CallsJson::read))
        }

        /** Checks that the SHA-256 of each included value is the SHA-256 of its item. */
        private fun Decision.checkIncluded() {
            included.input?.let { if (Sha256.of(it) != input) throw DecisionException("the SHA-256 of the included input is not the digest of the subject $INPUT") }
            included.data?.let { if (Sha256.of(it) != data) throw DecisionException("the SHA-256 of the included data is not the SHA-256 of the data") }
            included.policySource?.let { if (it.sha256 != policySource) throw DecisionException("the SHA-256 of the included policy source is not the SHA-256 of the policy source") }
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
            digest(predicate[name] as? Obj ?: throw DecisionException("the predicate has no sha256 digest of the $name"), name)

        /** The digest `sha256` of the object of the [item] with the [name]. */
        private fun digest(item: Obj, name: String): String =
            (item[SHA256] as? Str)?.value ?: throw DecisionException("the predicate has no sha256 digest of the $name")
    }
}
