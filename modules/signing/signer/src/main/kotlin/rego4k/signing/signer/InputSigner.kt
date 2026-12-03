package rego4k.signing.signer

import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.inputs.InputClaim
import rego4k.values.Value
import java.time.InstantSource
import java.util.UUID

/**
 * Signs the inputs of an upstream system with its [signingKey], so that a decision server can prove that the upstream
 * sent them. The [clock] gives the time of each signature. The signed input is a DSSE envelope that holds an in-toto
 * Statement v1 (see `InputClaim`).
 *
 * ```
 * val signer = InputSigner(SigningKey("billing-2026", Key(File("billing.key").readText(), SignatureAlgorithm.ES256), null))
 * val envelope = signer.sign(Query.Entrypoint("authz/allow"), input)
 * // POST /v1/signed/data/authz/allow with the body {"input": <input>, "signedInput": <envelope>}
 * ```
 */
class InputSigner @JvmOverloads constructor(private val signingKey: SigningKey, private val clock: InstantSource = InstantSource.system()) {
    /**
     * The JSON text of the DSSE envelope that signs [input] for the decision at [entrypoint]. The claim has the time of
     * the [clock] and a new random UUID as its id.
     */
    fun sign(entrypoint: Query.Entrypoint, input: Value): String =
        signingKey.sign(InputClaim(Sha256.of(input), entrypoint, clock.instant(), UUID.randomUUID().toString()).statement())
}
