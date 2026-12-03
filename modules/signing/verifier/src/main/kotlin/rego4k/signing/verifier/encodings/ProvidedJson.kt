package rego4k.signing.verifier.encodings

import rego4k.builtins.contexts.ProvidedValues
import rego4k.signing.verifier.errors.DecisionException
import rego4k.values.*
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId

/**
 * The JSON form of the provided values that a query read. A signed decision has it in `provided`, and `rego4k-server-policies`
 * gives it in a response with `provided=true`. The object has a key only for each value that the query read:
 * ```
 * {"time": "2026-12-01T10:00:00Z", "zoneData": "2026e", "localZone": "Asia/Tokyo", "runtime": {"version": "1.0"}}
 * ```
 */
object ProvidedJson {
    /** The JSON object of [provided]. */
    fun write(provided: ProvidedValues): Obj = Obj.of(
        *listOfNotNull(
            provided.time?.let { "time" to Str(it.toString()) },
            provided.zoneData?.let { "zoneData" to Str(it) },
            provided.localZone?.let { "localZone" to Str(it.id) },
            provided.runtime?.let { "runtime" to it },
        ).toTypedArray(),
    )

    /** The provided values in [json]. If a value does not have its form, this function throws a [DecisionException]. */
    fun read(json: Obj): ProvidedValues {
        fun string(name: String): String? = json[name]?.let { (it as? Str)?.value ?: throw DecisionException("the provided $name is not a string") }
        val time = string("time")?.let {
            try { Instant.parse(it) } catch (e: DateTimeException) { throw DecisionException("the provided time is not an RFC 3339 timestamp", e) }
        }
        val localZone = string("localZone")?.let {
            try { ZoneId.of(it) } catch (e: DateTimeException) { throw DecisionException("the provided localZone is not a zone", e) }
        }
        return ProvidedValues(time, string("zoneData"), localZone, json["runtime"])
    }
}
