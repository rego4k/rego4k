package rego4k.signing.signer

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.bundles.BundleName
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.inputs.SignedInput
import rego4k.builtins.calls.CallFilter
import rego4k.builtins.calls.CallRecorder
import rego4k.builtins.contexts.ImpureCalls
import rego4k.signing.verifier.Decision
import rego4k.sources.Source
import rego4k.values.Value
import rego4k.encodings.JsonReader
import rego4k.signing.encodings.CanonicalJson
import rego4k.signing.verifier.inclusions.IncludedValues
import rego4k.signing.verifier.inclusions.Inclusion

/**
 * Evaluates queries of the policy in [bundle], and signs each decision with [signingKey]. The signed decision is a DSSE
 * envelope that holds an in-toto Statement v1 (see `Decision`). Its signature has the key ID and the certificate chain
 * of the signing key.
 * [rego] compiles the bundle one time, and gives the provided values of each query: the time from its `InstantSource`,
 * its local zone and its runtime. The decision records the provided values that the query read.
 *
 * If [pure] is true, the signer does not sign a decision whose query called an impure builtin, unless the decision
 * holds a complete record of the calls. It throws a [DecisionException]. A `Rego` with `pure = true` has no impure builtins.
 *
 * If [recordCalls] is true, the signer records the calls of impure builtins of each query with a `CallRecorder`: the
 * filter of [callFilters] for the name of a builtin, or the filter of the builtin. The policy then gets only what the
 * record holds, also when a decision does not include the record. Thus a caller cannot change what the policy sees
 * with [Inclusion.CALLS]. A decision includes the record if [sign] gets [Inclusion.CALLS], and if each call was recorded.
 * If [bundleName] is not null, each decision names the bundle, for example in a server that hosts more than one bundle.
 *
 * A decision always has the SHA-256 of the input, of the data and of the policy. The argument `include` of [sign]
 * also includes the values of these items (see [Inclusion]). The data can hold secrets: include it only if each reader
 * of the decision can see the data.
 *
 * ```
 * val key = SigningKey("decisions-2026", Key(File("private_key.pem").readText(), SignatureAlgorithm.ES256), File("chain.pem").readText())
 * val signer = DecisionSigner(bundle, Rego.standard(Re2Engine), key)
 * val signed = signer.sign(Query.Entrypoint("authz/allow"), input, bundle.data(rego), Principal("https://login.example.com", "billing"))
 * if (signed.decision.output == Bool.TRUE) audit.write(signed.envelope)
 * val withValues = signer.sign(Query.Entrypoint("authz/allow"), input, data, principal, include = setOf(Inclusion.INPUT, Inclusion.POLICY))
 * ```
 */
class DecisionSigner(
    bundle: Bundle,
    private val rego: Rego,
    private val signingKey: SigningKey,
    private val pure: Boolean = false,
    private val bundleName: BundleName? = null,
    private val recordCalls: Boolean = false,
    private val callFilters: Map<String, CallFilter> = emptyMap(),
) {
    private val compiled = bundle.compile(rego)
    private val policy = bundle.policyHash()
    private val policySource = bundle.policySource()

    /**
     * Evaluates [query] with [input] and [data] at the time of [rego], and signs the decision. The decision names
     * the [principal] that sent the input, or no principal if it is null. It holds the [signedInput], if it is not null.
     * The caller verifies the signed input first (see `SignedInput.verify`). If the signed input is not for [input] and
     * [query], this function throws a [DecisionException].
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
            policySource = if (Inclusion.POLICY in include) policySource else null,
        )
        val recorder = recorder(include)
        val decision = compiled.decide(policy, bundleName, policySource.sha256, query, input, data, principal, rego.clock.instant(), rego.localZone, rego.runtime, recorder)
            .copy(signedInput = signedInput, included = included.withCalls(recorder, include))
        return signed(decision, recorder)
    }

    /**
     * Evaluates [query] with the lazy [input] (see `Prepared.recorded`) and [data] at the time of [rego], and signs the
     * decision. The query reads only the parts of the input that it needs, and the decision holds these reads, with the
     * digest of the reads as its subject `reads`. With [Inclusion.INPUT] in [include], each read holds its value too, so
     * the decision can be reproduced without the input. The other items of [include] are as for a plain input.
     */
    fun sign(query: Query, input: Source, data: Value, principal: Principal?, include: Set<Inclusion> = emptySet()): SignedDecision {
        val included = IncludedValues(
            data = if (Inclusion.DATA in include) json(data) else null,
            policySource = if (Inclusion.POLICY in include) policySource else null,
        )
        val recorder = recorder(include)
        val decision = compiled.decide(
            policy, bundleName, policySource.sha256, query, input, data, principal, rego.clock.instant(), rego.localZone, rego.runtime,
            withValues = Inclusion.INPUT in include, impureCalls = recorder,
        ).copy(included = included.withCalls(recorder, include))
        return signed(decision, recorder)
    }

    /** The recorder of the calls of one query, or [ImpureCalls.LIVE] if the signer records no calls. */
    private fun recorder(include: Set<Inclusion>): ImpureCalls {
        if (recordCalls) return CallRecorder(callFilters)
        require(Inclusion.CALLS !in include) { "the signer records no calls, so a decision cannot include them" }
        return ImpureCalls.LIVE
    }

    /** These values with the calls of [recorder], if [include] asks for them and the record is complete. */
    private fun IncludedValues.withCalls(recorder: ImpureCalls, include: Set<Inclusion>) =
        if (Inclusion.CALLS in include && recorder is CallRecorder && recorder.complete) copy(calls = recorder.calls.toList()) else this

    /** The signed [decision]. A read of a part that the record of a call does not hold stops the query, even if a builtin caught it. */
    private fun signed(decision: Decision, recorder: ImpureCalls): SignedDecision {
        (recorder as? CallRecorder)?.failure?.let { throw it }
        if (pure && decision.calledImpureBuiltin && decision.included.calls == null) {
            throw DecisionException("the query called an impure builtin, and a pure signer signs its decision only with a complete record of the calls")
        }
        return SignedDecision(decision, signingKey.sign(decision.statement()))
    }

    /** The JSON form of [value], as a verifier reads it from the statement. */
    private fun json(value: Value): Value = JsonReader.parse(CanonicalJson.write(value))
}
