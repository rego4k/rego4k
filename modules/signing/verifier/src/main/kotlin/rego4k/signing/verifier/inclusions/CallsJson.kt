package rego4k.signing.verifier.inclusions

import rego4k.builtins.calls.Outcome
import rego4k.builtins.calls.RecordedCall
import rego4k.encodings.JsonReader
import rego4k.signing.encodings.CanonicalJson
import rego4k.signing.verifier.errors.DecisionException
import rego4k.values.*

/**
 * The JSON form of a record of impure calls in a signed decision. Each value has its JSON form, so a set is an array:
 * ```
 * [{"builtin": "http.send", "args": [{"method": "GET", "url": "https://users.example.com/alice"}],
 *   "outcome": {"value": {"status_code": 200, "body": {"admin": true}, ...}}},
 *  {"builtin": "rand.intn", "args": [10], "outcome": {"value": 7}},
 *  {"builtin": "http.send", "args": [...], "outcome": {"failed": {"typeError": false}}},
 *  {"builtin": "uuid.rfc4122", "args": [], "outcome": {"undefined": true}}]
 * ```
 */
object CallsJson {
    fun write(calls: List<RecordedCall>): Arr = Arr(
        calls.map { call ->
            val outcome = when (val o = call.outcome) {
                is Outcome.Result -> Obj.of("value" to json(o.value))
                Outcome.Undefined -> Obj.of("undefined" to Bool.TRUE)
                is Outcome.Failed -> Obj.of("failed" to Obj.of("typeError" to Bool(o.isTypeError)))
            }
            Obj.of("builtin" to Str(call.builtin), "args" to Arr(call.args.map(::json)), "outcome" to outcome)
        },
    )

    /** The calls in [json]. If it does not have their form, this function throws a [DecisionException]. */
    fun read(json: Value): List<RecordedCall> = (json as? Arr ?: throw DecisionException("the calls of the predicate are not an array")).items.map { item ->
        val call = item as? Obj ?: throw DecisionException("a call of the predicate is not an object")
        val builtin = (call["builtin"] as? Str)?.value ?: throw DecisionException("a call of the predicate has no string builtin")
        val args = (call["args"] as? Arr)?.items ?: throw DecisionException("the call of $builtin has no array args")
        val outcome = call["outcome"] as? Obj ?: throw DecisionException("the call of $builtin has no object outcome")
        RecordedCall(
            builtin, args,
            when {
                Str("value") in outcome -> Outcome.Result(outcome["value"]!!)
                outcome["undefined"] == Bool.TRUE -> Outcome.Undefined
                outcome["failed"] is Obj -> Outcome.Failed((outcome["failed"] as Obj)["typeError"] == Bool.TRUE)
                else -> throw DecisionException("the outcome of the call of $builtin has no value, undefined or failed")
            },
        )
    }

    /** The JSON form of [value], as a verifier reads it. */
    private fun json(value: Value): Value = JsonReader.parse(CanonicalJson.write(value))
}
