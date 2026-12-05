package rego4k.examples.docs.signing

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.encodings.JsonReader
import rego4k.examples.policies
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.signer.Signing
import rego4k.signing.signer.InputSigner
import rego4k.signing.signer.SignedDecision
import rego4k.signing.signer.SigningKey
import rego4k.signing.signer.reproduce
import rego4k.signing.verifier.Decision
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.inputs.SignedInput
import rego4k.stdlib.stdlib
import rego4k.values.Obj
import rego4k.values.Value
import java.nio.file.Path
import java.time.InstantSource
import kotlin.io.path.readText
import rego4k.re2.Re2Engine

/**
 * The test certificates of `rego4k-signing-verifier`: a root, an intermediate authority and a leaf key. They are valid
 * from 2026 to 2036. Gradle runs the programs in the directory of the module.
 */
val certificates: Path = Path.of("../../modules/signing/verifier/src/test/kotlin/rego4k/signing/verifier/certificates")

/** The decision of the policies of the guides for [input], signed with the leaf key of the test certificates. */
fun signedDecision(input: Value, clock: InstantSource): SignedDecision {
    // example docs-signing-sign
    val rego = Rego(Builtins.Pure.stdlib(Re2Engine), clock = clock)
    val bundle = Bundle.read(policies)
    val key = SigningKey(
        "decisions-2026",
        Key(certificates.resolve("leaf.key").readText(), SignatureAlgorithm.ES256),
        // the chain
        certificates.resolve("leaf.pem").readText() +
            certificates.resolve("intermediate.pem").readText(),
    )
    val signing = Signing(rego, key)
    val signer = signing.decision(bundle)
    val signed = signer.sign(
        Query.Entrypoint("authz/allow"),
        input,
        bundle.data(rego),
        Principal("https://login.example.com", "billing"),
    )
    // example end
    return signed
}

/** Verifies the [envelope] with the root certificate, and evaluates its query again with the [input]. */
fun verifiedDecision(envelope: String, input: Value, clock: InstantSource): Decision {
    // example docs-signing-verify
    val verifier = DecisionVerifier(
        Trust.Authorities(
            certificates.resolve("root.pem").readText(),
            SignatureAlgorithm.ES256,
        ),
    )
    // the certificate chain and the signature, or a DecisionException
    val decision = verifier.verify(envelope)
    val rego = Rego(Builtins.Pure.stdlib(Re2Engine), clock = clock)
    val bundle = Bundle.read(policies)
    // the same output at the time of the decision
    decision.reproduce(bundle, rego, input, bundle.data(rego))
    // example end
    return decision
}

/** The body that an upstream system sends with an input that it signs, and the signed input as the server verifies it. */
fun signedInput(input: Value, clock: InstantSource): Pair<Obj, SignedInput> {
    val upstreamKey = SigningKey("billing-2026", Key(certificates.resolve("leaf.key").readText(), SignatureAlgorithm.ES256), null)
    val upstreamPublicKey = Key(certificates.resolve("leaf.pem").readText(), SignatureAlgorithm.ES256)
    // example docs-signing-input
    // the upstream system
    val envelope = InputSigner(upstreamKey, clock)
        .sign(Query.Entrypoint("authz/allow"), input)
    // POST /v1/signed/data/authz/allow
    val body = Obj.of("input" to input, "signedInput" to JsonReader.parse(envelope))
    // the server
    val verified = SignedInput.verify(
        envelope,
        Trust.Keys(mapOf("billing-2026" to upstreamPublicKey)),
    )
    // example end
    return body to verified
}
