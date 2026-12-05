package rego4k.signing.signer.policies

import rego4k.Rego
import rego4k.builtins.contexts.ImpureCalls
import rego4k.bundles.Bundle
import rego4k.bundles.hashing.RevisionHashTreatment
import rego4k.bundles.hashing.hash
import rego4k.encodings.JsonReader
import rego4k.signing.encodings.CanonicalJson
import rego4k.signing.verifier.Decision
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.bundles.BundleName
import rego4k.signing.verifier.reads.SignedRead
import rego4k.sources.Source
import rego4k.values.Value
import java.time.Instant
import java.time.ZoneId

/**
 * Evaluates [query] with [input] and [data] at [timestamp], with the [localZone] and the [runtime], and gives the
 * decision for [principal]. [policy] is the hash of the bundle of this policy, [bundle] is its name, if it has one, and
 * [policySource] is the SHA-256 of its source (see `PolicySource`). The decision includes no values. [impureCalls] makes
 * each call of an impure builtin, for example a `CallRecorder` or a `CallReplay`.
 * The principal and the name have no effect on the evaluation. The output is the JSON form of the value, so a set becomes an array, as in the signed statement.
 */
@JvmOverloads fun Rego.Policy.decide(
    policy: Sha256, bundle: BundleName?, policySource: Sha256, query: Query, input: Value, data: Value, principal: Principal?,
    timestamp: Instant = rego.clock.instant(), localZone: ZoneId = rego.localZone, runtime: Value = rego.runtime,
    impureCalls: ImpureCalls = ImpureCalls.LIVE,
): Decision {
    val result = prepare(query.source).result(input, data, timestamp = timestamp, localZone = localZone, runtime = runtime, impureCalls = impureCalls)
    val output = query.output(result.solutions)?.let { JsonReader.parse(CanonicalJson.write(it)) }
    return Decision(query, output, timestamp, result.provided, policy, bundle, policySource, Sha256.of(input), Sha256.of(data), principal, REGO4K_VERSION, result.calledImpureBuiltin)
}

/**
 * Evaluates [query] as [decide] does, with a lazy [input] that the query reads one part at a time (see
 * `Prepared.recorded`). The decision has the [reads] of the input, with their values if [withValues] is true. The
 * subject of the decision is `reads`, with the digest of the reads.
 */
@JvmOverloads fun Rego.Policy.decide(
    policy: Sha256, bundle: BundleName?, policySource: Sha256, query: Query, input: Source?, data: Value, principal: Principal?,
    timestamp: Instant = rego.clock.instant(), localZone: ZoneId = rego.localZone, runtime: Value = rego.runtime,
    withValues: Boolean, impureCalls: ImpureCalls = ImpureCalls.LIVE,
): Decision {
    val prepared = prepare(query.source)
    val recorded = prepared.recorded(input, data) { lazyInput, lazyData -> prepared.result(lazyInput, lazyData, timestamp = timestamp, localZone = localZone, runtime = runtime, impureCalls = impureCalls) }
    val result = recorded.result
    val output = query.output(result.solutions)?.let { JsonReader.parse(CanonicalJson.write(it)) }
    val reads = recorded.reads.compact().filter { it.root == "input" }.map { SignedRead.of(it, withValues) }
    return Decision(
        query, output, timestamp, result.provided, policy, bundle, policySource, SignedRead.digest(reads), Sha256.of(data), principal, REGO4K_VERSION,
        result.calledImpureBuiltin, reads = reads,
    )
}

/** The hash of this bundle as the policy of a decision: `Bundle.hash` with the revision of the manifest. */
fun Bundle.policyHash(): Sha256 = Sha256(hash(RevisionHashTreatment.INCLUDED).hex)
