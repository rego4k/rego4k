package rego4k.examples.signeddecisions

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.examples.docs.signing.certificates
import rego4k.provided.stdlib
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.signer.DecisionSigner
import rego4k.signing.signer.SigningKey
import rego4k.signing.signer.reproduce
import rego4k.signing.verifier.Decision
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Trust
import rego4k.stdlib.stdlib
import rego4k.values.Obj
import rego4k.values.Str
import java.time.Instant
import java.time.InstantSource
import kotlin.io.path.readText
import rego4k.re2.Re2Engine

/** The engine of the signed decisions: the test certificates are valid from 2026 to 2036, so the clock is in 2026. */
val signingRego: Rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib, clock = InstantSource.fixed(Instant.parse("2026-12-01T10:00:00Z")))

/** The bundle of the signed decisions: `authz/allow` is true after 8 in London. */
val signingBundle: Bundle = Bundle.of(
    listOf("authz/policy.rego" to "package authz\n\nallow if time.clock([time.now_ns(), \"Europe/London\"])[0] >= 8\n".toByteArray()),
)

/** The leaf key of the test certificates, as the key that signs the decisions. */
fun signingKey(): SigningKey = SigningKey(
    "decisions-2026",
    Key(certificates.resolve("leaf.key").readText(), SignatureAlgorithm.ES256),
    certificates.resolve("leaf.pem").readText() + certificates.resolve("intermediate.pem").readText(),
)

/** A decision for alice, signed with the leaf key, then verified with the root certificate and reproduced. */
fun signAndVerify(): Decision {
    val privateKey = certificates.resolve("leaf.key").readText()
    val certificateChain = certificates.resolve("leaf.pem").readText() + certificates.resolve("intermediate.pem").readText()
    val authorityCertificate = certificates.resolve("root.pem").readText()
    val rego = signingRego
    val bundle = signingBundle
    val input = Obj.of("user" to Str("alice"))
    val data = Obj.EMPTY
    val issuer = "https://login.example.com"
    val subject = "billing"
    // example sign-and-verify
    val key = SigningKey(
        "decisions-2026",
        Key(privateKey, SignatureAlgorithm.ES256),
        certificateChain
    )
    val signed = DecisionSigner(bundle, rego, key).sign(
        Query.Entrypoint("authz/allow"),
        input,
        data,
        Principal(issuer, subject)
    )
    val decision = DecisionVerifier(
        Trust.Authorities(authorityCertificate, SignatureAlgorithm.ES256)
    ).verify(signed.envelope)
    // evaluates the query again with the provided values of the decision
    decision.reproduce(bundle, rego, input, data)
    // example end
    return decision
}
