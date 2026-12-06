package rego4k.signing.signer

import rego4k.builtins.calls.CallRecorder
import rego4k.builtins.calls.HiddenKeys
import rego4k.builtins.contexts.ImpureCalls
import rego4k.encodings.JsonReader
import rego4k.errors.RegoException
import rego4k.signing.encodings.CanonicalJson
import rego4k.signing.signer.policies.CompiledBundle
import rego4k.signing.signer.policies.decide
import rego4k.signing.verifier.Decision
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.inclusions.IncludedValues
import rego4k.signing.verifier.inclusions.Inclusion
import rego4k.signing.verifier.inputs.SignedInput
import rego4k.signing.verifier.statements.Statement
import rego4k.sources.Source
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * Evaluates queries of the compiled policy in [bundle], and signs each decision with [sign]. Create one through
 * [Signing] to compile a bundle one time and reuse one engine and one key for more than one bundle.
 *
 * The signed decision is a DSSE envelope that holds an in-toto Statement v1 (see `Decision`). Each query gets the
 * provided values from its compiled policy and [runtime], and the decision records the provided values that it read.
 *
 * [settings] controls impure builtins, call records and the allowed keys of `opa.runtime` (see [SigningSettings]).
 * If [CompiledBundle.name] is not null, each decision names the bundle, for example in a server that hosts more than
 * one bundle.
 *
 * A decision always has the SHA-256 of the input, of the data and of the policy. The argument `include` of [sign]
 * also includes the values of these items (see [Inclusion]). The data can hold secrets: include it only if each reader
 * of the decision can see the data.
 *
 * ```
 * val key = SigningKey("decisions-2026", Key(File("private_key.pem").readText(), SignatureAlgorithm.ES256), File("chain.pem").readText())
 * val signing = Signing(Rego.standard(Re2Engine), key)
 * val signer = signing.decision(bundle)
 * val signed = signer.sign(Query.Entrypoint("authz/allow"), input, bundle.data(rego), Principal("https://login.example.com", "billing"))
 * if (signed.decision.output == Bool.TRUE) audit.write(signed.envelope)
 * val withValues = signer.sign(Query.Entrypoint("authz/allow"), input, data, principal, include = setOf(Inclusion.INPUT, Inclusion.POLICY))
 * ```
 */
class DecisionSigner @JvmOverloads constructor(
    private val bundle: CompiledBundle,
    private val runtime: Value,
    private val sign: (Statement) -> String,
    private val settings: SigningSettings = SigningSettings(),
) {
    /**
     * Evaluates [query] with [input] and [data] at the time of the compiled policy, and signs the decision. The
     * decision names the [principal] that sent the input, or no principal if it is null. It holds the [signedInput],
     * if it is not null. The caller verifies the signed input first (see `SignedInput.verify`). If the signed input is
     * not for [input] and [query], this function throws a [DecisionException].
     *
     * The decision includes the value of each item of [include], next to its SHA-256: the input, the data or the source
     * of the policy. By default, it includes no values. The values have their JSON form, so a set becomes an array.
     */
    @JvmOverloads
    fun sign(query: Query, input: Value, data: Value, principal: Principal?, signedInput: SignedInput? = null, include: Set<Inclusion> = emptySet()): SignedDecision {
        signedInput?.checkFor(Sha256.of(input), query)
        val included = IncludedValues(
            input = if (Inclusion.INPUT in include) json(input) else null,
            data = if (Inclusion.DATA in include) json(data) else null,
            policySource = if (Inclusion.POLICY in include) bundle.policySource else null,
        )
        val recorder = recorder(include)
        val queryRuntime = SignerRuntime()
        val decision = bundle.compiled.decide(
            bundle.policy, bundle.name, bundle.policySource.sha256, query, input, data, principal,
            runtime = queryRuntime.value, impureCalls = recorder,
        ).copy(signedInput = signedInput, included = included.withCalls(recorder, include))
        return signed(decision, recorder, queryRuntime)
    }

    /**
     * Evaluates [query] with the lazy [input] (see `Prepared.recorded`) and [data] at the time of the compiled policy,
     * and signs the decision. The query reads only the parts of the input that it needs, and the decision holds these
     * reads, with the digest of the reads as its subject `reads`. With [Inclusion.INPUT] in [include], each read holds
     * its value too, so the decision can be reproduced without the input. The other items of [include] are as for a
     * plain input.
     */
    @JvmOverloads
    fun sign(query: Query, input: Source, data: Value, principal: Principal?, include: Set<Inclusion> = emptySet()): SignedDecision {
        val included = IncludedValues(
            data = if (Inclusion.DATA in include) json(data) else null,
            policySource = if (Inclusion.POLICY in include) bundle.policySource else null,
        )
        val recorder = recorder(include)
        val queryRuntime = SignerRuntime()
        val decision = bundle.compiled.decide(
            bundle.policy, bundle.name, bundle.policySource.sha256, query, input, data, principal,
            runtime = queryRuntime.value, withValues = Inclusion.INPUT in include, impureCalls = recorder,
        ).copy(included = included.withCalls(recorder, include))
        return signed(decision, recorder, queryRuntime)
    }

    /**
     * The runtime of one query: [runtime] with only the [SigningSettings.runtimeKeys], or the whole runtime with
     * [SigningSettings.dangerouslyRecordWholeRuntime]. It keeps the first read of a key that the query cannot read.
     */
    private inner class SignerRuntime {
        var failure: RegoException? = null
        val value: Value = runtime.let { value ->
            if (settings.dangerouslyRecordWholeRuntime || value !is Obj) value else HiddenKeys(value, settings.runtimeKeys.map(::Str).toSet()) { if (failure == null) failure = it }
        }
    }

    /** The recorder of the calls of one query, or [ImpureCalls.LIVE] if the signer records no calls. */
    private fun recorder(include: Set<Inclusion>): ImpureCalls {
        if (settings.recordCalls) return CallRecorder(settings.callFilters)
        require(Inclusion.CALLS !in include) { "the signer records no calls, so a decision cannot include them" }
        return ImpureCalls.LIVE
    }

    /** These values with the calls of [recorder], if [include] asks for them and the record is complete. */
    private fun IncludedValues.withCalls(recorder: ImpureCalls, include: Set<Inclusion>) =
        if (Inclusion.CALLS in include && recorder is CallRecorder && recorder.complete) copy(calls = recorder.calls.toList()) else this

    /** The signed [decision]. A read of a part that the record of a call does not hold stops the query, even if a builtin caught it. */
    private fun signed(decision: Decision, recorder: ImpureCalls, runtime: SignerRuntime): SignedDecision {
        (recorder as? CallRecorder)?.failure?.let { throw it }
        runtime.failure?.let { throw it }
        if (settings.pure && decision.calledImpureBuiltin && decision.included.calls == null) {
            throw DecisionException("the query called an impure builtin, and a pure signer signs its decision only with a complete record of the calls")
        }
        return SignedDecision(decision, sign(decision.statement()))
    }

    /** The JSON form of [value], as a verifier reads it from the statement. */
    private fun json(value: Value): Value = JsonReader.parse(CanonicalJson.write(value))
}
