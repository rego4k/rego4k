package rego4k.signing.verifier.statements

import rego4k.signing.verifier.errors.DecisionException
import rego4k.encodings.JsonReader
import rego4k.values.*

/**
 * An in-toto Statement v1 (https://github.com/in-toto/attestation/blob/main/spec/v1/statement.md): a [predicate] of the
 * type [predicateType] about each [subject]. A subject is an artifact with its SHA-256 digest:
 * ```
 * {"_type": "https://in-toto.io/Statement/v1",
 *  "subject": [{"name": "input", "digest": {"sha256": "5e8f..."}}],
 *  "predicateType": "https://github.com/savagematt/rego4k/decision/v2",
 *  "predicate": {...}}
 * ```
 */
class Statement(val subject: List<Subject>, val predicateType: String, val predicate: Obj) {
    /** An artifact: its [name], and the hex form of its SHA-256 digest. */
    class Subject(val name: String, val sha256: String)

    fun toValue(): Obj = Obj.of(
        "_type" to Str(TYPE),
        "subject" to Arr(subject.map { Obj.of("name" to Str(it.name), "digest" to Obj.of("sha256" to Str(it.sha256))) }),
        "predicateType" to Str(predicateType),
        "predicate" to predicate,
    )

    companion object {
        /** The value of `_type` in each statement of version 1. */
        const val TYPE = "https://in-toto.io/Statement/v1"

        /** The media type of a statement as the payload of a DSSE envelope. */
        const val PAYLOAD_TYPE = "application/vnd.in-toto+json"

        /** The statement in the JSON [text]. If the text is not an in-toto Statement v1, this function throws a [DecisionException]. */
        fun parse(text: String): Statement {
            val json = try {
                JsonReader.parse(text)
            } catch (e: JsonReader.JsonError) {
                throw DecisionException("the statement is not valid JSON: ${e.message}", e)
            }
            val statement = json as? Obj ?: throw DecisionException("the statement is not a JSON object")
            if (statement["_type"] != Str(TYPE)) throw DecisionException("the statement is not an in-toto Statement v1")
            val subject = statement["subject"] as? Arr ?: throw DecisionException("the statement has no array subject")
            return Statement(
                subject.map { s ->
                    val name = ((s as? Obj)?.get("name") as? Str)?.value ?: throw DecisionException("a subject of the statement has no string name")
                    val sha256 = ((s["digest"] as? Obj)?.get("sha256") as? Str)?.value ?: throw DecisionException("the subject $name has no sha256 digest")
                    Subject(name, sha256)
                },
                (statement["predicateType"] as? Str)?.value ?: throw DecisionException("the statement has no string predicateType"),
                statement["predicate"] as? Obj ?: throw DecisionException("the statement has no object predicate"),
            )
        }
    }
}
