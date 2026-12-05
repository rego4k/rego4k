package rego4k.signing.verifier.reads

import rego4k.encodings.JsonReader
import rego4k.signing.encodings.CanonicalJson
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.errors.DecisionException
import rego4k.sources.reads.Aspect
import rego4k.sources.reads.Read
import rego4k.values.*

/**
 * One read of a lazy input in a signed decision (see `Read`): the [root], the [path] and the [aspect], with the [sha256]
 * of the canonical JSON of the value of the read, and the [value] if the decision includes it. An absent read has
 * neither. The value has its JSON form, so a set is an array.
 * ```
 * {"root": "input", "path": ["user", "name"], "aspect": "value", "sha256": "2bd8...", "value": "alice"}
 * ```
 */
data class SignedRead(val root: String, val path: List<Value>, val aspect: Aspect, val sha256: Sha256?, val value: Value?, val recovered: Boolean) {
    /** The JSON object of this read, with its value if [withValue] is true. */
    fun json(withValue: Boolean): Obj = Obj.of(
        *listOfNotNull(
            "root" to Str(root),
            "path" to Arr(path),
            "aspect" to Str(aspect.name.lowercase()),
            sha256?.let { "sha256" to Str(it.hex) },
            value?.takeIf { withValue }?.let { "value" to it },
            ("recovered" to Bool.TRUE).takeIf { recovered },
        ).toTypedArray(),
    )

    /** The read of core, for example to build the part of the input that a policy read (see `document`). */
    fun read(): Read = Read(root, path, aspect, if (aspect == Aspect.KEYS) (value as? Arr)?.let { SetV(it.items) } else value, recovered)

    companion object {
        /** The signed form of [read]. It holds the value only if [withValue] is true. */
        fun of(read: Read, withValue: Boolean): SignedRead {
            val json = read.value?.let { JsonReader.parse(CanonicalJson.write(it)) }
            return SignedRead(read.root, read.path, read.aspect, json?.let(Sha256::of), json?.takeIf { withValue }, read.recovered)
        }

        /**
         * The read in [json]. If it does not have the form of a read, or if the SHA-256 of its value is not its [sha256],
         * this function throws a [DecisionException].
         */
        fun of(json: Value): SignedRead {
            val obj = json as? Obj ?: throw DecisionException("a read of the predicate is not an object")
            val aspect = (obj["aspect"] as? Str)?.value?.let { name -> Aspect.entries.firstOrNull { it.name.lowercase() == name } }
                ?: throw DecisionException("a read of the predicate has no aspect")
            val read = SignedRead(
                (obj["root"] as? Str)?.value ?: throw DecisionException("a read of the predicate has no string root"),
                (obj["path"] as? Arr)?.items ?: throw DecisionException("a read of the predicate has no array path"),
                aspect,
                obj["sha256"]?.let { Sha256((it as? Str)?.value ?: throw DecisionException("the sha256 of a read is not a string")) },
                obj["value"],
                obj["recovered"] == Bool.TRUE,
            )
            if ((read.sha256 == null) != (aspect == Aspect.ABSENT)) throw DecisionException("a read has a sha256 if and only if it is not absent")
            if (read.value != null && Sha256.of(read.value) != read.sha256) throw DecisionException("the SHA-256 of the value of a read is not its sha256")
            return read
        }

        /** The digest of the subject `reads` of a decision: the SHA-256 of the canonical JSON of the [reads] without their values. */
        fun digest(reads: List<SignedRead>): Sha256 = Sha256.of(Arr(reads.map { it.json(withValue = false) }))
    }
}
