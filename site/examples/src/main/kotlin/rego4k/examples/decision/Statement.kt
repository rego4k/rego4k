package rego4k.examples.decision

import rego4k.examples.signeddecisions.signingBundle
import rego4k.examples.signeddecisions.signingKey
import rego4k.examples.signeddecisions.signingRego
import rego4k.signing.signer.DecisionSigner
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.encodings.JsonReader
import rego4k.signing.verifier.bundles.BundleName
import rego4k.signing.verifier.inclusions.Inclusion
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import java.util.Base64

/**
 * The in-toto statement of a signed decision for alice, from the bundle `billing`: the payload of its DSSE envelope.
 * The decision includes the values of the input, the data and the policy source, so the statement shows each field.
 */
fun statement(): String {
    val signer = DecisionSigner(signingBundle, signingRego, signingKey(), bundleName = BundleName("billing"))
    val signed = signer.sign(Query.Entrypoint("authz/allow"), Value.of("user" to "alice"), Obj.EMPTY, Principal("https://login.example.com", "billing"), include = setOf(Inclusion.INPUT, Inclusion.DATA, Inclusion.POLICY))
    return String(Base64.getDecoder().decode(((JsonReader.parse(signed.envelope) as Obj)[Str("payload")] as Str).value))
}
